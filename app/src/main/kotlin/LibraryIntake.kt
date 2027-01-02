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
package io.github.fpqc.doxa

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.CalibreBundleResult
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.pdf.PdfiumCoreProvider
import io.github.fpqc.doxa.pdf.PdfiumEngineProvider
import io.github.fpqc.doxa.search.LibraryContentSearch
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/** One intake per reader host. Only metadata-only parsing is serialized. */
internal class LibraryIntake(
    private val appContext: Context,
    private val graph: AndroidAppGraph,
    private val sftp: LibrarySftp?,
    private val contentSearch: LibraryContentSearch,
    private val activeCloud: () -> LibrarySftp? = { sftp },
) {
    private val importMutex = Mutex()
    private val bookStore = graph.bookStore
    private val bookArtifactStore = graph.bookArtifactStore

    suspend fun record(
        uri: Uri,
        type: FileType,
        bookId: String,
        epubBook: EpubBook? = null,
        customDisplayName: String? = null,
        isRecent: Boolean,
        sourceFolderUri: String? = null,
        bundleResult: CalibreBundleResult? = null,
        batch: MutableList<String>? = null
    ) = withContext(Dispatchers.IO) {
        val addStart = System.currentTimeMillis()
        Timber.tag("FileOpenPerf")
            .d("[$bookId] addFileToRecent START | type=$type | hasEpubBook=${epubBook != null}")
        // Admission reflects the initial lookup. Read again after provider IO for display metadata.
        val isNewBook = bookStore.getFileByBookId(bookId) == null
        val fileSize = size(uri)
        val modified = modified(uri)
        val existingItem = bookStore.getFileByBookId(bookId)
        val displayName = customDisplayName ?: existingItem?.displayName
            ?: getFileNameFromUri(uri, appContext) ?: "Unknown File"
        val now = System.currentTimeMillis()
        val initial = RecentFileItem(
            bookId = bookId,
            uriString = uri.toString(),
            type = type,
            displayName = displayName,
            timestamp = now,
            coverImagePath = bundleResult?.coverCachePath,
            title = bundleResult?.title,
            author = bundleResult?.author,
            isAvailable = true,
            lastModifiedTimestamp = existingItem?.lastModifiedTimestamp ?: now,
            isDeleted = false,
            isRecent = isRecent,
            sourceFolderUri = sourceFolderUri,
            fileSize = fileSize,
            fileContentModifiedTimestamp = modified,
            seriesName = bundleResult?.seriesName,
            seriesIndex = bundleResult?.seriesIndex,
            description = bundleResult?.description,
        )
        val described = when {
            type in EPUB_READER_FILE_TYPES -> {
                val parsed = epubBook ?: if (bundleResult == null) {
                    readMetadata(uri, type, bookId, displayName, addStart)
                } else null
                if (parsed == null) initial else initial.withParsedBook(uri, parsed)
            }
            type == FileType.PDF -> initial.withPdfMetadata(uri)
            type in COMIC_ARCHIVE_FILE_TYPES && uri.scheme != "opds-pse" -> initial.withComicMetadata(uri)
            type in PDF_VIEWER_FILE_TYPES -> initial.copy(title = initial.title ?: displayName)
            else -> initial
        }
        val newItem = described.withThumbnail(uri)
        if (type in PDF_VIEWER_FILE_TYPES) {
            Timber.tag(PDF_RENAME_TRACE_TAG).i(
                "viewModel.addFileToRecent.pdf bookId=$bookId uri=$uri displayName=$displayName " +
                    "title=${newItem.title} existingCustomName=${existingItem?.customName} " +
                    "existingTitle=${existingItem?.title} isNewBook=$isNewBook sourceFolderUri=$sourceFolderUri"
            )
        }
        bookStore.addRecentFile(newItem)
        if (isNewBook && sourceFolderUri == null) {
            if (batch != null) batch.add(bookId) else activeCloud()?.added(listOf(bookId))
        }
        Timber.i("Added/Updated ${newItem.displayName} ($type) to recent files via repository.")

        contentSearch.indexImport(newItem)
    }

    private fun size(uri: Uri): Long =
        try {
            if (uri.scheme == "file") {
                uri.path?.let { File(it).length() } ?: 0L
            } else {
                appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIndex != -1) cursor.getLong(sizeIndex) else 0L
                    } else 0L
                } ?: 0L
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to get file size for $uri")
            0L
        }

    private fun modified(uri: Uri): Long =
        try {
            if (uri.scheme == "file") {
                uri.path?.let { File(it).lastModified() } ?: 0L
            } else {
                DocumentFile.fromSingleUri(appContext, uri)?.lastModified() ?: 0L
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to get file modified time for $uri")
            0L
        }

    private suspend fun RecentFileItem.withParsedBook(uri: Uri, book: EpubBook) = copy(
        title = title ?: book.title.takeIf { it.isNotBlank() && it != "content" } ?: displayName,
        author = author ?: book.author.takeIf { it.isNotBlank() && !it.equals("Unknown", true) },
        coverImagePath = coverImagePath ?: book.coverImage?.let { bookArtifactStore.saveCoverToCache(it, uri) },
        seriesName = seriesName ?: book.seriesName,
        seriesIndex = seriesIndex ?: book.seriesIndex,
        description = description ?: book.description,
    )

    private fun RecentFileItem.withComicMetadata(uri: Uri): RecentFileItem {
        val comicMetadata = runCatching {
            ComicInfoArchiveReader.read(
                type = type,
                openStream = { appContext.contentResolver.openInputStream(uri) },
                openFileDescriptor = { appContext.contentResolver.openFileDescriptor(uri, "r") },
                cacheDir = appContext.cacheDir
            )
        }.onFailure { Timber.w(it, "Failed to extract ComicInfo.xml for $displayName") }
            .getOrNull()

        return copy(
            title = title ?: comicMetadata?.title?.takeIf { it.isNotBlank() && !it.equals("content", true) }
                ?: displayName,
            author = author ?: comicMetadata?.author?.takeIf { it.isNotBlank() && !it.equals("Unknown", true) },
            description = description ?: comicMetadata?.description,
            seriesName = seriesName ?: comicMetadata?.seriesName,
            seriesIndex = seriesIndex ?: comicMetadata?.seriesIndex,
        )
    }

    private suspend fun RecentFileItem.withPdfMetadata(uri: Uri): RecentFileItem {
        val fallback = title ?: displayName
        val meta = try {
            appContext.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfiumEngineProvider.withPdfium {
                    PdfiumCoreProvider.core.newDocument(pfd).use { it.getDocumentMeta() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to extract PDF metadata")
            null
        }
        return copy(
            title = meta?.title?.takeIf { fallback == displayName && it.isNotBlank() } ?: fallback,
            author = author ?: meta?.author?.takeIf { it.isNotBlank() },
        )
    }

    /** Parsed covers are borrowed. Only thumbnails allocated here belong to this import. */
    private suspend fun RecentFileItem.withThumbnail(uri: Uri): RecentFileItem {
        if (coverImagePath != null) return this
        return try {
            val thumbnail = ContentThumbnailGenerator(appContext).generate(this) ?: return this
            try {
                copy(coverImagePath = bookArtifactStore.saveCoverToCache(thumbnail, uri))
            } finally {
                thumbnail.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Failed to generate content thumbnail for $displayName")
            this
        }
    }

    private suspend fun readMetadata(
        uri: Uri,
        type: FileType,
        bookId: String,
        displayName: String,
        addStart: Long,
    ): EpubBook? {
        Timber.d("Parsing downloaded book for cover/metadata: $displayName")
        Timber.tag("FileOpenPerf").d("[$bookId] addFileToRecent: Starting metadata parsing (no book provided)")
        val parseStart = System.currentTimeMillis()
        return try {
            val book = importMutex.withLock {
                appContext.contentResolver.openInputStream(uri)?.use { inputStream ->
                    when (type) {
                        FileType.EPUB -> {
                            graph.epubParser.createEpubBook(
                                inputStream = inputStream,
                                bookId = bookId,
                                originalBookNameHint = displayName,
                                parseContent = false
                            )
                        }
                        FileType.MOBI -> {
                            graph.mobiParser.createMobiBook(
                                inputStream = inputStream,
                                bookId = bookId,
                                originalBookNameHint = displayName,
                                parseContent = false
                            )
                        }
                        FileType.FB2 -> {
                            graph.fb2Parser.createFb2Book(
                                inputStream = inputStream,
                                bookId = bookId,
                                originalBookNameHint = displayName,
                                parseContent = false
                            )
                        }
                        FileType.ODT, FileType.FODT -> {
                            graph.odtParser.createOdtBook(
                                inputStream = inputStream,
                                bookId = bookId,
                                originalBookNameHint = displayName,
                                isFlat = type == FileType.FODT,
                                parseContent = false
                            )
                        }
                        else -> {
                            graph.singleFileImporter.importSingleFile(
                                inputStream,
                                type,
                                originalBookNameHint = displayName,
                                bookId = bookId,
                                parseContent = false
                            )
                        }
                    }
                }
            }
            Timber.tag("FileOpenPerf")
                .d("[$bookId] addFileToRecent: Metadata parsing completed | elapsed=${System.currentTimeMillis() - parseStart}ms")
            book
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to parse metadata for book: $displayName. Proceeding with basic info.")
            null
        } finally {
            Timber.tag("FileOpenPerf")
                .d("[$bookId] addFileToRecent COMPLETE | totalElapsed=${System.currentTimeMillis() - addStart}ms")
        }
    }
}
