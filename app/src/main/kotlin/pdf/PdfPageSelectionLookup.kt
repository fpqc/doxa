package io.github.fpqc.doxa.pdf

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withContext
import timber.log.Timber

// Close on IO outside the PDFium mutex. Native close() takes the mutex itself.
private suspend fun <T> ReaderDocument.withSelectionPage(
    index: Int,
    block: suspend (ReaderPage, ReaderTextPage) -> T?
): T? = withContext(Dispatchers.IO) {
    PdfiumEngineProvider.withPdfiumForegroundInteraction {
        PdfiumEngineProvider.withPdfium { openPage(index) }?.use { page ->
            PdfiumEngineProvider.withPdfium { page.openTextPage() }.use { text ->
                block(page, text)
            }
        }
    }
}

internal data class PdfDragMenu(val range: Pair<Int, Int>, val text: String?)

internal suspend fun PdfPageWordSelection.followDrag(
    request: Long,
    positions: ReceiveChannel<Offset>,
    raster: PdfPageRaster,
    document: ReaderDocument,
    index: Int
) {
    var menuText: PdfDragMenu? = null
    try {
        menuText = document.withSelectionPage(index) { page, text ->
            val count = PdfiumEngineProvider.withPdfium { text.textPageCountChars() }
            // Never hold the PDFium lock waiting for input or applying a result on Main.
            for (touch in positions) {
                val handle = activeDraggingHandle ?: return@withSelectionPage null
                val range = selectionCharRange.value ?: return@withSelectionPage null
                val update = PdfiumEngineProvider.withPdfium {
                    resolvePdfiumDragSelectionUpdate(
                        page, text, touch, count, range, handle,
                        raster.actualBitmapWidthPx, raster.actualBitmapHeightPx, raster.currentPageRotation
                    )
                } ?: continue
                withContext(Dispatchers.Main) { applyDrag(request, range, update) }
            }
            val range = selectionCharRange.value ?: return@withSelectionPage null
            val selected = PdfiumEngineProvider.withPdfium { text.textPageGetText(range.first, range.second - range.first) }
            PdfDragMenu(range, selected)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.e(e, "Error updating dragged PDF selection")
    } finally {
        finishDrag(request, menuText)
    }
}

internal suspend fun PdfPageRaster.lookupWord(
    document: ReaderDocument,
    index: Int,
    touch: Offset
): PdfLongPressSelection? {
    val width = actualBitmapWidthPx
    val height = actualBitmapHeightPx
    val rotation = currentPageRotation
    if (touch.x !in 0f..width.toFloat() || touch.y !in 0f..height.toFloat()) return null
    return document.withSelectionPage(index) { openedPage, openedTextPage ->
        PdfiumEngineProvider.withPdfium {
            val pdfCoords = openedPage.mapDeviceCoordsToPage(
                startX = 0,
                startY = 0,
                sizeX = width,
                sizeY = height,
                rotate = rotation,
                deviceX = touch.x.toInt(),
                deviceY = touch.y.toInt()
            )
            val charTolerance = 5.0
            val charIndex = openedTextPage.textPageGetCharIndexAtPos(
                x = pdfCoords.x.toDouble(),
                y = pdfCoords.y.toDouble(),
                xTolerance = charTolerance,
                yTolerance = charTolerance
            )
            if (charIndex == -1) return@withPdfium null

            val pageCharCount = openedTextPage.textPageCountChars()
            val wordBoundaries = findWordBoundaries(
                openedTextPage, charIndex, pageCharCount
            ) ?: return@withPdfium null
            val screenRects = computePdfSelectionScreenRects(
                page = openedPage,
                textPage = openedTextPage,
                charRange = wordBoundaries,
                bitmapWidth = width,
                bitmapHeight = height,
                rotation = rotation
            )
            val selectedText = if (screenRects.isNotEmpty()) {
                openedTextPage.textPageGetText(
                    wordBoundaries.first,
                    wordBoundaries.second - wordBoundaries.first
                )
            } else {
                null
            }
            PdfLongPressSelection(
                range = wordBoundaries,
                screenRects = screenRects,
                text = selectedText
            )
        }
    }
}
