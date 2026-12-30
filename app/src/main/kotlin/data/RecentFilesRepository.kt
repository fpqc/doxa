/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
// RecentFilesRepository.kt
package io.github.fpqc.doxa.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.net.toUri
import io.github.fpqc.doxa.EPUB_READER_FILE_TYPES
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.ReaderPerfLog
import io.github.fpqc.doxa.SyncedFolderPrefs
import io.github.fpqc.doxa.cloudSyncPreview
import io.github.fpqc.doxa.cloudSyncTraceSummary
import io.github.fpqc.doxa.logCloudAnnotationSyncTrace
import io.github.fpqc.doxa.logCloudSyncTrace
import io.github.fpqc.doxa.scaledToCanvasLimit
import timber.log.Timber
import io.github.fpqc.doxa.BookImporter
import io.github.fpqc.doxa.AuthRepository
import io.github.fpqc.doxa.CloudFolderAppStoragePrefs
import io.github.fpqc.doxa.CloudFolderMetadataSyncScheduler
import io.github.fpqc.doxa.cloudFolderAppRootDirectory
import io.github.fpqc.doxa.cloudFolderLogD
import io.github.fpqc.doxa.cloudFolderSafeId
import io.github.fpqc.doxa.cloudFolderSafeUri
import io.github.fpqc.doxa.cloudFolderSidecarPayloadInfo
import io.github.fpqc.doxa.cloudFolderLogW
import io.github.fpqc.doxa.toLogFields
import io.github.fpqc.doxa.cloudSyncAnnotationSummary
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.data.BookCacheDatabase
import io.github.fpqc.doxa.pdf.PdfRichTextRepository
import io.github.fpqc.doxa.epub.ImportedFileCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import io.github.fpqc.doxa.pdf.data.PdfAnnotationRepository
import io.github.fpqc.doxa.pdf.data.PageLayoutRepository
import io.github.fpqc.doxa.pdf.data.PdfTextBoxRepository
import io.github.fpqc.doxa.pdf.data.PdfTextRepository
import io.github.fpqc.doxa.shared.SharedAnnotationSidecarExportDecision
import io.github.fpqc.doxa.shared.decideSharedAnnotationSidecarExport
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationSidecarCodec
import org.json.JSONObject
import org.json.JSONArray
import io.github.fpqc.doxa.pdf.data.PdfAnnotationDeletionStore
import androidx.room.withTransaction
import io.github.fpqc.doxa.shared.isDerivedReflowBookId

internal const val COVER_CACHE_DIR = "cover_cache"

/**
 * Embedded covers are kept byte-for-byte when they are already a sane display source. Larger
 * originals are re-encoded so a library full of 4000px scans cannot turn the cover cache into
 * several gigabytes of data.
 */
internal const val DIRECT_EMBEDDED_COVER_MAX_BYTES = 1_572_864L // 1.5 MiB
internal const val EMBEDDED_COVER_ORIGINAL_MAX_DIMENSION = 3000
internal const val EMBEDDED_COVER_REENCODE_MAX_DIMENSION = 1600

/**
 * Generated covers keep enough resolution for a 160dp cell on a 3x display and for the larger
 * player hero, without storing a full-resolution page render.
 */
internal const val GENERATED_COVER_MAX_DIMENSION = 1200
internal const val GENERATED_COVER_JPEG_QUALITY = 90

/**
 * Transient bound for the in-memory bitmap being scaled before JPEG encoding. This is an
 * allocation cap, not the on-disk JPEG size: at 1600px the bitmap itself can exceed 8MB.
 */
private const val COVER_BITMAP_MAX_BYTES = 32L * 1024L * 1024L

internal fun canStoreEmbeddedCoverDirectly(byteCount: Int, width: Int, height: Int): Boolean =
    byteCount > 0 &&
        byteCount.toLong() <= DIRECT_EMBEDDED_COVER_MAX_BYTES &&
        width in 1..EMBEDDED_COVER_ORIGINAL_MAX_DIMENSION &&
        height in 1..EMBEDDED_COVER_ORIGINAL_MAX_DIMENSION

/** A just-written cover is briefly unreferenced: the file lands before its row is updated. */
private const val COVER_CACHE_ORPHAN_GRACE_MILLIS = 60L * 60L * 1000L

/** Bounded `IN (...)` batches: SQLite caps bound parameters, and the backlog is usually tiny. */
private const val COVER_CACHE_PATH_QUERY_BATCH = 500
private val EMBEDDED_COVER_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

class RecentFilesRepository(
    private val context: Context,
    private val database: AppDatabase = AppDatabase.getDatabase(context),
) :
    AndroidBookStore,
    AndroidFolderMirrorStore,
    AndroidBookArtifactStore,
    AndroidLegacyMigrationStore {

    private val recentFileDao = database.recentFileDao()
    private val readingProgressDao get() = database.readingProgressDao()
    private val coverCacheDir = File(context.filesDir, COVER_CACHE_DIR)
    private val bookImporter = BookImporter(context)

    private val pdfAnnotationRepository = PdfAnnotationRepository(context)
    private val pdfRichTextRepository = PdfRichTextRepository(context)
    private val pageLayoutRepository = PageLayoutRepository(context)
    private val pdfTextBoxRepository = PdfTextBoxRepository(context)
    private val pdfHighlightRepository = io.github.fpqc.doxa.pdf.data.PdfHighlightRepository(context)
    private val pdfTextRepository by lazy { PdfTextRepository(context) }
    private val bookCacheDao by lazy { BookCacheDatabase.getDatabase(context).bookCacheDao() }
    private val authRepository by lazy { AuthRepository(context) }

    init {
        if (!coverCacheDir.exists()) {
            coverCacheDir.mkdirs()
        }
    }

    override fun getRecentFilesFlow(): Flow<List<RecentFileItem>> {
        return recentFileDao.getRecentFiles()
            .map { entities ->
                entities.map { it.toRecentFileItem() }
            }
            // The list projection is the largest per-emission allocation on Android; keep
            // the row-to-model mapping off Main so a library refresh cannot add a frame.
            .flowOn(Dispatchers.Default)
    }

    override suspend fun getFileByBookId(bookId: String): RecentFileItem? = withContext(Dispatchers.IO) {
        return@withContext recentFileDao.getFileByBookId(bookId)?.toRecentFileItem()
    }

    override suspend fun getFileForReading(bookId: String): RecentFileItem? = database.withTransaction {
        val item = recentFileDao.getFileByBookId(bookId)?.toRecentFileItem() ?: return@withTransaction null
        if (item.isDeleted || item.type !in EPUB_READER_FILE_TYPES) return@withTransaction item
        val progress = readingProgressDao.getByBookId(bookId) ?: return@withTransaction item
        // Match mirrorNewerReadingProgress even if the reader opens before startup reconciliation.
        if (progress.readingPositionModifiedTimestamp <= item.readingPositionModifiedTimestamp) return@withTransaction item
        item.copy(
            lastChapterIndex = progress.lastChapterIndex,
            lastPositionCfi = progress.lastPositionCfi,
            locatorBlockIndex = progress.locatorBlockIndex,
            locatorCharOffset = progress.locatorCharOffset,
            progressPercentage = progress.progressPercentage,
            readingPositionModifiedTimestamp = progress.readingPositionModifiedTimestamp,
        )
    }

    override suspend fun getFileByUri(uriString: String): RecentFileItem? = withContext(Dispatchers.IO) {
        return@withContext recentFileDao.getFileByUri(uriString)?.toRecentFileItem()
    }

    override suspend fun getFilesBySourceFolder(sourceFolderUri: String): List<RecentFileItem> = withContext(Dispatchers.IO) {
        return@withContext recentFileDao.getFilesBySourceFolder(sourceFolderUri).map { it.toRecentFileItem() }
    }

    override suspend fun getAllFilesForSync(): List<RecentFileItem> = withContext(Dispatchers.IO) {
        return@withContext recentFileDao.getAllFiles().map { it.toRecentFileItem() }
    }

    override suspend fun getAllBookIdsForMaintenance(): Set<String> = withContext(Dispatchers.IO) {
        recentFileDao.getAllBookIds().toSet()
    }

    override suspend fun clearAllLocalData() = withContext(Dispatchers.IO) {
        // Keep the database cleanup together so a successful remote clear
        // cannot leave orphaned library metadata behind.
        database.withTransaction {
            recentFileDao.clearAll()
            database.customFontDao().clearAll()
            database.audiobookDao().clearAll()
            database.bookTtsListeningProgressDao().clearAll()
            database.mediaOverlayNarrationProgressDao().clearAll()
            database.shelfDao().clearAllBookShelfCrossRefs()
            database.shelfDao().clearAll()
            database.tagDao().clearAllBookTagCrossRefs()
            database.tagDao().clearAll()
            database.pendingFolderAnnotationExportDao().clearAll()
        }

        // These paths are private app-owned storage. In particular, do not
        // enumerate or delete arbitrary URI-backed files selected by users.
        context.filesDir.listFiles()?.forEach { file ->
            if (AndroidCloudCleanupPlan.shouldDeleteFilesDirEntry(file.name, file.isDirectory)) {
                if (file.isDirectory) file.deleteRecursively() else file.delete()
            }
        }
        context.cacheDir.listFiles()?.forEach { file ->
            if (AndroidCloudCleanupPlan.shouldDeleteCacheEntry(file.name, file.isDirectory)) {
                if (file.isDirectory) file.deleteRecursively() else file.delete()
            }
        }

        // Room-backed caches are separate databases and are not covered by
        // the AppDatabase transaction above.
        bookCacheDao.clearAllCache()
        pdfTextRepository.clearAllText()
        pdfTextBoxRepository.clearAll()
        pdfHighlightRepository.clearAll()

        // Keep the cache directory available for the next import.
        listOf("books", "custom_fonts", "audiobooks", COVER_CACHE_DIR, "derived").forEach { directoryName ->
            File(context.filesDir, directoryName).mkdirs()
        }
        Timber.d("Cleared all local book data, sidecars, and cover cache.")
    }

    override suspend fun addRecentFile(item: RecentFileItem) = withContext(Dispatchers.IO) {
        Timber.d("SyncDebug: addRecentFile called for bookId: ${item.bookId}")
        Timber.d("SyncDebug:   -> Incoming item: title='${item.title}', uri='${item.uriString}', isAvailable=${item.isAvailable}, isDeleted=${item.isDeleted}, isRecent=${item.isRecent}")
        val existingItem = recentFileDao.getFileByBookId(item.bookId)
        Timber.d("SyncDebug:   -> Existing item found: ${existingItem != null}")
        if (existingItem != null) {
            Timber.d("SyncDebug:   -> Existing item details: title='${existingItem.title}', uri='${existingItem.uriString}', isAvailable=${existingItem.isAvailable}, isRecent=${existingItem.isRecent}")
        }

        val entityToInsert = if (existingItem != null) {
            val folderFileChanged = item.sourceFolderUri != null &&
                existingItem.sourceFolderUri == item.sourceFolderUri &&
                ((item.fileSize > 0L && item.fileSize != existingItem.fileSize) ||
                    (item.fileContentModifiedTimestamp > 0L &&
                        item.fileContentModifiedTimestamp != existingItem.fileContentModifiedTimestamp))
            val embeddedMetadataFileChanged =
                (item.fileSize > 0L && existingItem.fileSize > 0L && item.fileSize != existingItem.fileSize) ||
                    (item.fileContentModifiedTimestamp > 0L &&
                        existingItem.fileContentModifiedTimestamp > 0L &&
                        item.fileContentModifiedTimestamp != existingItem.fileContentModifiedTimestamp)
            val keepExistingEmbeddedMetadata = item.type == FileType.EPUB &&
                existingItem.type == FileType.EPUB &&
                !embeddedMetadataFileChanged &&
                existingItem.hasEmbeddedMetadataChanges()

            val incomingEntity = item.toRecentFileEntity()
            val incomingReadingTimestamp = item.effectiveReadingPositionModifiedTimestamp()
            val existingReadingTimestamp = existingItem.readingPositionModifiedTimestamp.takeIf { it > 0L }
                ?: existingItem.lastModifiedTimestamp.takeIf {
                    existingItem.lastChapterIndex != null ||
                        existingItem.lastPage != null ||
                        !existingItem.lastPositionCfi.isNullOrBlank() ||
                        existingItem.locatorBlockIndex != null ||
                        existingItem.locatorCharOffset != null ||
                        (existingItem.progressPercentage ?: 0f) > 0f
                }
                ?: 0L
            val incomingReadingWins = incomingReadingTimestamp >= existingReadingTimestamp
            incomingEntity.copy(
                uriString = existingItem.uriString ?: item.uriString,
                dateAddedTimestamp = existingItem.dateAddedTimestamp.takeIf { it > 0L }
                    ?: item.dateAddedTimestamp.takeIf { it > 0L }
                    ?: item.timestamp,
                isAvailable = existingItem.isAvailable || item.isAvailable,
                coverImagePath = if (folderFileChanged) {
                    item.coverImagePath
                } else {
                    item.coverImagePath ?: existingItem.coverImagePath
                },
                title = if (folderFileChanged) {
                    item.title ?: item.displayName.substringBeforeLast('.', item.displayName)
                } else if (keepExistingEmbeddedMetadata) {
                    existingItem.title
                } else {
                    item.title ?: existingItem.title
                },
                author = if (folderFileChanged) {
                    item.author
                } else if (keepExistingEmbeddedMetadata) {
                    existingItem.author
                } else {
                    item.author ?: existingItem.author
                },
                lastChapterIndex = if (incomingReadingWins) item.lastChapterIndex ?: existingItem.lastChapterIndex else existingItem.lastChapterIndex,
                lastPage = if (incomingReadingWins) item.lastPage ?: existingItem.lastPage else existingItem.lastPage,
                lastPositionCfi = if (incomingReadingWins) item.lastPositionCfi ?: existingItem.lastPositionCfi else existingItem.lastPositionCfi,
                locatorBlockIndex = if (incomingReadingWins) item.locatorBlockIndex ?: existingItem.locatorBlockIndex else existingItem.locatorBlockIndex,
                locatorCharOffset = if (incomingReadingWins) item.locatorCharOffset ?: existingItem.locatorCharOffset else existingItem.locatorCharOffset,
                bookmarks = item.bookmarksJson ?: existingItem.bookmarks,
                progressPercentage = if (incomingReadingWins) item.progressPercentage ?: existingItem.progressPercentage else existingItem.progressPercentage,
                isRecent = item.isRecent,
                isDeleted = item.isDeleted,
                sourceFolderUri = item.sourceFolderUri ?: existingItem.sourceFolderUri,
                highlights = item.highlightsJson ?: existingItem.highlights,
                customName = when {
                    item.customName != null -> item.customName
                    item.lastModifiedTimestamp > existingItem.lastModifiedTimestamp -> null
                    else -> existingItem.customName
                },
                fileSize = if (item.fileSize > 0) item.fileSize else existingItem.fileSize,
                fileContentModifiedTimestamp = if (item.fileContentModifiedTimestamp > 0) item.fileContentModifiedTimestamp else existingItem.fileContentModifiedTimestamp,
                seriesName = if (folderFileChanged) {
                    item.seriesName
                } else if (keepExistingEmbeddedMetadata) {
                    existingItem.seriesName
                } else {
                    item.seriesName ?: existingItem.seriesName
                },
                seriesIndex = if (folderFileChanged) {
                    item.seriesIndex
                } else if (keepExistingEmbeddedMetadata) {
                    existingItem.seriesIndex
                } else {
                    item.seriesIndex ?: existingItem.seriesIndex
                },
                description = if (folderFileChanged) {
                    item.description
                } else if (keepExistingEmbeddedMetadata) {
                    existingItem.description
                } else {
                    item.description ?: existingItem.description
                },
                originalTitle = if (folderFileChanged) item.originalTitle ?: item.title else existingItem.originalTitle ?: item.originalTitle ?: item.title,
                originalAuthor = if (folderFileChanged) item.originalAuthor ?: item.author else existingItem.originalAuthor ?: item.originalAuthor ?: item.author,
                originalSeriesName = if (folderFileChanged) item.originalSeriesName ?: item.seriesName else existingItem.originalSeriesName ?: item.originalSeriesName ?: item.seriesName,
                originalSeriesIndex = if (folderFileChanged) item.originalSeriesIndex ?: item.seriesIndex else existingItem.originalSeriesIndex ?: item.originalSeriesIndex ?: item.seriesIndex,
                originalDescription = if (folderFileChanged) item.originalDescription ?: item.description else existingItem.originalDescription ?: item.originalDescription ?: item.description,
                folderTextMetadataParsed = if (folderFileChanged) {
                    item.folderTextMetadataParsed
                } else {
                    item.folderTextMetadataParsed || existingItem.folderTextMetadataParsed
                },
                folderCoverMetadataParsed = if (folderFileChanged) {
                    item.folderCoverMetadataParsed
                } else {
                    item.folderCoverMetadataParsed || existingItem.folderCoverMetadataParsed
                },
                readingPositionModifiedTimestamp = maxOf(incomingReadingTimestamp, existingReadingTimestamp)
            )
        } else {
            item.toRecentFileEntity()
        }

        Timber.d("SyncDebug:   -> Final entity to insert: uri='${entityToInsert.uriString}', isAvailable=${entityToInsert.isAvailable}, isDeleted=${entityToInsert.isDeleted}, isRecent=${entityToInsert.isRecent}")
        logCloudSyncTrace {
            "android.db.upsert book=${item.bookId} ${item.cloudSyncTraceSummary("incoming")} " +
                "existingTs=${existingItem?.lastModifiedTimestamp} existingPage=${existingItem?.lastPage} " +
                "existingReadTs=${existingItem?.readingPositionModifiedTimestamp} " +
                "existingChapter=${existingItem?.lastChapterIndex} finalTs=${entityToInsert.lastModifiedTimestamp} " +
                "finalReadTs=${entityToInsert.readingPositionModifiedTimestamp} " +
                "finalPage=${entityToInsert.lastPage} finalChapter=${entityToInsert.lastChapterIndex} " +
                "finalBlock=${entityToInsert.locatorBlockIndex} finalChar=${entityToInsert.locatorCharOffset} " +
                "finalProgress=${entityToInsert.progressPercentage} finalCfi=${entityToInsert.lastPositionCfi.cloudSyncPreview()} " +
                "finalBookmarks=${entityToInsert.bookmarks.cloudSyncAnnotationSummary()} " +
                "finalHighlights=${entityToInsert.highlights.cloudSyncAnnotationSummary()}"
        }
        recentFileDao.insertOrUpdateFile(entityToInsert)
        Timber.d("Added/Updated recent file in DB: ${item.displayName}")
    }

    private fun RecentFileEntity.hasEmbeddedMetadataChanges(): Boolean {
        val hasOriginalMetadata = listOf(originalTitle, originalAuthor, originalSeriesName, originalDescription)
            .any { !it.isNullOrBlank() } || originalSeriesIndex != null
        return (hasOriginalMetadata && (
            metadataValueChanged(title, originalTitle) ||
                metadataValueChanged(author, originalAuthor) ||
                metadataValueChanged(seriesName, originalSeriesName) ||
                seriesIndex != originalSeriesIndex ||
                metadataValueChanged(description, originalDescription)
            ))
    }

    private fun metadataValueChanged(current: String?, original: String?): Boolean {
        return current.orEmpty().trim() != original.orEmpty().trim()
    }

    override suspend fun updateUserEditableMetadata(
        bookId: String,
        metadata: BookMetadataEdit,
        fileSize: Long,
        fileContentModifiedTimestamp: Long,
        coverImagePath: String?
    ) = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        recentFileDao.updateUserEditableMetadata(
            bookId = bookId,
            title = metadata.title,
            author = metadata.author,
            seriesName = metadata.seriesName,
            seriesIndex = metadata.seriesIndex,
            description = metadata.description,
            coverImagePath = coverImagePath,
            fileSize = fileSize,
            fileContentModifiedTimestamp = fileContentModifiedTimestamp,
            timestamp = currentTime
        )
        Timber.d("Updated user-editable metadata for $bookId")
    }

    override suspend fun updateCustomName(bookId: String, customName: String?) = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        recentFileDao.updateCustomName(bookId, customName, currentTime)
        Timber.d("Updated custom display name for $bookId")
    }

    override suspend fun restoreOriginalMetadata(
        bookId: String,
        fileSize: Long,
        fileContentModifiedTimestamp: Long,
        coverImagePath: String?
    ) = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        recentFileDao.restoreOriginalMetadata(bookId, coverImagePath, fileSize, fileContentModifiedTimestamp, currentTime)
        Timber.d("Restored original metadata for $bookId")
    }

    override suspend fun updateHighlights(bookId: String, highlightsJson: String) = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        recentFileDao.updateHighlights(bookId, highlightsJson, currentTime)
        Timber.d("Updated highlights for $bookId")
    }

    override suspend fun syncLocalMetadataToFolder(bookId: String, force: Boolean): Boolean = withContext(Dispatchers.IO) {
        val entity = recentFileDao.getFileByBookId(bookId) ?: return@withContext true
        val folderUriString = entity.sourceFolderUri

        if (folderUriString != null) {
            val appStorageRoot = appStorageRootForFolderUri(folderUriString)
            if (appStorageRoot == null && !isLocalFolderSyncEnabled(folderUriString)) {
                Timber.d("SyncDebug: Folder sync disabled for $folderUriString. Skipping metadata sidecar.")
                return@withContext true
            }

            val hasProgress = (entity.progressPercentage != null && entity.progressPercentage > 0f)
            val hasBookmarks = !entity.bookmarks.isNullOrEmpty() && entity.bookmarks != "[]"
            val hasHighlights = !entity.highlights.isNullOrEmpty() && entity.highlights != "[]"
            val isDirty = entity.isRecent || hasProgress || hasBookmarks || hasHighlights

            if (!force && !isDirty) {
                Timber.d("SyncDebug: Book $bookId is 'Clean' (Unread/Not Recent). Skipping JSON creation.")
                return@withContext true
            }

            Timber.d("Syncing metadata to local folder for book: $bookId")

            val metadata = FolderBookMetadata(
                bookId = entity.bookId,
                title = entity.title,
                author = entity.author,
                displayName = entity.displayName,
                type = entity.type.name,
                lastChapterIndex = entity.lastChapterIndex,
                lastPage = entity.lastPage,
                lastPositionCfi = entity.lastPositionCfi,
                progressPercentage = entity.progressPercentage ?: 0f,
                isRecent = entity.isRecent,
                lastModifiedTimestamp = entity.lastModifiedTimestamp,
                bookmarksJson = entity.bookmarks,
                locatorBlockIndex = entity.locatorBlockIndex,
                locatorCharOffset = entity.locatorCharOffset,
                customName = entity.customName,
                highlightsJson = entity.highlights,
                seriesName = entity.seriesName,
                seriesIndex = entity.seriesIndex,
                description = entity.description,
                originalTitle = entity.originalTitle,
                originalAuthor = entity.originalAuthor,
                originalSeriesName = entity.originalSeriesName,
                originalSeriesIndex = entity.originalSeriesIndex,
                originalDescription = entity.originalDescription
            )
            // Keep the exact canonical bytes available for the durable cloud
            // wake-up diagnostics.  The sidecar writer still owns the atomic
            // commit; this value is never uploaded directly from here.
            val metadataJson = metadata.toJsonString()
            val accountId = authRepository.getSignedInUser()?.uid?.trim()
                ?.takeIf { it.isNotBlank() }
            // Resolve the sync root exactly like the post-commit scheduler
            // (app-managed registry first, then SAF-mirror bindings) so the
            // write log carries the same root ID as the commit log.
            val rootId = accountId?.let { id ->
                CloudFolderAppStoragePrefs.rootIdForUri(context, id, folderUriString)
                    ?: runCatching {
                        CloudFolderSyncRepository(context, id)
                            .findBindingForLocalUri(folderUriString)?.rootId
                    }.getOrNull()
            }
            cloudFolderLogD(
                "event=metadata_sidecar_write_start root=${cloudFolderSafeId(rootId ?: folderUriString)} " +
                    "book=${cloudFolderSafeId(bookId)} source=${cloudFolderSafeUri(folderUriString.toUri())} " +
                    "schema=${metadata.schemaVersion} bytes=${metadataJson.toByteArray(Charsets.UTF_8).size} " +
                    "hash=${cloudFolderSidecarPayloadInfo(metadataJson)?.sha256 ?: "none"} force=$force",
            )

            val saved = if (appStorageRoot != null) {
                LocalSyncUtils.saveMetadataToAppStorage(appStorageRoot, metadata)
            } else {
                LocalSyncUtils.saveMetadataToFolder(
                    context = context,
                    sourceFolderUri = folderUriString.toUri(),
                    metadata = metadata,
                )
            }
            if (saved) {
                CloudFolderMetadataSyncScheduler.onSidecarCommitted(
                    context = context,
                    sourceFolderUri = folderUriString,
                    bookId = bookId,
                    kind = CloudFolderMetadataSyncScheduler.METADATA_KIND,
                    payload = metadataJson,
                )
            }
            cloudFolderLogD(
                "event=metadata_sidecar_write_end root=${cloudFolderSafeId(rootId ?: folderUriString)} " +
                    "book=${cloudFolderSafeId(bookId)} result=${if (saved) "success" else "failure"} " +
                    "source=${cloudFolderSafeUri(folderUriString.toUri())}",
            )
            return@withContext saved
        }
        true
    }

    override suspend fun syncLocalAnnotationsToFolder(bookId: String): Boolean = withContext(Dispatchers.IO) {
        Timber.tag("FolderAnnotationSync").d("syncLocalAnnotationsToFolder called for bookId: $bookId")
        val entity = recentFileDao.getFileByBookId(bookId) ?: run {
            Timber.tag("FolderAnnotationSync").w("Entity not found for bookId: $bookId")
            return@withContext false
        }
        val folderUriString = entity.sourceFolderUri ?: run {
            Timber.tag("FolderAnnotationSync").w("sourceFolderUri is null for bookId: $bookId")
            return@withContext false
        }
        val appStorageRoot = appStorageRootForFolderUri(folderUriString)
        if (appStorageRoot == null && !isLocalFolderSyncEnabled(folderUriString)) {
            Timber.tag("FolderAnnotationSync").d("Folder sync disabled for $folderUriString. Skipping annotation sidecar.")
            return@withContext false
        }

        val inkFile = pdfAnnotationRepository.getAnnotationFileForSync(bookId)
        val deletedInkFile = pdfAnnotationRepository.getDeletedAnnotationsFileForSync(bookId)
        val richTextFile = pdfRichTextRepository.getFileForSync(bookId)
        val layoutFile = pageLayoutRepository.getLayoutFile(bookId)
        val textBoxFile = pdfTextBoxRepository.getFileForSync(bookId)
        val highlightFile = pdfHighlightRepository.getFileForSync(bookId)

        val hasInk = inkFile?.exists() == true
        val hasDeletedInk = deletedInkFile?.exists() == true
        val hasRichText = richTextFile.exists()
        val hasLayout = layoutFile.exists()
        val hasTextBoxes = textBoxFile.exists()
        val hasHighlights = highlightFile.exists()

        Timber.tag("FolderAnnotationSync").d("File checks -> hasInk: $hasInk, hasRichText: $hasRichText, hasLayout: $hasLayout, hasTextBoxes: $hasTextBoxes, hasHighlights: $hasHighlights")
        Timber.d(
            "android.folder.export candidates book=$bookId hasRichText=$hasRichText " +
                "richBytes=${if (hasRichText) richTextFile.length() else 0L} folder=$folderUriString"
        )

        // Only explicit item tombstones may remove peer annotations.
        if (!hasInk && !hasDeletedInk && !hasRichText && !hasLayout && !hasTextBoxes && !hasHighlights)
            return@withContext true

        var complete = true
        val bundleJson = JSONObject()

        fun putJsonSafe(key: String, file: File) {
            try {
                val content = file.readText().trim()
                if (key == "text") {
                    Timber.d(
                        "android.folder.export.readRichText book=$bookId rawLen=${content.length} file=${file.absolutePath}"
                    )
                }
                val parsed = org.json.JSONTokener(content)
                when (val value = parsed.nextValue()) {
                    is JSONArray -> if (value.length() > 0) bundleJson.put(key, value)
                    is JSONObject -> if (value.length() > 0) bundleJson.put(key, value)
                    else -> complete = false
                }
                if (parsed.nextClean() != 0.toChar()) complete = false
            } catch (e: Exception) {
                complete = false
                if (key == "text") {
                    Timber
                        .e(e, "android.folder.export.richTextParseFailed book=$bookId")
                }
                Timber.tag("FolderAnnotationSync").e(e, "Error parsing $key file")
            }
        }

        if (hasInk) putJsonSafe("ink", inkFile)
        if (hasDeletedInk) {
            putJsonSafe(SharedPdfAnnotationSidecarCodec.KEY_PDF_ANNOTATION_DELETIONS, deletedInkFile)
        }
        if (hasRichText) putJsonSafe("text", richTextFile)
        if (hasLayout) putJsonSafe("layout", layoutFile)
        if (hasTextBoxes) putJsonSafe("textBoxes", textBoxFile)
        if (hasHighlights) putJsonSafe("highlights", highlightFile)

        val tsInk = if(hasInk) inkFile.lastModified() else 0L
        val tsDeletedInk = if (hasDeletedInk) deletedInkFile.lastModified() else 0L
        val tsText = if(hasRichText) richTextFile.lastModified() else 0L
        val tsLayout = if(hasLayout) layoutFile.lastModified() else 0L
        val tsBox = if(hasTextBoxes) textBoxFile.lastModified() else 0L
        val tsHighlight = if(hasHighlights) highlightFile.lastModified() else 0L

        if (!complete) return@withContext false
        val hasLocalPayload = bundleJson.length() > 0
        val maxFileTs = maxOf(tsInk, tsDeletedInk, tsText, tsLayout, tsBox, tsHighlight)
        val plan = when (val decision = decideSharedAnnotationSidecarExport(
            hasLocalPayload, maxFileTs, 0L, System.currentTimeMillis()
        )) {
            is SharedAnnotationSidecarExportDecision.Skip -> return@withContext true
            is SharedAnnotationSidecarExportDecision.Write -> decision.plan
        }
        val finalTs = plan.timestamp

        Timber.tag("FolderAnnotationSync").d("Pushing annotation bundle for $bookId to folder. finalTs=$finalTs")

        val canonicalBundleJson = SharedPdfAnnotationSidecarCodec.canonicalizeDataJson(bundleJson.toString())
        if (hasRichText) {
            Timber.d(
                "android.folder.export.saveSidecar book=$bookId timestamp=$finalTs canonicalLen=${canonicalBundleJson.length}"
            )
        }

        val annotationPayloadInfo = cloudFolderSidecarPayloadInfo(canonicalBundleJson)
        val annotationRootId = authRepository.getSignedInUser()?.uid?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { id -> CloudFolderAppStoragePrefs.rootIdForUri(context, id, folderUriString) }
        cloudFolderLogD(
            "event=annotation_sidecar_write_start root=${cloudFolderSafeId(annotationRootId ?: folderUriString)} " +
                "book=${cloudFolderSafeId(bookId)} source=${cloudFolderSafeUri(folderUriString.toUri())} " +
                "${annotationPayloadInfo.toLogFields()} finalTs=$finalTs",
        )

        val saved = if (appStorageRoot != null) {
            LocalSyncUtils.saveAnnotationSidecarToAppStorage(
                root = appStorageRoot,
                bookId = bookId,
                jsonPayload = canonicalBundleJson,
                timestamp = finalTs,
            )
        } else {
            LocalSyncUtils.saveAnnotationSidecar(
                context = context,
                sourceFolderUri = folderUriString.toUri(),
                bookId = bookId,
                jsonPayload = canonicalBundleJson,
                timestamp = finalTs,
            )
        }

        cloudFolderLogD(
            "event=annotation_sidecar_write_end root=${cloudFolderSafeId(annotationRootId ?: folderUriString)} " +
                "book=${cloudFolderSafeId(bookId)} result=${if (saved) "success" else "failure"} " +
                "source=${cloudFolderSafeUri(folderUriString.toUri())} " +
                "${annotationPayloadInfo.toLogFields()}",
        )
        if (!saved) return@withContext false

        CloudFolderMetadataSyncScheduler.onSidecarCommitted(
            context = context,
            sourceFolderUri = folderUriString,
            bookId = bookId,
            kind = CloudFolderMetadataSyncScheduler.ANNOTATIONS_KIND,
            payload = canonicalBundleJson,
        )

        val savedSidecar = if (appStorageRoot != null) {
            LocalSyncUtils.getAnnotationSidecarFromAppStorage(appStorageRoot, bookId)
        } else {
            LocalSyncUtils.getAnnotationSidecar(
                context = context,
                sourceFolderUri = folderUriString.toUri(),
                bookId = bookId,
            )
        }
        if (savedSidecar != null && savedSidecar.second != canonicalBundleJson) {
            importAnnotationBundle(
                bookId = bookId,
                jsonString = savedSidecar.second,
                lastModifiedTimestamp = savedSidecar.first
            )
        }
        savedSidecar != null
    }

    override suspend fun importAnnotationBundle(
        bookId: String,
        jsonString: String,
        lastModifiedTimestamp: Long?
    ) = withContext(Dispatchers.IO) {
        Timber.tag("FolderAnnotationSync").d("importAnnotationBundle: Processing bundle for $bookId")
        try {
            val bundle = JSONObject(
                SharedPdfAnnotationSidecarCodec.legacyAndroidDataJsonFromCanonical(jsonString)
            )
            logCloudAnnotationSyncTrace {
                "android.repository.import_bundle book=$bookId remoteTs=${lastModifiedTimestamp ?: 0L} " +
                    "rawBytes=${jsonString.length} keys=${bundle.keys().asSequence().toList()}"
            }
            Timber.d(
                "android.folder.import.bundle book=$bookId rawLen=${jsonString.length} " +
                    "hasRichText=${bundle.has("text")} keys=${bundle.keys().asSequence().toList()}"
            )

            fun writeSafe(key: String, file: File?) {
                if (file != null && bundle.has(key)) {
                    file.parentFile?.mkdirs()
                    val contentStr = bundle.get(key).toString()
                    file.writeJsonAtomically(contentStr)
                    lastModifiedTimestamp?.takeIf { it > 0L }?.let(file::setLastModified)
                    logCloudAnnotationSyncTrace {
                        "android.repository.import_write key=$key book=$bookId bytes=${contentStr.length} " +
                            "path=${file.absolutePath.cloudSyncPreview(140)} ts=${file.lastModified()}"
                    }
                    if (key == "text") {
                        Timber.d(
                            "android.folder.import.writeRichText book=$bookId rawLen=${contentStr.length} file=${file.absolutePath}"
                        )
                    }
                    Timber.tag("FolderAnnotationSync").v("   -> Updated $key file (${contentStr.length} chars)")
                } else if (file != null) {
                    logCloudAnnotationSyncTrace {
                        "android.repository.import_missing_key key=$key book=$bookId " +
                            "path=${file.absolutePath.cloudSyncPreview(140)} exists=${file.exists()}"
                    }
                }
            }

            // Persist deletes first. All three readers consult this store even
            // if a later artifact write fails or the process is interrupted.
            val deletionKey = SharedPdfAnnotationSidecarCodec.KEY_PDF_ANNOTATION_DELETIONS
            val deleted = PdfAnnotationDeletionStore.merge(
                context, bookId,
                bundle.opt(deletionKey)?.let { SharedPdfAnnotationSidecarCodec.annotationDeletionsFromJson(it.toString()) }.orEmpty(),
                lastModifiedTimestamp,
            ).keys

            fun importItems(key: String, file: File) {
                val incoming = bundle.optJSONArray(key) ?: return
                file.withSidecarIoLock {
                    val previousTime = file.lastModified()
                    val existing = if (file.isFile) JSONArray(file.readText()) else JSONArray()
                    val preferRemote = lastModifiedTimestamp == null || lastModifiedTimestamp >= previousTime
                    val merged = mergeFolderAnnotationItems(existing, incoming, deleted, preferRemote)
                    file.writeJsonAtomically(merged.toString())
                    lastModifiedTimestamp?.takeIf { it > 0L }?.let { file.setLastModified(maxOf(previousTime, it)) }
                }
            }

            importItems("ink", pdfAnnotationRepository.getAnnotationFilePath(bookId))
            writeSafe("text", pdfRichTextRepository.getFileForSync(bookId))
            writeSafe("layout", pageLayoutRepository.getLayoutFile(bookId))
            importItems("textBoxes", pdfTextBoxRepository.getFileForSync(bookId))
            importItems("highlights", pdfHighlightRepository.getFileForSync(bookId))

            Timber.tag("FolderAnnotationSync").i("Successfully imported annotation bundle for $bookId from folder.")
        } catch (e: Exception) {
            Timber.tag("FolderAnnotationSync").e(e, "Failed to import annotation bundle for $bookId")
        }
    }

    override suspend fun deleteFilesBySourceFolder(folderUriString: String) = withContext(Dispatchers.IO) {
        val start = ReaderPerfLog.nowNanos()
        val filesToRemove = recentFileDao.getFilesBySourceFolder(folderUriString)
        recentFileDao.deleteFilesBySourceFolder(folderUriString)
        ReaderPerfLog.i(
            "FolderRemove db delete books=${filesToRemove.size} elapsed=${ReaderPerfLog.elapsedMs(start)}ms folder=$folderUriString"
        )

        filesToRemove.forEach { item ->
            cleanupLocalBookArtifacts(item, "detached folder book")
        }
    }

    override suspend fun getBookIdByUri(uriString: String): String? = withContext(Dispatchers.IO) {
        recentFileDao.getBookIdByUri(uriString)
    }

    override suspend fun updateEpubReadingPosition(
        bookId: String,
        locator: Locator,
        positionCfi: String?,
        progress: Float,
    ): Boolean = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        val operation = io.github.fpqc.doxa.cloudFolderOperationId("reader-position", bookId, currentTime)
        val correlation = io.github.fpqc.doxa.cloudFolderSyncCorrelationId("reader-position", bookId, currentTime)
        cloudFolderLogD(
            "event=room_position_write_start operation=$operation correlation=$correlation " +
                "book=${cloudFolderSafeId(bookId)} kind=epub " +
                "chapter=${locator.chapterIndex} block=${locator.blockIndex} char=${locator.charOffset} " +
                "progress=$progress",
        )
        val written = try {
            val position = ReadingProgressEntity(
                bookId = bookId,
                lastChapterIndex = locator.chapterIndex,
                lastPositionCfi = io.github.fpqc.doxa.SourceResume(locator, positionCfi).encode(),
                progressPercentage = progress,
                locatorBlockIndex = locator.blockIndex,
                locatorCharOffset = locator.charOffset,
                readingPositionModifiedTimestamp = currentTime,
            )
            if (bookId.isDerivedReflowBookId()) {
                // Commit both views together so a failed locator save cannot advance the source.
                database.withTransaction {
                    readingProgressDao.upsert(position)
                    recentFileDao.updatePdfReadingProgressFromReflow(
                        bookId.removeSuffix("_reflow"), progress.coerceIn(0f, 100f), currentTime
                    )
                }
            } else {
                // Ordinary EPUB turns must not invalidate library observers.
                readingProgressDao.upsert(position)
            }
            true
        } catch (error: android.database.sqlite.SQLiteConstraintException) {
            cloudFolderLogW(
                "event=room_position_write_end book=${cloudFolderSafeId(bookId)} kind=epub " +
                    "result=skipped reason=book_not_found",
            )
            false
        }
        cloudFolderLogD(
            "event=room_position_write_end operation=$operation correlation=$correlation " +
                "book=${cloudFolderSafeId(bookId)} kind=epub written=$written " +
                "afterReadTs=$currentTime afterChapter=${locator.chapterIndex} " +
                "afterBlock=${locator.blockIndex} afterChar=${locator.charOffset} afterProgress=$progress",
        )
        if (written) {
            Timber.d("Updated EPUB reading position for $bookId to Locator: $locator, Progress: $progress%")
        }
        written
    }

    override suspend fun mirrorReadingProgressToRecentFiles(bookId: String): Boolean =
        withContext(Dispatchers.IO) {
            recentFileDao.applyEpubReadingProgress(bookId) > 0
        }

    override suspend fun getFolderBooksNeedingTextMetadata(
        sourceFolderUri: String?,
        limit: Int
    ): List<RecentFileItem> = withContext(Dispatchers.IO) {
        val queryLimit = limit.coerceAtLeast(1)
        val entities = if (sourceFolderUri.isNullOrBlank()) {
            recentFileDao.getFolderBooksNeedingTextMetadata(queryLimit)
        } else {
            recentFileDao.getFolderBooksNeedingTextMetadata(sourceFolderUri, queryLimit)
        }
        return@withContext entities.map { it.toRecentFileItem() }
    }

    override suspend fun hasFolderBooksNeedingTextMetadata(sourceFolderUri: String?): Boolean = withContext(Dispatchers.IO) {
        val count = if (sourceFolderUri.isNullOrBlank()) {
            recentFileDao.countFolderBooksNeedingTextMetadata()
        } else {
            recentFileDao.countFolderBooksNeedingTextMetadata(sourceFolderUri)
        }
        return@withContext count > 0
    }

    override suspend fun updateExtractedMetadata(items: List<RecentFileItem>) = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext
        items.chunked(300).forEach { chunk ->
            database.withTransaction {
                chunk.forEach { item ->
                    recentFileDao.updateExtractedMetadata(
                        bookId = item.bookId,
                        coverImagePath = item.coverImagePath,
                        title = item.title,
                        author = item.author,
                        seriesName = item.seriesName,
                        seriesIndex = item.seriesIndex,
                        description = item.description,
                        fileSize = item.fileSize,
                        fileContentModifiedTimestamp = item.fileContentModifiedTimestamp,
                        textMetadataParsed = item.folderTextMetadataParsed,
                        coverMetadataParsed = item.folderCoverMetadataParsed
                    )
                }
            }
        }
        Timber.tag(ReaderPerfLog.TAG).d("Metadata extraction batch updated ${items.size} rows.")
    }

    override suspend fun detachAllFolderBooks() = withContext(Dispatchers.IO) {
        recentFileDao.detachAllFolderBooks()
        Timber.d("Detached all folder books. They are now standard local files.")
    }

    private fun isLocalFolderSyncEnabled(folderUriString: String): Boolean {
        val prefs = context.getSharedPreferences("reader_user_prefs", Context.MODE_PRIVATE)
        return SyncedFolderPrefs.isLocalSyncEnabled(
            jsonString = prefs.getString(SyncedFolderPrefs.KEY_SYNCED_FOLDERS_JSON, null),
            legacyUri = prefs.getString(SyncedFolderPrefs.KEY_LEGACY_SYNCED_FOLDER_URI, null),
            folderUriString = folderUriString
        )
    }

    private fun appStorageRootForFolderUri(folderUriString: String): File? {
        val accountId = authRepository.getSignedInUser()?.uid?.trim()
            ?.takeIf { it.isNotBlank() } ?: return null
        val rootId = CloudFolderAppStoragePrefs.rootIdForUri(
            context = context,
            accountId = accountId,
            uriString = folderUriString,
        ) ?: return null
        return runCatching { cloudFolderAppRootDirectory(context.filesDir, rootId) }
            .getOrNull()
            ?.takeIf { it.isDirectory }
    }

    override suspend fun updateBookmarks(bookId: String, bookmarksJson: String) = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        val before = recentFileDao.getFileByBookId(bookId)
        val operation = io.github.fpqc.doxa.cloudFolderOperationId("reader-bookmarks", bookId, currentTime)
        val correlation = io.github.fpqc.doxa.cloudFolderSyncCorrelationId("reader-bookmarks", bookId, currentTime)
        cloudFolderLogD(
            "event=room_bookmarks_write_start operation=$operation correlation=$correlation " +
                "book=${cloudFolderSafeId(bookId)} beforeTs=${before?.lastModifiedTimestamp ?: 0L} " +
                "beforeBytes=${before?.bookmarks?.toByteArray(Charsets.UTF_8)?.size ?: 0} " +
                "afterBytes=${bookmarksJson.toByteArray(Charsets.UTF_8).size}",
        )
        recentFileDao.updateBookmarks(bookId, bookmarksJson, currentTime)
        val after = recentFileDao.getFileByBookId(bookId)
        cloudFolderLogD(
            "event=room_bookmarks_write_end operation=$operation correlation=$correlation " +
                "book=${cloudFolderSafeId(bookId)} result=${if (after != null) "success" else "missing"} " +
                "afterTs=${after?.lastModifiedTimestamp ?: 0L}",
        )
        Timber.d("Updated bookmarks for $bookId")
    }

    override suspend fun updatePdfReadingPosition(
        bookId: String,
        page: Int,
        progress: Float,
    ): Boolean = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        val operation = io.github.fpqc.doxa.cloudFolderOperationId("reader-position", bookId, currentTime)
        val correlation = io.github.fpqc.doxa.cloudFolderSyncCorrelationId("reader-position", bookId, currentTime)
        cloudFolderLogD(
            "event=room_position_write_start operation=$operation correlation=$correlation " +
                "book=${cloudFolderSafeId(bookId)} kind=pdf " +
                "page=$page progress=$progress",
        )
        // Primary-key write: the caller already resolved this row, so no lookup (and no read-back)
        // belongs on a per-page-turn path. See docs/crashlytics-triage.md #177.
        val updatedRows = recentFileDao.updatePdfReadingPosition(bookId, page, progress, currentTime)
        cloudFolderLogD(
            "event=room_position_write_end operation=$operation correlation=$correlation " +
                "book=${cloudFolderSafeId(bookId)} kind=pdf rows=$updatedRows " +
                "afterReadTs=$currentTime afterPage=$page afterProgress=$progress",
        )
        if (updatedRows > 0) {
            Timber.tag("PdfPositionDebug").i("Repository: Executed DB update for $bookId to Page $page, Progress $progress% at TS: $currentTime")
            logCloudSyncTrace {
                "android.repository.pdf_position_update book=$bookId page=$page progress=$progress ts=$currentTime"
            }
            true
        } else {
            cloudFolderLogW(
                "event=room_position_write_end book=${cloudFolderSafeId(bookId)} kind=pdf " +
                    "result=skipped reason=book_not_found",
            )
            Timber.tag("PdfPositionDebug").e("Repository: DB Update Failed! No recent file found for bookId: $bookId")
            false
        }
    }

    @Suppress("unused")
    override suspend fun makeBookAvailable(bookId: String, internalUri: Uri) = withContext(Dispatchers.IO) {
        val currentTime = System.currentTimeMillis()
        recentFileDao.updateBookAvailability(bookId, internalUri.toString(), currentTime)
        Timber.d("Made book available locally: $bookId at URI $internalUri")
    }

    override suspend fun detachDownload(id: String, uri: String) = recentFileDao.detachDownload(id, uri) == 1
    override suspend fun restoreDownload(id: String, uri: String) = recentFileDao.restoreDownload(id, uri) == 1

    override suspend fun attachCloudDownload(item: RecentFileItem): Boolean =
        recentFileDao.attachCloudDownload(
            item.bookId, requireNotNull(item.uriString), item.type, item.fileSize, item.dateAddedTimestamp,
            item.fileContentModifiedTimestamp, item.coverImagePath
        ) == 1

    override suspend fun restoreMissingOriginal(observed: RecentFileItem, replacement: Uri): Boolean = withContext(Dispatchers.IO) {
        val previous = observed.uriString ?: return@withContext false
        if (observed.isDeleted || observed.sourceFolderUri != null ||
            AndroidBackupRestoreCoordinator.privateOriginal(context.filesDir, previous)?.exists() != false
        ) return@withContext false
        val file = AndroidBackupRestoreCoordinator.privateOriginal(context.filesDir, replacement.toString())
            ?: return@withContext false
        if (!file.isFile || file.toUri() != replacement) return@withContext false
        recentFileDao.restoreMissingOriginal(
            observed.bookId, previous, observed.type, observed.lastModifiedTimestamp, observed.isAvailable,
            replacement.toString()
        ) == 1
    }

    override suspend fun markAsNotRecent(bookIds: List<String>) = withContext(Dispatchers.IO) {
        bookIds.chunked(900).forEach { chunk ->
            if (chunk.isNotEmpty()) {
                Timber.d("DeleteDebug: DAO - Marking ${chunk.size} items as not recent.")
                recentFileDao.markAsNotRecent(chunk, System.currentTimeMillis())
            }
        }
    }

    override suspend fun markAsDeleted(bookIds: List<String>) = withContext(Dispatchers.IO) {
        bookIds.chunked(900).forEach { chunk ->
            if (chunk.isNotEmpty()) {
                recentFileDao.markAsDeleted(chunk, System.currentTimeMillis())
                Timber.d("DeleteDebug: DAO - Marked ${chunk.size} items as deleted.")
            }
        }
    }

    override suspend fun deleteFilePermanently(bookIds: List<String>) = withContext(Dispatchers.IO) {
        if (bookIds.isEmpty()) return@withContext

        bookIds.chunked(900).forEach { chunk ->
            val itemsToRemove = chunk.mapNotNull { recentFileDao.getFileByBookId(it) }

            if (itemsToRemove.isNotEmpty()) {
                Timber.d("DeleteDebug: DAO - Permanently deleting ${itemsToRemove.size} files.")
                itemsToRemove.forEach { item ->
                    try {
                        item.uriString?.let { bookImporter.deleteBookByUriString(it) }
                    } catch (e: Exception) {
                        Timber.w("DeleteDebug: Physical file deletion failed (likely already gone) for ${item.bookId}: ${e.message}")
                    }

                    cleanupLocalBookArtifacts(item, "permanent deletion")
                }
                recentFileDao.deleteFilePermanently(itemsToRemove.map { it.bookId })
                Timber.d("Permanently removed recent files from DB.")
            } else {
                Timber.w("DeleteDebug: DAO - Files not found for permanent deletion.")
            }
        }
    }

    /**
     * Finalize a worker-owned deletion only when the claimed local generation
     * is still present. The conditional claim/DELETE prevents a concurrent
     * re-import or edit from being removed by a stale worker completion.
     */
    internal suspend fun deleteFilePermanentlyIfCloudDeleteGenerationMatches(
        bookId: String,
        generation: CloudBookLocalGeneration,
    ): Boolean = withContext(Dispatchers.IO) {
        val current = recentFileDao.getFileByBookId(bookId) ?: return@withContext true
        if (!current.toRecentFileItem().matchesCloudBookLocalGeneration(generation)) {
            return@withContext false
        }
        if (
            recentFileDao.claimForCloudDelete(
                bookId = bookId,
                lastModifiedTimestamp = generation.lastModifiedTimestamp,
                timestamp = generation.timestamp,
                fileContentModifiedTimestamp = generation.fileContentModifiedTimestamp,
                fileSize = generation.fileSize,
                uriString = generation.uriString,
            ) == 0
        ) {
            return@withContext false
        }

        // Re-read after the conditional claim. If an edit/re-import replaced
        // the row, do not touch its physical URI or cached artifacts.
        val claimed = recentFileDao.getFileByBookId(bookId)
            ?: return@withContext true
        if (!claimed.toRecentFileItem().matchesCloudBookLocalGeneration(generation)) {
            return@withContext false
        }
        try {
            claimed.uriString?.let { uri ->
                try {
                    bookImporter.deleteBookByUriString(uri)
                } catch (error: Exception) {
                    Timber.w(
                        error,
                        "Cloud-delete physical file cleanup failed (likely already gone) for $bookId",
                    )
                }
            }
            cleanupLocalBookArtifacts(claimed, "cloud-delete finalization")
        } catch (error: Exception) {
            Timber.e(error, "Cloud-delete artifact cleanup failed for $bookId")
            return@withContext false
        }
        recentFileDao.deleteCloudDeleteClaimedGeneration(
            bookId = bookId,
            lastModifiedTimestamp = generation.lastModifiedTimestamp,
            timestamp = generation.timestamp,
            fileContentModifiedTimestamp = generation.fileContentModifiedTimestamp,
            fileSize = generation.fileSize,
            uriString = generation.uriString,
        ) == 1
    }

    /**
     * Finalize a cloud-delete recovery without touching user-owned storage.
     *
     * A WorkManager retry can race a re-import between a generation read and
     * physical URI cleanup. Keep this operation entirely inside one Room
     * transaction: the row is hidden and removed only when every generation
     * field still matches the worker's claim. The source file and derived
     * artifacts are intentionally left in place; a later orphan sweeper or
     * manual cleanup can reclaim them once no newer local incarnation uses
     * the URI.
     */
    internal suspend fun removeCloudDeleteGenerationFromDatabase(
        bookId: String,
        generation: CloudBookLocalGeneration,
    ): Boolean = withContext(Dispatchers.IO) {
        database.withTransaction {
            val current = recentFileDao.getFileByBookId(bookId)
                ?: return@withTransaction true
            if (!current.toRecentFileItem().matchesCloudBookLocalGeneration(generation)) {
                return@withTransaction false
            }
            if (
                recentFileDao.claimForCloudDelete(
                    bookId = bookId,
                    lastModifiedTimestamp = generation.lastModifiedTimestamp,
                    timestamp = generation.timestamp,
                    fileContentModifiedTimestamp = generation.fileContentModifiedTimestamp,
                    fileSize = generation.fileSize,
                    uriString = generation.uriString,
                ) != 1
            ) {
                return@withTransaction false
            }
            recentFileDao.deleteCloudDeleteClaimedGeneration(
                bookId = bookId,
                lastModifiedTimestamp = generation.lastModifiedTimestamp,
                timestamp = generation.timestamp,
                fileContentModifiedTimestamp = generation.fileContentModifiedTimestamp,
                fileSize = generation.fileSize,
                uriString = generation.uriString,
            ) == 1
        }
    }

    private suspend fun cleanupLocalBookArtifacts(item: RecentFileEntity, reason: String) {
        item.coverImagePath?.let { coverPath ->
            runCatching { deleteCachedCover(coverPath) }
                .onFailure { Timber.e(it, "Error deleting cached cover for $reason ${item.bookId}") }
        }

        runCatching { pdfAnnotationRepository.getAnnotationFileForSync(item.bookId)?.delete() }
            .onFailure { Timber.e(it, "Error deleting PDF ink sidecar for $reason ${item.bookId}") }
        runCatching { pdfRichTextRepository.getFileForSync(item.bookId).delete() }
            .onFailure { Timber.e(it, "Error deleting PDF rich text sidecar for $reason ${item.bookId}") }
        runCatching { pageLayoutRepository.getLayoutFile(item.bookId).delete() }
            .onFailure { Timber.e(it, "Error deleting PDF page layout sidecar for $reason ${item.bookId}") }
        runCatching { pdfTextBoxRepository.getFileForSync(item.bookId).delete() }
            .onFailure { Timber.e(it, "Error deleting PDF text box sidecar for $reason ${item.bookId}") }
        runCatching { pdfHighlightRepository.getFileForSync(item.bookId).delete() }
            .onFailure { Timber.e(it, "Error deleting PDF highlight sidecar for $reason ${item.bookId}") }
        runCatching { pdfTextRepository.clearBookText(item.bookId) }
            .onFailure { Timber.e(it, "Error clearing PDF text cache for $reason ${item.bookId}") }
        runCatching { bookCacheDao.deleteEntireBookCache(item.bookId) }
            .onFailure { Timber.e(it, "Error clearing pagination cache for $reason ${item.bookId}") }
        runCatching { ImportedFileCache.clearBookCache(context, item.bookId) }
            .onFailure { Timber.e(it, "Error clearing imported file cache for $reason ${item.bookId}") }
    }

    private fun getCoverCacheDirInternal(): File {
        if (!coverCacheDir.exists()) {
            coverCacheDir.mkdirs()
        }
        return coverCacheDir
    }

    /**
     * Writes a generated thumbnail and returns its path.
     *
     * Every save produces a new path (the file name carries a version suffix) because Coil keys its
     * memory cache by path: reusing a path keeps serving the stale bitmap after a cover changes.
     * [previousPath], the path the row currently points at, is deleted once the new file is safely
     * written, which keeps the cache from accumulating duplicates without listing the directory.
     */
    override suspend fun saveCoverToCache(bitmap: Bitmap, uri: Uri, previousPath: String?): String? = withContext(Dispatchers.IO) {
        saveCoverBitmapToCache(
            bitmap = bitmap,
            uri = uri,
            previousPath = previousPath,
            maxDimension = GENERATED_COVER_MAX_DIMENSION,
        )
    }

    private fun saveCoverBitmapToCache(
        bitmap: Bitmap,
        uri: Uri,
        previousPath: String?,
        maxDimension: Int,
    ): String? {
        val cacheDir = getCoverCacheDirInternal()
        val file = File(cacheDir, coverFileName(uri, "jpg"))
        var fos: FileOutputStream? = null
        var scaledCopy: Bitmap? = null
        try {
            val bitmapToSave = bitmap.scaledToCanvasLimit(
                maxBytes = COVER_BITMAP_MAX_BYTES,
                maxDimension = maxDimension
            ).also {
                if (it !== bitmap) scaledCopy = it
            }
            fos = FileOutputStream(file)
            bitmapToSave.compress(Bitmap.CompressFormat.JPEG, GENERATED_COVER_JPEG_QUALITY, fos)
            fos.flush()
            Timber.d("Saved cover image to: ${file.absolutePath}")
            deleteCoverCacheEntry(previousPath)
            return file.absolutePath
        } catch (e: Exception) {
            Timber.e(e, "Failed to save cover image to cache for $uri")
            file.delete()
            return null
        } finally {
            fos?.close()
            scaledCopy?.recycle()
        }
    }

    override suspend fun saveEmbeddedCoverToCache(bytes: ByteArray, uri: Uri, extension: String, previousPath: String?): String? = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

        val safeExtension = extension.lowercase().takeIf { it in EMBEDDED_COVER_EXTENSIONS } ?: "png"
        if (canStoreEmbeddedCoverDirectly(bytes.size, bounds.outWidth, bounds.outHeight)) {
            return@withContext saveEmbeddedCoverBytesToCache(bytes, uri, safeExtension, previousPath)
        }

        // Keep the sampled longest edge close to the re-encode target. Allowing one step
        // down to 75% of the target caps the transient bitmap at roughly 15MB instead of
        // decoding a just-over-1600px original at full size only to shrink it immediately.
        // The saved cover then lands at 1200-1600px, never above the target.
        val samplingFloor = (EMBEDDED_COVER_REENCODE_MAX_DIMENSION * 3) / 4
        var sampleSize = 1
        while (
            maxOf(bounds.outWidth, bounds.outHeight) / (sampleSize * 2) >= samplingFloor
        ) {
            sampleSize *= 2
        }

        val decoded = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sampleSize }
        ) ?: return@withContext null

        try {
            return@withContext saveCoverBitmapToCache(
                bitmap = decoded,
                uri = uri,
                previousPath = previousPath,
                maxDimension = EMBEDDED_COVER_REENCODE_MAX_DIMENSION,
            )
        } finally {
            decoded.recycle()
        }
    }

    private fun saveEmbeddedCoverBytesToCache(
        bytes: ByteArray,
        uri: Uri,
        extension: String,
        previousPath: String?,
    ): String? {
        val cacheDir = getCoverCacheDirInternal()
        val file = File(cacheDir, coverFileName(uri, extension))
        return try {
            FileOutputStream(file).use { output -> output.write(bytes) }
            Timber.d("Saved embedded cover image to: ${file.absolutePath}")
            deleteCoverCacheEntry(previousPath)
            file.absolutePath
        } catch (e: Exception) {
            Timber.e(e, "Failed to save embedded cover image to cache for $uri")
            file.delete()
            null
        }
    }

    private fun coverFileName(uri: Uri, extension: String): String =
        "cover_${uri.toString().hashCode()}_${System.currentTimeMillis()}_${System.nanoTime() % 1000}.$extension"

    /** Deletes one superseded cover file; paths outside the cover cache are never touched. */
    private fun deleteCoverCacheEntry(path: String?) {
        if (path.isNullOrBlank()) return
        val file = File(path)
        val parent = runCatching { file.parentFile?.canonicalPath }.getOrNull() ?: return
        val cachePath = runCatching { getCoverCacheDirInternal().canonicalPath }.getOrNull() ?: return
        if (parent != cachePath || !file.isFile) return
        runCatching { file.delete() }
    }

    /**
     * Deletes cover files no row references any more.
     *
     * Saving a cover deletes exactly the file it replaces, so this walk is only needed for files
     * orphaned by failed writes, imports that never committed, or pre-existing caches. It is a
     * maintenance job (run from the startup sweeper), never part of the save path.
     */
    override suspend fun pruneCoverCache(): Int = withContext(Dispatchers.IO) {
        val cacheDir = getCoverCacheDirInternal()
        val cutoff = System.currentTimeMillis() - COVER_CACHE_ORPHAN_GRACE_MILLIS
        // Only files past the grace window are candidates, and the common case is none. Asking the
        // database for the whole library's path list here meant every startup sweep built a
        // multi-megabyte List<String> + HashSet on the weakest part of startup memory
        // (docs/crashlytics-triage.md#270); the backlog is normally empty, so candidates first.
        val candidates = cacheDir.listFiles()
            ?.filter { it.isFile && it.lastModified() <= cutoff }
            .orEmpty()
        if (candidates.isEmpty()) return@withContext 0

        var deleted = 0
        for (batch in candidates.chunked(COVER_CACHE_PATH_QUERY_BATCH)) {
            val referenced = recentFileDao
                .getReferencedCoverPaths(batch.map { it.absolutePath })
                .toHashSet()
            batch.forEach { file ->
                if (file.absolutePath !in referenced &&
                    runCatching { file.delete() }.getOrDefault(false)
                ) {
                    deleted++
                }
            }
        }
        if (deleted > 0) Timber.i("Pruned $deleted orphaned cover files")
        deleted
    }

    private fun deleteCachedCover(filePath: String): Boolean {
        val file = File(filePath)
        val deleted = file.delete()
        if (deleted) {
            Timber.d("Deleted cached cover: $filePath")
        } else {
            Timber.w("Failed to delete cached cover: $filePath")
        }
        return deleted
    }

    override suspend fun migrateBookIdLocally(oldId: String, newId: String) = withContext(Dispatchers.IO) {
        if (oldId == newId) return@withContext
        val sidecars = listOf(
            pdfAnnotationRepository.getAnnotationFilePath(oldId) to pdfAnnotationRepository.getAnnotationFilePath(newId),
            pdfAnnotationRepository.getDeletedAnnotationsFilePath(oldId) to pdfAnnotationRepository.getDeletedAnnotationsFilePath(newId),
            pdfRichTextRepository.getFileForSync(oldId) to pdfRichTextRepository.getFileForSync(newId),
            pageLayoutRepository.getLayoutFile(oldId) to pageLayoutRepository.getLayoutFile(newId),
            pdfTextBoxRepository.getFileForSync(oldId) to pdfTextBoxRepository.getFileForSync(newId),
            pdfHighlightRepository.getFileForSync(oldId) to pdfHighlightRepository.getFileForSync(newId),
        ).filter { (source, target) -> source != target }

        val moved = database.withTransaction {
            val old = recentFileDao.getFileByBookId(oldId) ?: return@withTransaction false
            check(recentFileDao.getFileByBookId(newId) == null &&
                database.pendingFolderAnnotationExportDao().get(newId) == null) {
                "Cannot migrate this book because the destination already has library data."
            }
            recentFileDao.insertOrUpdateFile(old.copy(bookId = newId))
            recentFileDao.moveShelfMemberships(oldId, newId)
            recentFileDao.moveTags(oldId, newId)
            recentFileDao.moveReadingProgress(oldId, newId)
            recentFileDao.moveListeningProgress(oldId, newId)
            recentFileDao.moveNarrationProgress(oldId, newId)
            recentFileDao.movePendingExport(oldId, newId)
            recentFileDao.deleteFilePermanently(listOf(oldId))

            // Keep the old files until Room commits. An interrupted attempt can resume
            // with byte-identical copies, never by overwriting unrelated annotations.
            sidecars.forEach { (source, target) ->
                check(!target.exists() || source.hasSameUtf8ContentAs(target)) {
                    "Cannot migrate this book because its destination has different annotations."
                }
            }
            sidecars.forEach { (source, target) ->
                if (source.exists()) source.withSidecarIoLock {
                    target.withSidecarIoLock {
                        if (!target.exists()) {
                            val stage = File.createTempFile("migrate-", ".tmp", target.parentFile)
                            try {
                                source.inputStream().use { input -> stage.outputStream().use { input.copyTo(it) } }
                                java.nio.file.Files.move(stage.toPath(), target.toPath())
                            } finally {
                                stage.delete()
                            }
                        }
                        check(source.hasSameUtf8ContentAs(target)) {
                            "Book annotations changed during migration. Retry the folder scan."
                        }
                    }
                }
            }
            copyFolderBookPreferences(context, oldId, newId, retireSource = false)
            true
        }
        if (!moved) return@withContext
        copyFolderBookPreferences(context, oldId, newId, retireSource = true)
        sidecars.forEach { (source, target) ->
            source.withSidecarIoLock {
                target.withSidecarIoLock {
                    if (source.hasSameUtf8ContentAs(target)) source.delete()
                }
            }
        }
        ImportedFileCache.clearTemporaryBookDirs(context, oldId)
        ImportedFileCache.clearTemporaryBookDirs(context, newId)
        val oldCache = ImportedFileCache.activeBookDir(context, oldId)
        val newCache = ImportedFileCache.activeBookDir(context, newId)
        if (oldCache.exists() && !newCache.exists()) oldCache.renameTo(newCache)
        Timber.tag("SyncMigration").d("Migrated local sidecars from $oldId to $newId")
    }

    override suspend fun clearLocalCachesForBook(bookId: String) = withContext(Dispatchers.IO) {
        try {
            recentFileDao.getFileByBookId(bookId)?.coverImagePath?.let { deleteCachedCover(it) }
            pdfRichTextRepository.getFileForSync(bookId).delete()
            pageLayoutRepository.getLayoutFile(bookId).delete()
            ImportedFileCache.clearBookCache(context, bookId)
            Timber.d("Cleared local caches for modified book: $bookId")
        } catch (e: Exception) {
            Timber.e(e, "Error clearing caches for $bookId")
        }
    }

    override suspend fun insertDownloads(items: List<RecentFileItem>): Set<String> = withContext(Dispatchers.IO) {
        val rows = recentFileDao.insertDownloads(items.map { it.toRecentFileEntity() })
        items.indices.filter { rows[it] != -1L }.mapTo(hashSetOf()) { items[it].bookId }
    }

    override suspend fun addRecentFiles(items: List<RecentFileItem>) = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext
        items.chunked(900).forEach { chunk ->
            val entities = chunk.map { it.toRecentFileEntity() }
            recentFileDao.insertOrUpdateFiles(entities)
        }
        Timber.d("Batch inserted/updated ${items.size} recent files in DB.")
    }

}

// Missing IDs in a peer snapshot are not deletions. Keep the original fields
// of local-only items and exclude explicit deletes even from stale replays.
internal fun mergeFolderAnnotationItems(
    local: JSONArray, incoming: JSONArray, deleted: Set<String>, preferRemote: Boolean,
): JSONArray {
    val items = linkedMapOf<String, JSONObject>()
    fun add(array: JSONArray, replace: Boolean) {
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val id = item.getString("id")
            require(id.isNotBlank()) { "Cannot merge an annotation without its ID" }
            if (id !in deleted && (replace || id !in items)) items[id] = item
        }
    }
    add(local, true)
    add(incoming, preferRemote)
    return JSONArray(items.values.toList())
}
