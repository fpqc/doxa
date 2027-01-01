package io.github.fpqc.doxa.pdf

import androidx.compose.ui.platform.ViewConfiguration
import kotlinx.coroutines.CoroutineScope
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import timber.log.Timber
import kotlin.math.abs

internal enum class PdfPanMode { Pending, Pan, Pinch, Turn, Finished }

internal fun pdfPanMode(
    pointerCount: Int,
    zoomed: Boolean,
    pageTurnEligible: Boolean,
    zoom: Float,
    pan: Offset,
    slop: Float
): PdfPanMode = when {
    pdfPanBecomesPinch(pointerCount, zoom, 0.05f) -> PdfPanMode.Pinch
    pan.getDistance() <= slop -> PdfPanMode.Pending
    zoomed -> PdfPanMode.Pan
    pageTurnEligible && abs(pan.x) > abs(pan.y) * 1.5f -> PdfPanMode.Turn
    else -> PdfPanMode.Pending
}

@Composable
internal fun Modifier.pdfPanInput(
    pageIndex: Int,
    onScaleChanged: (Float) -> Unit,
    isZoomEnabled: Boolean,
    isVerticalScroll: Boolean,
    isEditMode: Boolean,
    isScrollLocked: Boolean,
    viewConfiguration: ViewConfiguration,
    coroutineScope: CoroutineScope,
    motion: PdfPageMotion,
    camera: PdfPageCamera,
    onTwoFingerSwipe: (direction: Int) -> Unit,
    words: PdfPageWordSelection,
    raster: PdfPageRaster
): Modifier {
    val currentOnScaleChanged by rememberUpdatedState(onScaleChanged)
    val currentOnTwoFingerSwipe by rememberUpdatedState(onTwoFingerSwipe)
    // A page replacement invalidates the detector. Renders within that page keep the same owner.
    return this.pointerInput(
        raster,
        raster.actualBitmapWidthPx,
        raster.actualBitmapHeightPx,
        words.activeDraggingHandle,
        isZoomEnabled,
        isVerticalScroll,
        isEditMode,
        isScrollLocked,
        camera.isOneHandZooming
    ) {
        if (!isZoomEnabled || isVerticalScroll || raster.actualBitmapWidthPx == 0 || words.activeDraggingHandle != null || camera.isOneHandZooming) return@pointerInput

        val decay = splineBasedDecay<Float>(this)
        val velocityTracker = VelocityTracker()
        val touchSlop = viewConfiguration.touchSlop

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                "page.panDetector.down page=$pageIndex consumed=${down.isConsumed} " +
                    "scale=${camera.scale} offset=${camera.offset} scrollLocked=$isScrollLocked"
            )
            // Don't mark motion on press alone: a touch/hold without
            // movement must keep sharp tiles (no low-res flash).
            // The flag is set once pan/zoom/swipe actually starts below.
            motion.cancelFling()
            velocityTracker.resetTracking()
            var mode = PdfPanMode.Pending
            var accumulatedZoom = 1f
            var accumulatedPan = Offset.Zero
            var swipeAccumulatorX = 0f
            var velocityAccumulator = Offset.Zero
            // Once a stylus/eraser is part of this gesture it must never
            // become a two-finger page turn, even if the pen is lifted
            // before the gesture ends.
            var gestureHadStylus = down.type == PointerType.Stylus ||
                down.type == PointerType.Eraser

            try {
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                    val count = event.changes.size
                    if (!gestureHadStylus && event.changes.any {
                            it.type == PointerType.Stylus || it.type == PointerType.Eraser
                        }
                    ) gestureHadStylus = true

                    val zoomed = camera.scale > 1f
                    if (!zoomed && count == 1) continue
                    val pan = if (isScrollLocked && count == 1) Offset.Zero else event.calculatePan()
                    val zoom = event.calculateZoom()
                    val pageTurnEligible = !zoomed && sharedPdfPaginationTwoFingerPageTurnEligible(
                        pointerTypes = event.changes.filter { it.pressed }.map { it.type },
                        gestureHadStylus = gestureHadStylus
                    )
                    if (mode == PdfPanMode.Pending) {
                        if (count > 1) accumulatedZoom *= zoom
                        accumulatedPan += pan
                        mode = pdfPanMode(count, zoomed, pageTurnEligible, accumulatedZoom, accumulatedPan, touchSlop)
                        if (mode != PdfPanMode.Pending) motion.isPaginationPageGestureActive = true
                    } else if (mode == PdfPanMode.Pan && count > 1) {
                        accumulatedZoom *= zoom
                        if (pdfPanBecomesPinch(count, accumulatedZoom, 0.05f)) mode = PdfPanMode.Pinch
                    }

                    when (mode) {
                        PdfPanMode.Pan -> {
                            camera.offset = (camera.offset + pan).clampToPage(raster.panBounds(camera.scale, size))
                            if (pan != Offset.Zero) {
                                velocityAccumulator += pan
                                velocityTracker.addPosition(event.changes.first().uptimeMillis, velocityAccumulator)
                            }
                        }
                        PdfPanMode.Pinch -> {
                            if (count < 2) continue
                            val pivot = event.calculateCentroid(useCurrent = false)
                            if (pivot != Offset.Unspecified) {
                                camera.pinch(raster, size, pivot, zoom, pan)
                                currentOnScaleChanged(camera.scale)
                            }
                        }
                        PdfPanMode.Turn -> {
                            if (!pageTurnEligible) {
                                mode = PdfPanMode.Finished
                                continue
                            }
                            swipeAccumulatorX += pan.x
                            if (abs(swipeAccumulatorX) > 70f) {
                                currentOnTwoFingerSwipe(if (swipeAccumulatorX > 0) -1 else 1)
                                mode = PdfPanMode.Finished
                            }
                        }
                        PdfPanMode.Finished, PdfPanMode.Pending -> continue
                    }
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                } while (event.changes.any { it.pressed })

                if (camera.scale > 1f && camera.scale < 1.05f) {
                    motion.snapToBase(coroutineScope, camera, currentOnScaleChanged)
                } else if (mode == PdfPanMode.Pan && camera.scale > 1f) {
                    motion.fling(
                        coroutineScope, camera, raster.panBounds(camera.scale, size),
                        velocityTracker.calculateVelocity(), isScrollLocked, decay
                    )
                }
            } finally {
                motion.isPaginationPageGestureActive = false
            }
        }
    }
}
