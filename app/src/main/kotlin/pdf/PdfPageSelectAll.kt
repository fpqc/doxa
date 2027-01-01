package io.github.fpqc.doxa.pdf

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import timber.log.Timber

internal suspend fun PdfPageWordSelection.selectAll(
    pdfDocumentItem: ReaderDocument,
    pdfPageIndex: Int,
    raster: PdfPageRaster
) {
    val originalRange = selectionCharRange.value
    var page: ReaderPage? = null
    var textPage: ReaderTextPage? = null
    try {
        val charCount = withContext(Dispatchers.IO) {
            page = pdfDocumentItem.openPage(pdfPageIndex)
            textPage = page?.openTextPage()
            textPage?.textPageCountChars() ?: 0
        }

        if (charCount > 0 && selectionCharRange.value === originalRange) {
            selectionCharRange.value = Pair(0, charCount)
            val range = checkNotNull(selectionCharRange.value)
            val tPage = page
            val tTextPage = textPage
            updateSelectionVisuals(
                pdfDocumentItem,
                pdfPageIndex,
                range,
                raster.actualBitmapWidthPx,
                raster.actualBitmapHeightPx,
                raster.currentPageRotation,
                providedPage = tPage,
                providedTextPage = tTextPage
            )
            if (selectionCharRange.value === range && selectedWordScreenRects.isNotEmpty()) {
                val fullText = withContext(Dispatchers.IO) {
                    tTextPage?.textPageGetText(0, charCount)
                }
                showMenu(range, fullText)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.e(e, "Failed to select all")
    } finally {
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                textPage?.close()
                page?.close()
            }
        }
    }
}
