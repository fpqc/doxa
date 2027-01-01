package io.github.fpqc.doxa.pdf

import androidx.compose.ui.unit.Density
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.pdf.data.VirtualPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.coroutines.cancellation.CancellationException

@Composable
internal fun RenderPdfPageBitmap(
    pageIndex: Int,
    virtualPage: VirtualPage?,
    externalScale: Float,
    isVerticalScroll: Boolean,
    isVisible: Boolean,
    pdfDocumentItem: ReaderDocument,
    targetPageId: String,
    raster: PdfPageRaster,
    density: Density,
    context: Context,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    currentContainerMaxWidth: Dp,
    currentContainerMaxHeight: Dp
) {
    LaunchedEffect(
        pdfDocumentItem,
        pageIndex,
        isPdfPage,
        pdfPageIndex,
        currentContainerMaxWidth,
        currentContainerMaxHeight,
        density,
        virtualPage,
        targetPageId,
        isVisible,
        raster.currentRenderedPageId
    ) {
        if (!isVisible && !isVerticalScroll) return@LaunchedEffect
        val baseRenderEffectStartNanos = PdfVerticalPerfLog.nowNanos()
        raster.pageErrorMessage = null

        val viewContainerWidthPx = with(density) { currentContainerMaxWidth.toPx().toInt() }
        val viewContainerHeightPx =
            with(density) { currentContainerMaxHeight.toPx().toInt() }

        if (viewContainerWidthPx <= 0 || viewContainerHeightPx <= 0) {
            if (raster.bitmapState == null) raster.isLoadingPage = true
            return@LaunchedEffect
        }

        if (!isPdfPage) {
            val blankPage = virtualPage as? VirtualPage.BlankPage
            val pageAspect = if (blankPage != null && blankPage.width > 0 && blankPage.height > 0) {
                blankPage.width.toFloat() / blankPage.height.toFloat()
            } else {
                1f / 1.414f
            }

            val (scaledWidth, scaledHeight) = if (isVerticalScroll) {
                viewContainerWidthPx to viewContainerHeightPx
            } else {
                var fittedWidth = viewContainerWidthPx
                var fittedHeight = (fittedWidth / pageAspect).toInt()

                if (fittedHeight > viewContainerHeightPx) {
                    fittedHeight = viewContainerHeightPx
                    fittedWidth = (fittedHeight * pageAspect).toInt()
                }

                fittedWidth to fittedHeight
            }

            if (scaledWidth == raster.actualBitmapWidthPx &&
                scaledHeight == raster.actualBitmapHeightPx &&
                raster.bitmapState != null &&
                raster.currentRenderedPageId == targetPageId
            ) {
                if (isVerticalScroll) {
                    PdfVerticalPerfLog.d(
                        "base-render-skip page=$pageIndex reason=current virtual=true logical=${scaledWidth}x$scaledHeight"
                    )
                }
                raster.isLoadingPage = false
                return@LaunchedEffect
            }

            raster.actualBitmapWidthPx = scaledWidth
            raster.actualBitmapHeightPx = scaledHeight
            raster.currentPageRotation = 0

            val MAX_BASE_DIMEN = 3000

            val baseRenderScale = 1.5f

            var baseW = (scaledWidth * baseRenderScale).toInt()
            var baseH = (scaledHeight * baseRenderScale).toInt()

            if (baseW > MAX_BASE_DIMEN || baseH > MAX_BASE_DIMEN) {
                val downScale = MAX_BASE_DIMEN.toFloat() / maxOf(baseW, baseH)
                baseW = (baseW * downScale).toInt().coerceAtLeast(1)
                baseH = (baseH * downScale).toInt().coerceAtLeast(1)
            }

            val finalBitmap = PdfBitmapPool.get(baseW, baseH)
            finalBitmap.eraseColor(android.graphics.Color.WHITE)

            val old = raster.bitmapState
            if (old != null && old !== finalBitmap) {
                if (old !== PdfThumbnailCache.get(targetPageId)) {
                    safeRecyclePdfBitmap(old)
                }
            }
            raster.bitmapState = finalBitmap
            raster.currentRenderedPageId = targetPageId

            raster.isLoadingPage = false
            if (isVerticalScroll) {
                PdfVerticalPerfLog.d(
                    "base-render-finished page=$pageIndex virtual=true logical=${scaledWidth}x$scaledHeight bitmap=${baseW}x$baseH " +
                        "duration=${PdfVerticalPerfLog.elapsedMs(baseRenderEffectStartNanos)}ms"
                )
            }
            return@LaunchedEffect
        }

        kotlinx.coroutines.coroutineScope {
            var localBitmap: Bitmap? = null
            try {
                val renderResult = withContext(Dispatchers.IO) {
                    PdfiumEngineProvider.awaitBackgroundPdfiumTurn()
                    val rawPageCount = pdfDocumentItem.getPageCount()
                    if (pdfPageIndex >= rawPageCount) {
                        Timber.w(
                            "PdfPageComposable: Index $pdfPageIndex out of bounds (count $rawPageCount). Waiting for layout update."
                        )
                        return@withContext null
                    }
                    val page = pdfDocumentItem.openPage(pdfPageIndex) ?: return@withContext null
                    try {
                        val rotation = page.getPageRotation()
                        val originalWidthPdfUnits = page.getPageWidthPoint()
                        val originalHeightPdfUnits = page.getPageHeightPoint()

                        if (originalWidthPdfUnits <= 0 || originalHeightPdfUnits <= 0) {
                            throw Exception("Invalid page dimensions")
                        }

                        val aspectRatio =
                            originalWidthPdfUnits.toFloat() / originalHeightPdfUnits.toFloat()
                        val (scaledWidth, scaledHeight) = if (isVerticalScroll) {
                            viewContainerWidthPx to viewContainerHeightPx
                        } else {
                            var fittedWidth = viewContainerWidthPx
                            var fittedHeight = (fittedWidth / aspectRatio).toInt()

                            if (fittedHeight > viewContainerHeightPx) {
                                fittedHeight = viewContainerHeightPx
                                fittedWidth = (fittedHeight * aspectRatio).toInt()
                            }

                            fittedWidth to fittedHeight
                        }

                        if (scaledWidth == raster.actualBitmapWidthPx &&
                            scaledHeight == raster.actualBitmapHeightPx &&
                            raster.bitmapState != null &&
                            raster.currentRenderedPageId == targetPageId
                        ) {
                            if (isVerticalScroll) {
                                PdfVerticalPerfLog.d(
                                    "base-render-skip page=$pageIndex pdfPage=$pdfPageIndex reason=current logical=${scaledWidth}x$scaledHeight"
                                )
                            }
                            return@withContext null
                        }

                        val MAX_BASE_DIMEN = 3000

                        val baseRenderScale = 1.5f

                        var baseW = (scaledWidth * baseRenderScale).toInt()
                        var baseH = (scaledHeight * baseRenderScale).toInt()

                        if (baseW > MAX_BASE_DIMEN || baseH > MAX_BASE_DIMEN) {
                            val downScale = MAX_BASE_DIMEN.toFloat() / maxOf(baseW, baseH)
                            baseW = (baseW * downScale).toInt().coerceAtLeast(1)
                            baseH = (baseH * downScale).toInt().coerceAtLeast(1)
                        }

                        Timber.d(
                            "Rendering page $pageIndex at ${baseW}x${baseH} (logical: ${scaledWidth}x${scaledHeight})"
                        )
                        if (isVerticalScroll) {
                            PdfVerticalPerfLog.d(
                                "base-render-start page=$pageIndex pdfPage=$pdfPageIndex logical=${scaledWidth}x$scaledHeight " +
                                    "bitmap=${baseW}x$baseH rotation=$rotation externalScale=${PdfVerticalPerfLog.f(externalScale)}"
                            )
                        }
                        val newBitmap = createBitmap(baseW, baseH)
                        localBitmap = newBitmap
                        val nativeRenderStartNanos = PdfVerticalPerfLog.nowNanos()
                        page.renderPageBitmap(
                            newBitmap,
                            0, 0,
                            baseW, baseH,
                            true
                        )
                        val nativeRenderMs = PdfVerticalPerfLog.elapsedMs(nativeRenderStartNanos)
                        if (isVerticalScroll) {
                            PdfVerticalPerfLog.d(
                                "base-render-native page=$pageIndex pdfPage=$pdfPageIndex duration=${nativeRenderMs}ms bitmap=${baseW}x$baseH"
                            )
                        }

                        Triple(newBitmap, rotation, Pair(scaledWidth, scaledHeight))
                    } finally {
                        page.close()
                    }
                }

                if (renderResult != null) {
                    val (newBitmap, rotation, dims) = renderResult

                    raster.actualBitmapWidthPx = dims.first
                    raster.actualBitmapHeightPx = dims.second
                    raster.currentPageRotation = rotation

                    val old = raster.bitmapState

                    raster.bitmapState = newBitmap
                    localBitmap = null // Handed over successfully
                    raster.currentRenderedPageId = targetPageId

                    withContext(Dispatchers.IO) {
                        if (old != null && old !== newBitmap && !old.isRecycled) {
                            val cached = PdfThumbnailCache.get(targetPageId)
                            if (old !== cached) {
                                safeRecyclePdfBitmap(old)
                            }
                        }

                        val thumbWidth = newBitmap.width / 2
                        val thumbHeight = newBitmap.height / 2
                        if (thumbWidth > 0 && thumbHeight > 0) {
                            PdfThumbnailCache.put(
                                targetPageId, newBitmap.scale(thumbWidth, thumbHeight)
                            )
                        }
                    }
                    if (isVerticalScroll) {
                        PdfVerticalPerfLog.d(
                            "base-render-finished page=$pageIndex pdfPage=$pdfPageIndex logical=${dims.first}x${dims.second} " +
                                "bitmap=${newBitmap.width}x${newBitmap.height} rotation=$rotation duration=${PdfVerticalPerfLog.elapsedMs(baseRenderEffectStartNanos)}ms"
                        )
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (isVerticalScroll) {
                    PdfVerticalPerfLog.w(
                        "base-render-error page=$pageIndex pdfPage=$pdfPageIndex error=${e.readablePdfErrorDetail()}"
                    )
                }
                raster.pageErrorMessage = context.getString(
                    R.string.error_processing_page,
                    e.readablePdfErrorDetail()
                )
            } finally {
                raster.isLoadingPage = false
                safeRecyclePdfBitmap(localBitmap)
            }
        }
    }
}
