package io.github.fpqc.doxa

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.CalibreBundleResult
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.shared.ImportResult
import io.github.fpqc.doxa.shared.MobileReaderSessionRestoreAction
import io.github.fpqc.doxa.shared.MobileReaderSessionRestoreCandidate
import io.github.fpqc.doxa.shared.ReaderOpenCommand
import io.github.fpqc.doxa.shared.ReaderSessionOrchestrator
import io.github.fpqc.doxa.shared.mobileReaderSessionRestoreAction

data class AndroidPreparedImport(
    val internalUri: Uri,
    val result: ImportResult,
    val bundleResult: CalibreBundleResult? = null,
    val restoredBook: RecentFileItem? = null
) {
    val bookId: String get() = result.bookId
    val type: FileType get() = result.type
}

internal fun readerSessionState(current: ReaderScreenState): AppReaderSessionState = current.readerSession

internal fun androidReaderSessionRestoreAction(
    persistedBookId: String,
    persistedFileTypeName: String?,
    pendingRemovalBookIds: Set<String>,
    item: RecentFileItem?,
    restoreUri: Uri?,
): MobileReaderSessionRestoreAction = mobileReaderSessionRestoreAction(
    persistedBookId = persistedBookId,
    persistedFileTypeName = persistedFileTypeName,
    pendingRemovalBookIds = pendingRemovalBookIds,
    candidate = item?.let {
        MobileReaderSessionRestoreCandidate(
            bookId = it.bookId,
            fileType = it.type,
            isAvailable = it.isAvailable,
            hasReadableLocation = restoreUri != null,
        )
    },
)

private fun ReaderScreenState.nextReaderOpenId(): Long = readerOpenId + 1

/** Supersede pending work but leave the old page visible until a seamless switch is ready. */
internal fun ReaderScreenState.reserveReaderOpen(): ReaderScreenState = copy(readerOpenId = nextReaderOpenId())

internal fun ReaderScreenState.canStartReaderRestore(expected: Long): Boolean =
    readerOpenId == expected && selectedBookId == null && selectedPdfUri == null && selectedEpubUri == null

/** Recheck on every CAS retry. A rejected restore must never borrow the winning request's ID. */
internal fun MutableStateFlow<ReaderScreenState>.startReaderRestore(
    expected: Long,
    item: RecentFileItem,
    uri: Uri,
    resume: SourceResume? = null,
): Long? = updateAndGet { current ->
    if (!current.canStartReaderRestore(expected)) return null
    val fixed = item.type in PDF_VIEWER_FILE_TYPES
    val opening = startReaderSession(current, item.bookId, item.type)
    val session = if (fixed) markReaderSessionReady(opening, item.bookId) else opening
    session.copy(
        selectedPdfUri = if (fixed) uri else null,
        selectedEpubBook = null,
        selectedEpubUri = if (fixed) null else uri,
        initialLocator = if (fixed) null else resume?.locator,
        initialCfi = if (fixed) null else resume?.cfi,
        initialBookmarksJson = item.bookmarksJson,
        initialHighlightsJson = if (fixed) null else item.highlightsJson,
        initialPageInBook = if (fixed) item.lastPage else null,
        initialPageInBookIsExplicit = false,
        isOpeningFromTtsNotification = false,
    )
}.readerOpenId

internal fun MutableStateFlow<ReaderScreenState>.startReaderRecovery(
    expected: Long,
    bookId: String,
    type: FileType,
    uri: Uri,
): Long? = updateAndGet { current ->
    if (!current.isCurrentOpen(expected, bookId) || current.selectedEpubUri != uri) return null
    startReaderSession(current, bookId, type)
}.readerOpenId

internal fun closeReaderSession(current: ReaderScreenState): ReaderScreenState =
    current.withReaderSessionState(ReaderSessionOrchestrator.close(current.readerSession)).copy(readerOpenId = current.nextReaderOpenId())

internal fun startReaderSession(
    current: ReaderScreenState,
    bookId: String,
    fileType: FileType,
): ReaderScreenState = current.withReaderSessionState(
    ReaderSessionOrchestrator.start(
        current.readerSession,
        ReaderOpenCommand(
            bookId,
            fileType,
            current.selectedPdfUri?.toString() ?: current.selectedEpubUri?.toString().orEmpty(),
        ),
    ),
).copy(librarySearchDeepLink = null, readerOpenId = current.nextReaderOpenId())

internal fun ReaderScreenState.isCurrentOpen(request: Long, bookId: String): Boolean =
    readerOpenId == request && selectedBookId == bookId

internal fun ReaderScreenState.completeReflowOpen(request: Long, bookId: String, book: EpubBook): ReaderScreenState =
    if (isCurrentOpen(request, bookId)) markReaderSessionReady(this, bookId).copy(selectedEpubBook = book)
    else this

internal fun ReaderScreenState.failReflowOpen(request: Long, bookId: String, message: String): ReaderScreenState =
    if (isCurrentOpen(request, bookId)) markReaderSessionFailed(this, bookId, message)
    else this

internal fun markReaderSessionReady(current: ReaderScreenState, bookId: String): ReaderScreenState =
    current.withReaderSessionState(ReaderSessionOrchestrator.ready(current.readerSession, bookId))

internal fun markReaderSessionFailed(
    current: ReaderScreenState,
    bookId: String,
    message: String?,
    closeReader: Boolean = false,
): ReaderScreenState = current.withReaderSessionState(
    ReaderSessionOrchestrator.failed(current.readerSession, bookId, message, closeReader),
)

private fun ReaderScreenState.withReaderSessionState(session: AppReaderSessionState): ReaderScreenState = copy(
    readerSession = session,
    isLoading = session.isLoading,
    errorMessage = session.errorMessage,
)
