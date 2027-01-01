package io.github.fpqc.doxa.pdf

import androidx.compose.ui.platform.ViewConfiguration
import kotlinx.coroutines.CoroutineScope
import io.github.fpqc.doxa.shared.pdf.PDF_MAX_ZOOM_SCALE
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.util.lerp
import io.github.fpqc.doxa.shared.ui.launchScrollPhysics
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.abs

private const val PDF_PAGINATION_PAN_FLING_MIN_VELOCITY = 600f
private const val PDF_PAGINATION_PAN_FLING_MULTIPLIER = 0.72f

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
            @Suppress("UnusedVariable", "Unused") val down =
                awaitFirstDown(requireUnconsumed = false)
            Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                "page.panDetector.down page=$pageIndex consumed=${down.isConsumed} " +
                    "scale=${camera.scale} offset=${camera.offset} scrollLocked=$isScrollLocked"
            )
            // Don't mark motion on press alone: a touch/hold without
            // movement must keep sharp tiles (no low-res flash).
            // The flag is set once pan/zoom/swipe actually starts below.
            try {
            motion.paginationPanFlingJob?.cancel()
            motion.paginationPanFlingJob = null
            velocityTracker.resetTracking()

            var mode = 0
            var accumulatedZoom = 1f
            var accumulatedPan = Offset.Zero
            var swipeAccumulatorX = 0f
            var velocityAccumulator = Offset.Zero
            // Once a stylus/eraser is part of this gesture it must never
            // become a two-finger page turn, even if the pen is lifted
            // before the gesture ends.
            var gestureHadStylus = down.type == PointerType.Stylus ||
                down.type == PointerType.Eraser

            do {
                val event = awaitPointerEvent()
                val canceled = event.changes.any { it.isConsumed }
                val pointerCount = event.changes.size
                val pressedPointers = event.changes.filter { it.pressed }
                if (pressedPointers.any {
                        it.type == PointerType.Stylus || it.type == PointerType.Eraser
                    }
                ) {
                    gestureHadStylus = true
                }

                if (canceled) {
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                        "page.panDetector.canceledByConsumed page=$pageIndex mode=$mode scale=${camera.scale} " +
                            "pointerCount=$pointerCount changes=${event.changes.joinToString { change ->
                                "pressed=${change.pressed},consumed=${change.isConsumed},moved=${change.positionChanged()}"
                            }}"
                    )
                }

                if (!canceled) {
                    val rawPanChange = event.calculatePan()
                    val panChange = if (isScrollLocked && pointerCount == 1) {
                        if (isVerticalScroll) Offset(0f, rawPanChange.y) else Offset.Zero
                    } else {
                        rawPanChange
                    }
                    val zoomChange = event.calculateZoom()

                    // A finger may have already crossed pan slop when
                    // the second finger lands. Let the pinch take over.
                    if (mode == 1 && pointerCount > 1) {
                        accumulatedZoom *= zoomChange
                        if (pdfPanBecomesPinch(pointerCount, accumulatedZoom, 0.05f)) mode = 2
                    }
                    if (camera.scale > 1f) {
                        if (mode == 0) {
                            if (pointerCount == 1) {
                                accumulatedPan += panChange
                                if (accumulatedPan.getDistance() > touchSlop) {
                                    mode = 1
                                    motion.isPaginationPageGestureActive = true
                                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                                        "page.panDetector.modePanSingle page=$pageIndex accumulatedPan=$accumulatedPan scale=${camera.scale}"
                                    )
                                    Timber.tag("PdfZoomDebug").d("Mode Change: PAN (Single Pointer)")
                                }
                            } else if (pointerCount > 1) {
                                accumulatedZoom *= zoomChange
                                accumulatedPan += panChange

                                val zoomDiff = abs(accumulatedZoom - 1f)
                                val panDist = accumulatedPan.getDistance()

                                if (zoomDiff > 0.05f) {
                                    mode = 2
                                    motion.isPaginationPageGestureActive = true
                                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                                        "page.panDetector.modeZoomMulti page=$pageIndex zoomDiff=$zoomDiff panDist=$panDist scale=${camera.scale}"
                                    )
                                    Timber.tag("PdfZoomDebug").d("Mode Change: ZOOM (Multi Pointer)")
                                } else if (panDist > touchSlop) {
                                    mode = 1
                                    motion.isPaginationPageGestureActive = true
                                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                                        "page.panDetector.modePanMulti page=$pageIndex zoomDiff=$zoomDiff panDist=$panDist scale=${camera.scale}"
                                    )
                                    Timber.tag("PdfZoomDebug").d("Mode Change: PAN (Multi Pointer)")
                                }
                            }
                        }

                        if (mode == 1) {
                            val contentWidth = raster.actualBitmapWidthPx * camera.scale
                            val contentHeight = raster.actualBitmapHeightPx * camera.scale
                            val maxOffsetX =
                                (contentWidth - size.width).coerceAtLeast(0f) / 2f
                            val maxOffsetY =
                                (contentHeight - size.height).coerceAtLeast(0f) / 2f

                            val newX = (camera.offset.x + panChange.x).coerceIn(
                                -maxOffsetX, maxOffsetX
                            )
                            val newY = (camera.offset.y + panChange.y).coerceIn(
                                -maxOffsetY, maxOffsetY
                            )
                            Timber.tag("PdfZoomDebug").v("Panning: Offset ${camera.offset} -> $newX, $newY (Max: $maxOffsetX, $maxOffsetY)")
                            camera.offset = Offset(newX, newY)

                            if (event.changes.isNotEmpty() && panChange != Offset.Zero) {
                                velocityAccumulator += panChange
                                velocityTracker.addPosition(
                                    event.changes[0].uptimeMillis,
                                    velocityAccumulator
                                )
                            }

                            event.changes.forEach {
                                if (it.positionChanged()) it.consume()
                            }
                        } else if (mode == 2 && pointerCount > 1) {
                            val oldScale = camera.scale
                            val newScale = (camera.scale * zoomChange).coerceIn(1f, PDF_MAX_ZOOM_SCALE)
                            Timber.tag("PdfZoomIssue").v("Gesture Scaling: old=$oldScale, new=$newScale, zoomChange=$zoomChange")

                            val previousCentroid = event.calculateCentroid(useCurrent = false)
                            if (previousCentroid != Offset.Unspecified) {
                                val ratio = newScale / oldScale
                                val screenCenter = Offset(size.width / 2f, size.height / 2f)
                                val newOffset = camera.offset * ratio + (previousCentroid - screenCenter) * (1 - ratio) + panChange

                                val contentWidth = raster.actualBitmapWidthPx * newScale
                                val contentHeight = raster.actualBitmapHeightPx * newScale
                                val maxOffsetX = (contentWidth - size.width).coerceAtLeast(0f) / 2f
                                val maxOffsetY = (contentHeight - size.height).coerceAtLeast(0f) / 2f

                                Timber.tag("PdfZoomDebug").v("Scaling: RawZoom=$zoomChange, Scale=$oldScale->$newScale, Offset=${camera.offset}->$newOffset (Clamped Max: $maxOffsetX, $maxOffsetY)")

                                camera.offset = Offset(
                                    x = newOffset.x.coerceIn(-maxOffsetX, maxOffsetX),
                                    y = newOffset.y.coerceIn(-maxOffsetY, maxOffsetY)
                                )
                                camera.scale = newScale
                                onScaleChanged(camera.scale)
                            }
                            event.changes.forEach {
                                if (it.positionChanged()) it.consume()
                            }
                        }
                    } else {
                        // Two-finger page turns are intentional, but only
                        // for two actual touch contacts. An extra
                        // stylus/palm pointer used to qualify too, and a
                        // horizontal pen stroke then turned the page
                        // under the user's pen.
                        val pageTurnEligible =
                            sharedPdfPaginationTwoFingerPageTurnEligible(
                                pointerTypes = pressedPointers.map { it.type },
                                gestureHadStylus = gestureHadStylus,
                            )
                        if (pointerCount > 1) {
                            if (mode == 0) {
                                accumulatedZoom *= zoomChange
                                accumulatedPan += panChange

                                if (abs(accumulatedZoom - 1f) > 0.05f) {
                                    mode = 2
                                    motion.isPaginationPageGestureActive = true
                                } else if (
                                    pageTurnEligible &&
                                    accumulatedPan.getDistance() > touchSlop
                                ) {
                                    if (abs(accumulatedPan.x) > abs(accumulatedPan.y) * 1.5f) {
                                        mode = 3
                                        motion.isPaginationPageGestureActive = true
                                    }
                                }
                            }

                            if (mode == 2) {
                                val oldScale = camera.scale
                                val newScale = (camera.scale * zoomChange).coerceIn(
                                    1f, PDF_MAX_ZOOM_SCALE
                                )
                                val previousCentroid = event.calculateCentroid(
                                    useCurrent = false
                                )

                                if (previousCentroid != Offset.Unspecified) {
                                    val ratio = newScale / oldScale
                                    val screenCenter = Offset(
                                        size.width / 2f, size.height / 2f
                                    )
                                    val newOffset =
                                        camera.offset * ratio + (previousCentroid - screenCenter) * (1 - ratio) + panChange

                                    val contentWidth = raster.actualBitmapWidthPx * newScale
                                    val contentHeight = raster.actualBitmapHeightPx * newScale
                                    val maxOffsetX =
                                        (contentWidth - size.width).coerceAtLeast(0f) / 2f
                                    val maxOffsetY =
                                        (contentHeight - size.height).coerceAtLeast(0f) / 2f

                                    camera.offset = Offset(
                                        x = newOffset.x.coerceIn(
                                            -maxOffsetX, maxOffsetX
                                        ), y = newOffset.y.coerceIn(
                                            -maxOffsetY, maxOffsetY
                                        )
                                    )
                                    camera.scale = newScale
                                    onScaleChanged(camera.scale)
                                }
                                event.changes.forEach {
                                    if (it.positionChanged()) it.consume()
                                }
                            } else if (mode == 3) {
                                if (!pageTurnEligible) {
                                    // A stylus arrived mid-gesture, or a
                                    // pointer lifted/extra one touched:
                                    // no page turn for this gesture.
                                    mode = 4
                                } else {
                                    swipeAccumulatorX += panChange.x
                                    if (abs(swipeAccumulatorX) > 70f) {
                                        val direction = if (swipeAccumulatorX > 0) -1
                                        else 1
                                        currentOnTwoFingerSwipe(direction)
                                        mode = 4
                                    }
                                    event.changes.forEach {
                                        if (it.positionChanged()) it.consume()
                                    }
                                }
                            }
                        }
                    }
                }
            } while (!canceled && event.changes.any { it.pressed })

            if (camera.scale > 1f && camera.scale < 1.05f) {
                coroutineScope.launch {
                    try {
                        motion.isTransforming = true
                        val startScale = camera.scale
                        val startOffset = camera.offset
                        Animatable(0f).animateTo(1f) {
                            camera.scale = lerp(startScale, 1f, value)
                            camera.offset = lerp(startOffset, Offset.Zero, value)
                            onScaleChanged(camera.scale)
                        }
                    } finally {
                        motion.isTransforming = false
                    }
                }
            } else if (mode == 1 && camera.scale > 1f) {
                val contentWidth = raster.actualBitmapWidthPx * camera.scale
                val contentHeight = raster.actualBitmapHeightPx * camera.scale
                val maxOffsetX = (contentWidth - size.width).coerceAtLeast(0f) / 2f
                val maxOffsetY = (contentHeight - size.height).coerceAtLeast(0f) / 2f

                val velocity = velocityTracker.calculateVelocity()
                val flingX = if (!isScrollLocked && abs(velocity.x) > PDF_PAGINATION_PAN_FLING_MIN_VELOCITY) {
                    velocity.x * PDF_PAGINATION_PAN_FLING_MULTIPLIER
                } else {
                    0f
                }
                val flingY = if (abs(velocity.y) > PDF_PAGINATION_PAN_FLING_MIN_VELOCITY) {
                    velocity.y * PDF_PAGINATION_PAN_FLING_MULTIPLIER
                } else {
                    0f
                }

                if (flingX == 0f && flingY == 0f) {
                    camera.offset = Offset(
                        x = camera.offset.x.coerceIn(-maxOffsetX, maxOffsetX),
                        y = camera.offset.y.coerceIn(-maxOffsetY, maxOffsetY)
                    )
                } else {
                    val startOffset = camera.offset
                    // Scroll physics outlives "Remove animations"; see
                    // ScrollPhysicsMotionDurationScale.
                    motion.paginationPanFlingJob = coroutineScope.launchScrollPhysics {
                        try {
                            kotlinx.coroutines.coroutineScope {
                                launch {
                                    if (flingX != 0f) {
                                        Animatable(startOffset.x).animateDecay(flingX, decay) {
                                            camera.offset = camera.offset.copy(
                                                x = value.coerceIn(-maxOffsetX, maxOffsetX)
                                            )
                                        }
                                    }
                                }
                                launch {
                                    if (flingY != 0f) {
                                        Animatable(startOffset.y).animateDecay(flingY, decay) {
                                            camera.offset = camera.offset.copy(
                                                y = value.coerceIn(-maxOffsetY, maxOffsetY)
                                            )
                                        }
                                    }
                                }
                            }
                        } finally {
                            motion.paginationPanFlingJob = null
                        }
                    }
                }
            }
            } finally {
                motion.isPaginationPageGestureActive = false
            }
        }
    }
}
