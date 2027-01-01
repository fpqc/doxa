package io.github.fpqc.doxa

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.CalibreBundleResult
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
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
internal fun ReaderScreenState.reserveReaderOpen(): ReaderScreenState =
    copy(readerOpenId = nextReaderOpenId(), librarySearchDeepLink = null)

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
    if (item.type in PDF_VIEWER_FILE_TYPES) {
        current.openFixedDocument(item, uri, bookmarks = item.bookmarksJson)
    } else {
        current.beginDocument(item.bookId, item.type, uri).copy(
            selectedEpubUri = uri,
            initialLocator = resume?.locator,
            initialCfi = resume?.cfi,
            initialBookmarksJson = item.bookmarksJson,
            initialHighlightsJson = item.highlightsJson,
        )
    }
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
    source: Uri? = current.selectedPdfUri ?: current.selectedEpubUri,
): ReaderScreenState {
    val session = ReaderSessionOrchestrator.start(
        current.readerSession, ReaderOpenCommand(bookId, fileType, source?.toString().orEmpty()),
    )
    return current.copy(
        readerSession = session, isLoading = session.isLoading, errorMessage = session.errorMessage,
        librarySearchDeepLink = null, readerOpenId = current.nextReaderOpenId(),
    )
}

/**
 * Only replace these fields when the visible document changes. A reservation keeps
 * the outgoing page visible, and extraction recovery resumes the same document.
 */
private fun ReaderScreenState.resetDocument(
    locator: Locator? = null,
    cfi: String? = null,
    page: Int? = null,
    explicit: Boolean = false,
    fromSpeech: Boolean = false,
    temporary: Boolean = false,
    search: SharedLibrarySearchDeepLink? = null,
): ReaderScreenState = copy(
    selectedPdfUri = null,
    fixedDocumentOpenId = 0L,
    selectedEpubUri = null,
    selectedEpubBook = null,
    initialLocator = locator,
    initialCfi = cfi,
    initialBookmarksJson = null,
    initialHighlightsJson = null,
    initialPageInBook = page,
    initialPageInBookIsExplicit = explicit,
    isOpeningFromTtsNotification = fromSpeech,
    isTemporaryExternalOpen = temporary,
    librarySearchDeepLink = search,
)

internal fun ReaderScreenState.closeDocument(): ReaderScreenState =
    closeReaderSession(this).resetDocument()

internal fun ReaderScreenState.failAndCloseDocument(bookId: String, message: String): ReaderScreenState =
    if (selectedBookId != bookId) this
    else markReaderSessionFailed(this, bookId, message, closeReader = true).resetDocument()

internal fun ReaderScreenState.beginDocument(
    bookId: String,
    type: FileType,
    uri: Uri,
    locator: Locator? = null,
    cfi: String? = null,
    page: Int? = null,
    explicit: Boolean = false,
    fromSpeech: Boolean = false,
    temporary: Boolean = false,
    search: SharedLibrarySearchDeepLink? = null,
): ReaderScreenState = startReaderSession(this, bookId, type, uri)
    .resetDocument(locator, cfi, page, explicit, fromSpeech, temporary, search)

internal fun ReaderScreenState.openFixedDocument(
    item: RecentFileItem,
    uri: Uri,
    tabs: AppTabState = tabState,
    page: Int? = item.lastPage,
    explicit: Boolean = false,
    bookmarks: String? = null,
): ReaderScreenState {
    val opening = beginDocument(item.bookId, item.type, uri, page = page, explicit = explicit)
    return markReaderSessionReady(opening, item.bookId).copy(
        selectedPdfUri = uri, tabState = tabs, initialBookmarksJson = bookmarks,
        fixedDocumentOpenId = opening.readerOpenId,
    )
}

internal fun ReaderScreenState.openReflowDocument(
    item: RecentFileItem,
    uri: Uri,
    book: EpubBook,
    page: Int?,
): ReaderScreenState {
    val opening = beginDocument(item.bookId, item.type, uri, locator = Locator(0, 0, 0), page = page, explicit = true)
    return markReaderSessionReady(opening, item.bookId).copy(
        selectedEpubUri = uri,
        selectedEpubBook = book,
        initialBookmarksJson = item.bookmarksJson,
        initialHighlightsJson = item.highlightsJson,
    )
}

/** Rollback copies the session but leaves this PDF visible. A same-URI reopen has a new ID. */
internal fun ReaderScreenState.withFixedSidecars(
    expected: Long,
    uri: Uri,
    full: RecentFileItem,
): ReaderScreenState {
    if (expected == 0L || fixedDocumentOpenId != expected || selectedBookId != full.bookId || selectedPdfUri != uri) return this
    return copy(initialBookmarksJson = full.bookmarksJson, initialHighlightsJson = full.highlightsJson)
}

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
