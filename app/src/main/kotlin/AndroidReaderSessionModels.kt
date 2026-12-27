package io.github.fpqc.doxa

import android.net.Uri
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.CalibreBundleResult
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

internal fun closeReaderSession(current: ReaderScreenState): ReaderScreenState =
    current.withReaderSessionState(ReaderSessionOrchestrator.close(current.readerSession))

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
).copy(librarySearchDeepLink = null)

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
