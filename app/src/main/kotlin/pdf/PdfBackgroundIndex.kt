package io.github.fpqc.doxa.pdf

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import timber.log.Timber

// A cancelled job must still wait for the renderer before closing its document.
internal suspend fun closeIndexedPdf(close: () -> Unit) {
    withContext(NonCancellable) {
        PdfiumEngineProvider.withPdfium { close() }
    }
}

internal suspend inline fun indexMissingPages(
    existing: Set<Int>,
    pageCount: Int,
    progress: (Float) -> Unit,
    index: (Int) -> Unit,
) {
    var completed = existing.count { it in 0 until pageCount }
    progress(completed.toFloat() / pageCount)
    for (page in 0 until pageCount) {
        if (page in existing) continue
        currentCoroutineContext().ensureActive()
        try {
            index(page)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Indexer: Failed on page $page")
        }
        completed++
        if (completed % 5 == 0 || completed == pageCount) progress(completed.toFloat() / pageCount)
    }
}
