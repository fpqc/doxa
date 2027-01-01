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
import io.github.fpqc.doxa.pdf.PdfCoverGenerator
import io.github.fpqc.doxa.pdf.PdfiumCoreProvider
import io.github.fpqc.doxa.pdf.PdfiumEngineProvider
import io.github.fpqc.doxa.pptx.PptxCoverGenerator
import io.github.fpqc.doxa.search.LibraryContentSearch
import java.io.File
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
        val newItem = prepareRecord(
            uri, type, bookId, epubBook, customDisplayName, isRecent, sourceFolderUri, bundleResult,
            isNewBook, addStart,
        )
        bookStore.addRecentFile(newItem)
        if (isNewBook && sourceFolderUri == null) {
            if (batch != null) batch.add(bookId) else sftp?.added(listOf(bookId))
        }
        Timber.i("Added/Updated ${newItem.displayName} ($type) to recent files via repository.")

        contentSearch.indexImport(newItem)
    }

    private suspend fun prepareRecord(
        uri: Uri,
        type: FileType,
        bookId: String,
        epubBook: EpubBook?,
        customDisplayName: String?,
        isRecent: Boolean,
        sourceFolderUri: String?,
        bundleResult: CalibreBundleResult?,
        isNewBook: Boolean,
        addStart: Long,
    ): RecentFileItem {

        val fileSize = run {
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
        }
        val fileContentModifiedTimestamp = run {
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
        }

        val existingItem = bookStore.getFileByBookId(bookId)
        val displayName = customDisplayName ?: existingItem?.displayName ?: getFileNameFromUri(
            uri, appContext
        ) ?: "Unknown File"

        var coverPath: String? = bundleResult?.coverCachePath
        var title: String? = bundleResult?.title
        var author: String? = bundleResult?.author
        var seriesName: String? = bundleResult?.seriesName
        var seriesIndex: Double? = bundleResult?.seriesIndex
        var description: String? = bundleResult?.description
        val finalBookMetadata = epubBook ?: if (bundleResult == null && type in EPUB_READER_FILE_TYPES) {
            readMetadata(uri, type, bookId, displayName, addStart)
        } else null

        if (type in EPUB_READER_FILE_TYPES && finalBookMetadata != null) {
            title = title ?: finalBookMetadata.title.takeIf { it.isNotBlank() && it != "content" } ?: displayName

            author = author ?: finalBookMetadata.author.takeIf {
                it.isNotBlank() && !it.equals("Unknown", ignoreCase = true)
            }

            if (coverPath == null) {
                finalBookMetadata.coverImage?.let { cover ->
                    coverPath = bookArtifactStore.saveCoverToCache(cover, uri)
                }
            }

            seriesName = seriesName ?: finalBookMetadata.seriesName
            seriesIndex = seriesIndex ?: finalBookMetadata.seriesIndex
            description = description ?: finalBookMetadata.description
        } else if (type in PDF_VIEWER_FILE_TYPES) {
            if (type in COMIC_ARCHIVE_FILE_TYPES && uri.scheme != "opds-pse") {
                // A streamed OPDS comic has no archive to read; only local files
                // carry a ComicInfo.xml sidecar.
                val comicMetadata = runCatching {
                    ComicInfoArchiveReader.read(
                        type = type,
                        openStream = { appContext.contentResolver.openInputStream(uri) },
                        openFileDescriptor = { appContext.contentResolver.openFileDescriptor(uri, "r") },
                        cacheDir = appContext.cacheDir
                    )
                }.onFailure { Timber.w(it, "Failed to extract ComicInfo.xml for $displayName") }
                    .getOrNull()

                title = title ?: comicMetadata?.title?.takeIf { it.isNotBlank() && !it.equals("content", ignoreCase = true) }
                author = author ?: comicMetadata?.author?.takeIf {
                    it.isNotBlank() && !it.equals("Unknown", ignoreCase = true)
                }
                description = description ?: comicMetadata?.description
                seriesName = seriesName ?: comicMetadata?.seriesName
                seriesIndex = seriesIndex ?: comicMetadata?.seriesIndex
            }
            title = title ?: displayName

            if (type == FileType.PDF) {
                try {
                    appContext.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        PdfiumEngineProvider.withPdfium {
                            PdfiumCoreProvider.core.newDocument(pfd).use { pdfDocument ->
                                val meta = pdfDocument.getDocumentMeta()

                                val extractedTitle = meta.title
                                if (!extractedTitle.isNullOrBlank() && title == displayName) {
                                    title = extractedTitle
                                }

                                val extractedAuthor = meta.author
                                if (!extractedAuthor.isNullOrBlank() && author == null) {
                                    author = extractedAuthor
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Timber.e(e, "Failed to extract PDF title using PdfiumCore")
                }

                if (coverPath == null) {
                    val pdfCoverGenerator = PdfCoverGenerator(appContext)
                    val coverBitmap = pdfCoverGenerator.generateCover(uri)
                    if (coverBitmap != null) {
                        coverPath = bookArtifactStore.saveCoverToCache(coverBitmap, uri)
                    }
                }
            } else if (type == FileType.PPTX) {
                if (coverPath == null) {
                    val pptxCoverGenerator = PptxCoverGenerator(appContext)
                    val coverBitmap = pptxCoverGenerator.generateCover(uri)
                    if (coverBitmap != null) {
                        coverPath = bookArtifactStore.saveCoverToCache(coverBitmap, uri)
                    }
                }
            }
            // Comic archives intentionally fall through to the generic thumbnail below: it renders
            // page one from the CBZ stream itself instead of copying the whole archive into cache.
        }
        if (coverPath == null) {
            val thumbnailItem = RecentFileItem(
                bookId = bookId,
                uriString = uri.toString(),
                type = type,
                displayName = displayName,
                timestamp = System.currentTimeMillis(),
                title = title,
                author = author,
                isRecent = isRecent,
                sourceFolderUri = sourceFolderUri,
                fileSize = fileSize,
                fileContentModifiedTimestamp = fileContentModifiedTimestamp,
                seriesName = seriesName,
                seriesIndex = seriesIndex,
                description = description
            )
            try {
                ContentThumbnailGenerator(appContext).generate(thumbnailItem)?.let { thumbnail ->
                    try {
                        coverPath = bookArtifactStore.saveCoverToCache(thumbnail, uri)
                    } finally {
                        thumbnail.recycle()
                    }
                }
            } catch (e: Exception) {
                Timber.w(e, "Failed to generate content thumbnail for $displayName")
            }
        }

        val newLastModifiedTimestamp =
            existingItem?.lastModifiedTimestamp ?: System.currentTimeMillis()

        val newItem = RecentFileItem(
            bookId = bookId,
            uriString = uri.toString(),
            type = type,
            displayName = displayName,
            timestamp = System.currentTimeMillis(),
            coverImagePath = coverPath,
            title = title,
            author = author,
            isAvailable = true,
            lastModifiedTimestamp = newLastModifiedTimestamp,
            isDeleted = false,
            isRecent = isRecent,
            sourceFolderUri = sourceFolderUri,
            fileSize = fileSize,
            fileContentModifiedTimestamp = fileContentModifiedTimestamp,
            seriesName = seriesName,
            seriesIndex = seriesIndex,
            description = description
        )
        if (type in PDF_VIEWER_FILE_TYPES) {
            Timber.tag(PDF_RENAME_TRACE_TAG).i(
                "viewModel.addFileToRecent.pdf bookId=$bookId uri=$uri displayName=$displayName " +
                    "title=$title existingCustomName=${existingItem?.customName} " +
                    "existingTitle=${existingItem?.title} isNewBook=$isNewBook sourceFolderUri=$sourceFolderUri"
            )
        }
        return newItem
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
        } catch (e: Exception) {
            Timber.e(e, "Failed to parse metadata for book: $displayName. Proceeding with basic info.")
            null
        } finally {
            Timber.tag("FileOpenPerf")
                .d("[$bookId] addFileToRecent COMPLETE | totalElapsed=${System.currentTimeMillis() - addStart}ms")
        }
    }
}
