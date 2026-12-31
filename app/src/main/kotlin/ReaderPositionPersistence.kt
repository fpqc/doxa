package io.github.fpqc.doxa

import android.net.Uri
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.effectiveReadingPositionModifiedTimestamp
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.data.CapturedPosition
import io.github.fpqc.doxa.pdf.pdfPositionRow
import io.github.fpqc.doxa.shared.isDerivedReflowBookId
import timber.log.Timber

/** Resolve the reader's explicit source inside its write chain, then persist the locator in Room. */
internal class ReaderPositionPersistence(
    private val bookStore: AndroidBookStore,
    private val readerWrites: ReaderStateWrites,
    private val selectedBookRowForManagedFile: suspend (Uri) -> RecentFileItem?,
    private val scheduleReaderMetadataFlush: (String, String) -> Unit,
) {
    fun saveEpubReadingPosition(
        uri: Uri, locator: Locator, positionCfi: String?, progress: Float,
        toStoredPosition: suspend (Locator) -> Locator = { it },
        captured: CapturedPosition? = null
    ) {
        readerWrites.position(uri.toString()) {
            // Resolve only the primary key: the old full 33-column read existed solely to log
            // book metadata that this hot, per-page-turn path never used.
            val bookId = bookStore.getBookIdByUri(uri.toString())
                ?: selectedBookRowForManagedFile(uri)?.bookId
            bookId?.let {
                logCloudSyncTrace {
                    "android.reader.position_save_start book=$it " +
                        "locator={chapter=${locator.chapterIndex} block=${locator.blockIndex} char=${locator.charOffset}} " +
                        "progress=$progress cfi=${positionCfi.cloudSyncPreview()}"
                }
                val positionOperation = cloudFolderOperationId("reader-position", it, "epub")
                val positionCorrelation = cloudFolderSyncCorrelationId("reader-position", it, "epub")
                cloudFolderLogD(
                    "event=reader_position_save_start operation=$positionOperation correlation=$positionCorrelation " +
                        "book=${cloudFolderSafeId(it)} kind=epub " +
                        "chapter=${locator.chapterIndex} block=${locator.blockIndex} char=${locator.charOffset} progress=$progress",
                )
                val point = captured?.let { snapshot -> snapshot.point() ?: return@position }
                val record = if (point == null) SourceResume(toStoredPosition(locator), positionCfi)
                    else SourceResume.authored(point)
                val positionWritten = bookStore.updateEpubReadingPosition(
                    bookId = it, locator = record.locator, positionCfi = record.cfi,
                    progress = point?.let { p -> captured?.layout?.progress(p, progress >= 100f) } ?: progress
                )
                val writeResult = if (positionWritten) "success" else "missing"
                logCloudSyncTrace {
                    "android.reader.position_save_done book=$it result=$writeResult " +
                        "locator={chapter=${locator.chapterIndex} block=${locator.blockIndex} char=${locator.charOffset}} " +
                        "progress=$progress"
                }
                cloudFolderLogD(
                    "event=reader_position_save_end operation=$positionOperation correlation=$positionCorrelation " +
                        "book=${cloudFolderSafeId(it)} kind=epub result=$writeResult " +
                        "afterChapter=${locator.chapterIndex} afterBlock=${locator.blockIndex} " +
                        "afterChar=${locator.charOffset} afterProgress=$progress",
                )
                if (positionWritten && it.isDerivedReflowBookId()) {
                    scheduleReaderMetadataFlush(it.removeSuffix("_reflow"), "reflow_pdf_position")
                }
                scheduleReaderMetadataFlush(it, "epub_position")
            }
        }
    }

    suspend fun savePdfReadingPosition(bookId: String, uri: Uri, page: Int, totalPages: Int, progressPercentage: Float) {
        val progress = progressPercentage.coerceIn(0f, 100f)
        Timber.tag("PdfPositionDebug").i(
            "ViewModel: Save request triggered | Page: $page | Total: $totalPages | Progress: $progress | URI: ${uri.lastPathSegment}"
        )
        val job = readerWrites.position(uri.toString()) {
            val existing = bookStore.pdfPositionRow(bookId, uri)
            existing?.let { book ->
                logCloudSyncTrace {
                    "android.reader.pdf_position_save_start book=${book.bookId} beforeTs=${book.lastModifiedTimestamp} " +
                        "beforeReadTs=${book.effectiveReadingPositionModifiedTimestamp()} page=$page progress=$progress"
                }
                val positionOperation = cloudFolderOperationId("reader-position", book.bookId, "pdf")
                val positionCorrelation = cloudFolderSyncCorrelationId("reader-position", book.bookId, "pdf")
                cloudFolderLogD(
                    "event=reader_position_save_start operation=$positionOperation correlation=$positionCorrelation " +
                        "book=${cloudFolderSafeId(book.bookId)} kind=pdf " +
                        "beforeReadTs=${book.effectiveReadingPositionModifiedTimestamp()} page=$page progress=$progress",
                )
                val positionWritten = bookStore.updatePdfReadingPosition(
                    bookId = book.bookId, page = page, progress = progress
                )
                val writeResult = if (positionWritten) "success" else "missing"
                logCloudSyncTrace {
                    "android.reader.pdf_position_save_done beforeTs=${book.lastModifiedTimestamp} " +
                        "result=$writeResult page=$page progress=$progress"
                }
                cloudFolderLogD(
                    "event=reader_position_save_end operation=$positionOperation correlation=$positionCorrelation " +
                        "book=${cloudFolderSafeId(book.bookId)} kind=pdf result=$writeResult " +
                        "afterPage=$page afterProgress=$progress",
                )
                // Room is the durable record; the cloud copy follows on the
                // slow cadence. See scheduleReaderMetadataFlush.
                if (positionWritten) scheduleReaderMetadataFlush(book.bookId, "pdf_position")
            } ?: run {
                cloudFolderLogW(
                    "event=reader_position_save_skip kind=pdf reason=book_not_found " +
                        "book=${cloudFolderSafeId(uri.lastPathSegment.orEmpty())} page=$page",
                )
                Timber.tag("PdfPositionDebug").e("ViewModel: Skipped PDF position save. The open book no longer matches its library entry.")
            }
        }
        // Preserve the method's existing suspend contract: callers that await
        // a PDF save still observe the committed Room write before returning.
        job.join()
    }
}
