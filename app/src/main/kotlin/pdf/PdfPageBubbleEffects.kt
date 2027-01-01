package io.github.fpqc.doxa.pdf

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import io.github.fpqc.doxa.ml.SpeechBubble
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber

@Composable
internal fun PdfPageBubbles.BubbleEffects(
    raster: PdfPageRaster,
    camera: PdfPageCamera,
    pdfDocumentItem: ReaderDocument,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    isBubbleZoomModeActive: Boolean,
    isActivePage: Boolean,
    isVerticalScroll: Boolean,
    isZoomEnabled: Boolean,
    isScrollLocked: Boolean,
    canvasWidthPx: FloatState,
    canvasHeightPx: FloatState,
    coroutineScope: CoroutineScope,
    onScaleChanged: (Float) -> Unit,
    onDetectBubbles: suspend (Int, Bitmap) -> List<SpeechBubble>,
) = with(raster) {
    LaunchedEffect(raster, expandedBubbleIndex) {
        if (expandedBubbleIndex != -1) {
            if (animatingBubbleIndex != -1 && animatingBubbleIndex != expandedBubbleIndex) {
                bubbleExpansionProgress.animateTo(0f, tween(150))
            }
            animatingBubbleIndex = expandedBubbleIndex
            bubbleExpansionProgress.animateTo(1f, tween(250, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        } else {
            bubbleExpansionProgress.animateTo(0f, tween(200, easing = androidx.compose.animation.core.FastOutLinearInEasing))
            animatingBubbleIndex = -1
        }
    }

    LaunchedEffect(
        raster,
        isBubbleZoomModeActive,
        isActivePage,
        isPdfPage,
        pdfPageIndex,
        bitmapState,
        actualBitmapWidthPx,
        actualBitmapHeightPx
    ) {
        Timber.tag("BubbleZoom").d("LaunchedEffect triggered. modeActive=$isBubbleZoomModeActive, activePage=$isActivePage, hasBitmap=${bitmapState != null}, dims=${actualBitmapWidthPx}x${actualBitmapHeightPx}")

        // A bitmap refit restarts this effect without changing the mode.
        val wasBubbleZoomModeActive = previousBubbleMode
        previousBubbleMode = isBubbleZoomModeActive
        val bubbleBitmap = bitmapState
        if (isBubbleZoomModeActive && isActivePage && isPdfPage && bubbleBitmap != null && actualBitmapWidthPx > 0 && actualBitmapHeightPx > 0) {
            Timber.tag("BubbleZoom").d("Conditions met. Starting detection...")
            isDetectingBubbles = true
            try {
                val rawBubbles = onDetectBubbles(pdfPageIndex, bubbleBitmap)
                Timber.tag("BubbleZoom").d("Detection complete. Found ${rawBubbles.size} raw bubbles.")

                // NEW: Scale bubbles down from render bitmap space to logical screen space
                val scaleX = actualBitmapWidthPx.toFloat() / bubbleBitmap.width.toFloat()
                val scaleY = actualBitmapHeightPx.toFloat() / bubbleBitmap.height.toFloat()

                val logicalBubbles = rawBubbles.map { b ->
                    b.copy(bounds = android.graphics.RectF(
                        b.bounds.left * scaleX,
                        b.bounds.top * scaleY,
                        b.bounds.right * scaleX,
                        b.bounds.bottom * scaleY
                    ))
                }

                val rowHeight = actualBitmapHeightPx * 0.1f
                detectedBubbles = logicalBubbles.sortedWith(compareBy<SpeechBubble> { (it.bounds.centerY() / rowHeight).roundToInt() }.thenBy { it.bounds.centerX() })
                expandedBubbleIndex = -1

                Timber.tag("BubbleZoom").d("Sorted logical bubbles count: ${detectedBubbles.size}")
            } catch (e: Exception) {
                Timber.tag("BubbleZoom").e(e, "Bubble detection failed with exception")
            } finally {
                isDetectingBubbles = false
            }
        } else {
            Timber.tag("BubbleZoom").d("Conditions NOT met or mode disabled. Clearing bubbles.")
            detectedBubbles = emptyList()
            expandedBubbleIndex = -1
            safeRecyclePdfBitmap(expandedBubbleRender?.bitmap)
            expandedBubbleRender = null
            if (
                shouldResetPdfZoomAfterBubbleZoomCleanup(
                    wasBubbleZoomModeActive = wasBubbleZoomModeActive,
                    isBubbleZoomModeActive = isBubbleZoomModeActive,
                    scale = camera.scale,
                    isVerticalScroll = isVerticalScroll,
                    isZoomEnabled = isZoomEnabled,
                    isScrollLocked = isScrollLocked
                )
            ) {
                coroutineScope.launch {
                    Animatable(camera.scale).animateTo(1f, tween(300)) {
                        camera.scale = this.value
                        camera.offset = Offset.Zero
                        onScaleChanged(camera.scale)
                    }
                }
            }
        }
    }

    LaunchedEffect(
        raster,
        animatingBubbleIndex,
        detectedBubbles,
        actualBitmapWidthPx,
        actualBitmapHeightPx,
        canvasWidthPx.floatValue,
        canvasHeightPx.floatValue,
        isBubbleZoomModeActive,
        isPdfPage,
        pdfPageIndex
    ) {
        val previousRender = expandedBubbleRender
        expandedBubbleRender = null
        safeRecyclePdfBitmap(previousRender?.bitmap)

        if (!isBubbleZoomModeActive || !isPdfPage || animatingBubbleIndex !in detectedBubbles.indices) {
            return@LaunchedEffect
        }

        val bubble = detectedBubbles[animatingBubbleIndex]
        val zoomFactor = computeDynamicBubbleZoomFactor(
            bubbleBounds = bubble.bounds,
            viewportWidth = canvasWidthPx.floatValue.coerceAtLeast(actualBitmapWidthPx.toFloat()),
            viewportHeight = canvasHeightPx.floatValue.coerceAtLeast(actualBitmapHeightPx.toFloat())
        )
        val renderScale = (zoomFactor * 1.2f).coerceAtLeast(1.6f)
        val renderedBubble = renderExpandedBubbleBitmap(
            document = pdfDocumentItem,
            pageIndex = pdfPageIndex,
            bubbleBounds = bubble.bounds,
            pageWidth = actualBitmapWidthPx,
            pageHeight = actualBitmapHeightPx,
            renderScale = renderScale
        )

        if (renderedBubble != null) {
            expandedBubbleRender = ExpandedBubbleRender(
                bitmap = renderedBubble,
                zoomFactor = zoomFactor
            )
        }
    }
}
