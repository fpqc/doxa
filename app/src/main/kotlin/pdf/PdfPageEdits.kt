package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.MainViewModel.PageModificationResult
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.pdf.data.VirtualPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Called inside the mount's page-edit queue, after any earlier insert or delete has settled. */
internal suspend fun PdfViewerSurfaceState.editPage(saves: PdfDocumentSaves, book: String, insert: Boolean) {
    val ready by isDocumentReady
    val loaded by loadedPageLayoutBookId
    val pages by virtualPages
    val before = pages
    if (!canManagePdfVirtualPages(ready, book, loaded, before.size)) return

    val index = if (insert) (currentPage + 1).coerceIn(0, before.size) else currentPage
    if (!insert && index !in before.indices) return
    val reference = if (insert) {
        val document by pdfDocument
        referenceSize(before[currentPage.coerceIn(before.indices)], document)
    } else null

    val active by currentBookId
    if (documentSaves !== saves || active != book || pages !== before) return
    val marks by bookmarks
    val ink by allAnnotations
    val originalInk = ink
    val controller = richTextController
    val json = serializePdfBookmarksToJson(marks)
    // Only publish the new display layout after the sidecar write succeeds. An optimistic
    // insert used to shift text, ink and undo history even when storage was full.
    val result = withContext(NonCancellable) {
        val saved = try {
            if (reference != null) {
                viewModel.addPage(
                    book, before, index, originalInk, json, reference.first, reference.second,
                    wasManuallyAdded = true,
                )
            } else {
                viewModel.removePage(book, before, index, originalInk, json)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to save PDF page layout")
            if (documentSaves === saves && active == book) {
                showBanner(context.getString(R.string.error_saving_pdf, e.localizedMessage ?: e.javaClass.simpleName), isError = true)
            }
            return@withContext null
        }
        controller?.remapPagesForLayoutChange(before, saved.layout)
        saved
    } ?: return

    if (documentSaves !== saves || active != book) return
    // Preserve strokes completed while the layout was saving.
    val committed = if (ink === originalInk) result else result.copy(
        annotations = remapPdfAnnotationsForLayoutChange(before, result.layout, ink)
    )
    applyPageEdit(book, before, committed)
    showBanner(if (insert) "Page added at ${index + 1}" else "Page deleted")
    navigateAfterEdit(index, insert, result.layout.size)
}

private suspend fun referenceSize(page: VirtualPage, document: ReaderDocument?): Pair<Int, Int> = when (page) {
    is VirtualPage.BlankPage -> page.width to page.height
    is VirtualPage.PdfPage -> withContext(Dispatchers.IO) {
        try {
            document?.openPage(page.pdfIndex)?.use {
                val width = it.getPageWidthPoint()
                val height = it.getPageHeightPoint()
                when (it.getPageRotation()) {
                    90, 270 -> height to width
                    else -> width to height
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Using default PDF page dimensions")
            null
        } ?: (595 to 842)
    }
}

private fun PdfViewerSurfaceState.applyPageEdit(
    book: String,
    before: List<VirtualPage>,
    result: PageModificationResult,
) {
    var version by pageLayoutMutationVersion
    var pages by virtualPages
    var ink by allAnnotations
    var marks by bookmarks
    val after = result.layout
    val boxes = remapPdfTextBoxesForLayoutChange(before, after, textBoxes)
    val highlights = remapPdfUserHighlightsForLayoutChange(before, after, userHighlights)
    val undo = remapPdfHistoryActionsForLayoutChange(before, after, undoStack)
    val redo = remapPdfHistoryActionsForLayoutChange(before, after, redoStack)
    version++
    pages = after
    ink = result.annotations
    textBoxes.clear()
    textBoxes.addAll(boxes)
    userHighlights.clear()
    userHighlights.addAll(highlights)
    undoStack.clear()
    undoStack.addAll(undo)
    redoStack.clear()
    redoStack.addAll(redo)
    marks = loadPdfBookmarksFromJson(result.bookmarksJson)
    bookmarkCache[book] = marks
    bookmarkDirtyBookIds.add(book)
    viewModel.saveBookmarksUserEdit(book, result.bookmarksJson, effectivePdfUri)
}

private suspend fun PdfViewerSurfaceState.navigateAfterEdit(index: Int, insert: Boolean, count: Int) {
    val mode by displayMode
    val target = if (insert) index else (count - 1).coerceAtLeast(0)
    if (!insert && index <= target) return
    when {
        mode != DisplayMode.PAGINATION -> verticalReaderState.scrollToPage(target)
        !insert -> scrollPaginationToDisplayPage(target)
        totalDisplayPages == count -> animatePaginationToDisplayPage(target)
        // Wait for the inserted page to exist before mapping it to a spread.
        else -> pendingPaginationSpreadRestorePage.value = target
    }
}
