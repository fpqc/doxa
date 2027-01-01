package io.github.fpqc.doxa.pdf

import android.graphics.RectF
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.CancellationException
import io.github.fpqc.doxa.pdf.data.VirtualPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

@Composable
internal fun PdfPageSpeechEffect(
    pageIndex: Int,
    virtualPage: VirtualPage?,
    ttsHighlightData: TtsHighlightData?,
    lazyListState: LazyListState?,
    isVerticalScroll: Boolean,
    onTtsHighlightCenterCalculated: ((Float) -> Unit)?,
    pdfDocumentItem: ReaderDocument,
    camera: PdfPageCamera,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    raster: PdfPageRaster
) {
    val zoomed = camera.scale > 1f
    LaunchedEffect(
        zoomed,
        raster,
        pdfDocumentItem,
        pageIndex,
        ttsHighlightData,
        raster.actualBitmapWidthPx,
        raster.actualBitmapHeightPx,
        raster.currentPageRotation,
        lazyListState,
        isVerticalScroll,
        virtualPage
    ) {
        if (zoomed) {
            if (raster.highlightedTextScreenRects.isNotEmpty()) raster.highlightedTextScreenRects =
                emptyList()
            return@LaunchedEffect
        }

        if (ttsHighlightData == null || raster.actualBitmapWidthPx == 0) {
            if (raster.highlightedTextScreenRects.isNotEmpty()) {
                Timber.d("Highlighting: Clearing highlights for page $pageIndex.")
                raster.highlightedTextScreenRects = emptyList()
            }
            return@LaunchedEffect
        }

        if (!isPdfPage) {
            if (raster.highlightedTextScreenRects.isNotEmpty()) raster.highlightedTextScreenRects =
                emptyList()
            return@LaunchedEffect
        }

        try {
            Timber.d(
                "Highlighting (Pdfium): page $pageIndex, index: ${ttsHighlightData.startIndex}, len: ${ttsHighlightData.length}"
            )
            val rects = withContext(Dispatchers.IO) {
                pdfDocumentItem.openPage(pdfPageIndex)?.use { page ->
                    page.openTextPage().use { textPage ->
                        val pdfRectsF = textPage.textPageGetRectsForRanges(
                            intArrayOf(
                                ttsHighlightData.startIndex, ttsHighlightData.length
                            )
                        )?.map { it.rect } ?: emptyList()

                        if (pdfRectsF.isNotEmpty()) {
                            pdfRectsF.mapNotNull { pdfRectF ->
                                page.mapRectToDevice(
                                    startX = 0,
                                    startY = 0,
                                    sizeX = raster.actualBitmapWidthPx,
                                    sizeY = raster.actualBitmapHeightPx,
                                    rotate = raster.currentPageRotation,
                                    coords = pdfRectF
                                ).takeIf {
                                    it.width() > 0 && it.height() > 0
                                }
                            }
                        } else {
                            emptyList()
                        }
                    }
                } ?: emptyList()
            }

            raster.highlightedTextScreenRects = rects

            if (rects.isNotEmpty() && onTtsHighlightCenterCalculated != null) {
                val unionRect = RectF()
                unionRect.set(
                    rects[0].left.toFloat(),
                    rects[0].top.toFloat(),
                    rects[0].right.toFloat(),
                    rects[0].bottom.toFloat()
                )
                for (i in 1 until rects.size) {
                    val r = rects[i]
                    unionRect.union(
                        r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat()
                    )
                }
                onTtsHighlightCenterCalculated(unionRect.centerY())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Highlighting: Error calculating highlights for page $pageIndex: $e")
            raster.highlightedTextScreenRects = emptyList()
        }
    }
}
