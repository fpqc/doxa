package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.MutableState
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationSessionAction
import io.github.fpqc.doxa.shared.pdf.reduce
import io.github.fpqc.doxa.shared.shouldApplyAnnotationSnapshot

internal fun pdfInitialDisplayPage(tabPage: Int?, requestedPage: Int?, explicit: Boolean, fallback: Int?): Int? =
    if (explicit) requestedPage ?: tabPage ?: fallback else tabPage ?: requestedPage ?: fallback

internal fun PdfViewerSurfaceState.resetPdfOpen() {
    var title by documentMetadataTitle
    var printBlocked by isPrintBlockedForPasswordProtectedPdf
    var pages by virtualPages
    var loaded by loadedPageLayoutBookId
    val prompting by showPasswordDialog
    var failed by isPasswordError
    title = null
    printBlocked = false
    pages = emptyList()
    loaded = null
    if (prompting) failed = false
}

internal fun PdfViewerSurfaceState.bindPdfBook(plan: SharedPdfDocumentOpenBookPlan, snapshot: String?) {
    // The sidecar loader only runs on a book change. Resetting on a password retry
    // or a same-book split-pane reopen would strand the ink session in EMPTY.
    if (plan.shouldResetSidecarState) {
        var session by annotationSession
        var ink by allAnnotations
        var active by currentBookId
        session = session.reduce(SharedPdfAnnotationSessionAction.Reset)
        ink = emptyMap()
        textBoxes.clear()
        userHighlights.clear()
        undoStack.clear()
        redoStack.clear()
        erasedAnnotationsFromStroke.clear()
        drawingState.onDrawCancel()
        active = plan.bookId
    }
    // A dirty tab owns even an explicitly empty set until the database catches up (#556).
    val book = plan.bookId
    var marks by bookmarks
    val local = bookmarkCache[book] ?: marks
    val incoming = loadPdfBookmarksFromJson(snapshot)
    marks = if (shouldApplyAnnotationSnapshot(book in bookmarkDirtyBookIds, local.size, snapshot, incoming.size)) {
        incoming
    } else local
    bookmarkCache[book] = marks
}

internal fun PdfViewerSurfaceState.attachPdfDocument(
    item: DocumentCacheItem,
    pageRatios: PdfViewerMutableValue<List<Float>>,
    outline: MutableState<List<TocEntry>>,
    loading: MutableState<Boolean>,
) {
    var document by pdfDocument
    var title by documentMetadataTitle
    var count by totalPages
    var ratios by pageRatios
    var printBlocked by isPrintBlockedForPasswordProtectedPdf
    var ready by isDocumentReady
    var prompting by showPasswordDialog
    var failed by isPasswordError
    document = item.doc
    title = item.metadataTitle
    count = item.totalPages
    ratios = item.pageAspectRatios
    outline.value = item.flatTableOfContents
    printBlocked = item.isPasswordProtectedPdf
    ready = true
    loading.value = false
    if (item.totalPages > 0) {
        prompting = false
        failed = false
    }
}

internal fun PdfViewerSurfaceState.reportPdfOpenFailure(error: Throwable, attemptedPassword: Boolean) {
    if (error.toString().contains("PasswordException") || error.cause?.toString()?.contains("PasswordException") == true) {
        // Only the focused pane renders the prompt. Leave the request pending across focus changes.
        var prompting by showPasswordDialog
        var failed by isPasswordError
        failed = attemptedPassword
        prompting = true
    } else {
        var message by errorMessage
        message = context.getString(R.string.error_loading_document_format, error.localizedMessage)
    }
}
