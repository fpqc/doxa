package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.pdf.data.PdfTextRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.coroutines.coroutineContext

/**
 * Called on IO immediately after opening. Only one main-thread handoff can transfer
 * ownership to the pane. A canceled dispatcher return must not close an accepted document.
 */
internal suspend fun ReaderDocument.prepareForDisplay(
    bookId: String,
    repository: PdfTextRepository,
    protectedForPrint: () -> Boolean,
    main: CoroutineDispatcher = Dispatchers.Main,
    publish: (DocumentCacheItem) -> Boolean,
): DocumentCacheItem? {
    var accepted = false
    try {
        coroutineContext.ensureActive()
        val printBlocked = protectedForPrint()
        val title = (this as? PdfDocumentWrapper)?.let { wrapper ->
            PdfiumEngineProvider.withPdfium {
                wrapper.pdfDocument.getDocumentMeta().title?.takeIf { it.isNotBlank() }
            }
        }
        val count = getPageCount()
        val toc = if (count <= 0) emptyList() else try {
            flattenToc(getTableOfContents())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Failed to load TOC")
            emptyList()
        }
        val ratios = if (count <= 0) emptyList() else {
            repository.getPageRatios(bookId)?.takeIf { it.size == count } ?: run {
                val first = pageRatio(0) ?: 1f
                List(count) { first }
            }
        }
        val item = DocumentCacheItem(this, count, ratios, toc, printBlocked, title)
        withContext(main) {
            ensureActive()
            accepted = publish(item)
        }
        return item.takeIf { accepted }
    } finally {
        if (!accepted) {
            try {
                close()
            } catch (e: Exception) {
                Timber.e(e, "Failed to close unpublished document")
            }
        }
    }
}

private suspend fun ReaderDocument.pageRatio(index: Int): Float? = openPage(index)?.use { page ->
    val width = page.getPageWidthPoint()
    val height = page.getPageHeightPoint()
    if (height > 0) width.toFloat() / height else 1f
}

internal suspend fun DocumentCacheItem.refinePageRatios(): List<Float>? {
    var changed: MutableList<Float>? = null
    for (page in 1 until totalPages) {
        coroutineContext.ensureActive()
        try {
            val ratio = doc.pageRatio(page) ?: continue
            if (ratio != pageAspectRatios[page]) {
                val refined = changed ?: pageAspectRatios.toMutableList().also { changed = it }
                refined[page] = ratio
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Failed to calculate ratio for page $page")
        }
    }
    return changed
}

/**
 * Run from the pane's main-thread open effect on both initial load and tab restore.
 * Leaving mid-scan keeps the estimate retryable. Even an unchanged pass finishes the entry.
 */
internal suspend fun DocumentCache.finishPageRatios(
    bookId: String,
    item: DocumentCacheItem,
    repository: PdfTextRepository,
    io: CoroutineDispatcher = Dispatchers.IO,
    isCurrent: () -> Boolean,
    display: (List<Float>) -> Unit,
) {
    if (item.ratiosChecked) return
    val changed = withContext(io) { item.refinePageRatios() }
    if (!isCurrent() || !refine(bookId, item, changed ?: item.pageAspectRatios)) return
    if (changed != null) {
        // Intermediate replacements move every following page under an active scroll.
        display(changed)
        try {
            repository.savePageRatios(bookId, changed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Failed to cache PDF page ratios")
        }
    }
}
