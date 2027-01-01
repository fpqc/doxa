package io.github.fpqc.doxa.pdf

import android.graphics.Rect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import timber.log.Timber

internal suspend fun PdfPageWordSelection.selectAll(
    pdfDocumentItem: ReaderDocument,
    pdfPageIndex: Int,
    raster: PdfPageRaster
) {
    var page: ReaderPage? = null
    var textPage: ReaderTextPage? = null
    try {
        val charCount = withContext(Dispatchers.IO) {
            page = pdfDocumentItem.openPage(pdfPageIndex)
            textPage = page?.openTextPage()
            textPage?.textPageCountChars() ?: 0
        }

        if (charCount > 0) {
            selectionCharRange.value = Pair(0, charCount)
            val tPage = page
            val tTextPage = textPage
            updateSelectionVisuals(
                pdfDocumentItem,
                pdfPageIndex,
                selectionCharRange.value,
                raster.actualBitmapWidthPx,
                raster.actualBitmapHeightPx,
                raster.currentPageRotation,
                providedPage = tPage,
                providedTextPage = tTextPage
            )
            if (selectedWordScreenRects.isNotEmpty()) {
                val fullText = withContext(Dispatchers.IO) {
                    tTextPage?.textPageGetText(0, charCount)
                }
                if (!fullText.isNullOrBlank()) {
                    val combinedRect = Rect(selectedWordScreenRects.first())
                    selectedWordScreenRects.forEach { combinedRect.union(it) }
                    customMenuState = CustomPdfMenuState(
                        selectedText = fullText,
                        anchorRect = combinedRect,
                        charRange = selectionCharRange.value!!
                    )
                }
            }
        }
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
