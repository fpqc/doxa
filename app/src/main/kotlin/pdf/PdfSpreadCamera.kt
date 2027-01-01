/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */

package io.github.fpqc.doxa.pdf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.fpqc.doxa.shared.pdf.PDF_MAX_ZOOM_SCALE
import io.github.fpqc.doxa.shared.pdf.pdfDoubleTapTargetScale
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val PDF_SPREAD_PAN_FLING_MIN_VELOCITY = 600f
private const val PDF_SPREAD_PAN_FLING_MULTIPLIER = 0.72f

/** Both sheets share a camera. A gesture or a new spread retires any previous camera movement. */
@Composable
internal fun pdfSpreadCamera(
    surfaceState: PdfViewerSurfaceState,
    pages: List<Int>,
    active: Boolean,
    diagPaneContext: String,
): Modifier {
    val locked by surfaceState.isScrollLocked
    val drawing = surfaceState.isDrawingActive
    val camera = key(
        surfaceState, surfaceState.bookId, surfaceState.paneSessionId,
        pages, active, drawing, locked, surfaceState.totalDisplayPages,
    ) {
        val scope = rememberCoroutineScope()
        remember { PdfSpreadCamera(surfaceState, PdfSpreadMotion(scope)) }
    }
    // Ink owns the entire stroke. An adjacent sheet must not start motion during a page turn.
    var input: Modifier = Modifier
    if (active && !drawing) {
        if (!locked) input = input.pointerInput(camera) { camera.detectTaps(this, diagPaneContext) }
        input = input.pointerInput(camera) { camera.detectTransforms(this, locked) }
    }
    return input.graphicsLayer {
        scaleX = camera.scale
        scaleY = camera.scale
        translationX = camera.offset.x
        translationY = camera.offset.y
    }
}

private class PdfSpreadCamera(surface: PdfViewerSurfaceState, private val motion: PdfSpreadMotion) {
    var scale by surface.currentActiveScale
        private set
    var offset by surface.currentActiveOffset
        private set
    private var pageScale by surface.currentPageScale

    private fun move(nextScale: Float, nextOffset: Offset) {
        scale = nextScale
        offset = nextOffset
        pageScale = nextScale
    }

    private fun zoom(targetScale: Float, targetOffset: Offset, durationMillis: Int) {
        val startScale = scale
        val startOffset = offset
        motion.zoom {
            Animatable(0f).animateTo(1f, animationSpec = tween(durationMillis)) {
                move(
                    androidx.compose.ui.util.lerp(startScale, targetScale, value),
                    lerp(startOffset, targetOffset, value),
                )
            }
            if (scale <= 1.05f) move(1f, Offset.Zero)
        }
    }

    suspend fun detectTaps(input: PointerInputScope, pane: String) = with(input) {
        val distance = PDF_ONE_HAND_ZOOM_DRAG_DISTANCE_FOR_DOUBLE_DP.dp.toPx()
        var startScale = 1f
        var startOffset = Offset.Zero
        detectPdfTapAndOneHandZoomGestures(
            viewConfiguration = viewConfiguration,
            canStartOneHandZoom = { true },
            consumeSingleTap = false,
            onTap = {},
            onQuickDoubleTap = { tap ->
                val target = pdfDoubleTapTargetScale(scale)
                pdfSplitZoomDiag("spread.quickDoubleTap $pane tap=$tap startScale=$scale targetScale=$target")
                zoom(target, size.zoomOffset(scale, target, offset, tap), 300)
            },
            onOneHandZoomHoldStart = {
                motion.stop()
                startScale = scale
                startOffset = offset
            },
            onOneHandZoom = { _, dragY ->
                val target = pdfOneHandZoomScale(startScale, dragY, distance, 1f, PDF_MAX_ZOOM_SCALE)
                val center = Offset(size.width / 2f, size.height / 2f)
                move(target, size.zoomOffset(startScale, target, startOffset, center))
            },
            onOneHandZoomEnd = {
                if (scale > 1f && scale < 1.05f) move(1f, Offset.Zero)
            },
        )
    }

    suspend fun detectTransforms(input: PointerInputScope, locked: Boolean) = with(input) {
        val decay = splineBasedDecay<Float>(this)
        val velocity = VelocityTracker()
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            motion.stop()
            velocity.resetTracking()
            val gesture = PdfSpreadGesture(scale, offset, locked, viewConfiguration.touchSlop)
            var distance = Offset.Zero
            while (true) {
                val event = awaitPointerEvent()
                // Another detector took ownership. Neither fling nor snap back over its work.
                if (event.changes.any { it.isConsumed }) return@awaitEachGesture
                val count = event.changes.count { it.pressed }
                if (count == 0) break
                val pan = event.calculatePan()
                val centroid = if (count > 1) event.calculateCentroid(useCurrent = false) else Offset.Unspecified
                if (gesture.update(count, event.calculateZoom(), pan, centroid, size)) {
                    move(gesture.scale, gesture.offset)
                    if (gesture.panning && pan != Offset.Zero) {
                        distance += pan
                        velocity.addPosition(event.changes.first().uptimeMillis, distance)
                    }
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            }
            if (!gesture.started || scale <= 1f) return@awaitEachGesture
            if (scale < 1.05f) {
                zoom(1f, Offset.Zero, 180)
            } else if (gesture.panning) {
                val speed = velocity.calculateVelocity()
                val x = if (locked) 0f else flingVelocity(speed.x)
                val y = flingVelocity(speed.y)
                if (x != 0f || y != 0f) fling(x, y, decay, input)
            }
        }
    }

    private fun fling(x: Float, y: Float, decay: DecayAnimationSpec<Float>, input: PointerInputScope) {
        // Both axes belong to the same cancellable physics job.
        motion.fling {
            if (x != 0f) launch {
                Animatable(offset.x).animateDecay(x, decay) {
                    offset = input.size.clamp(scale, Offset(value, offset.y))
                }
            }
            if (y != 0f) launch {
                Animatable(offset.y).animateDecay(y, decay) {
                    offset = input.size.clamp(scale, Offset(offset.x, value))
                }
            }
        }
    }
}

private fun flingVelocity(value: Float): Float =
    if (abs(value) > PDF_SPREAD_PAN_FLING_MIN_VELOCITY) value * PDF_SPREAD_PAN_FLING_MULTIPLIER else 0f

private fun IntSize.zoomOffset(start: Float, target: Float, offset: Offset, pivot: Offset): Offset {
    if (target <= 1.1f) return Offset.Zero
    val viewport = toSize()
    return centeredPdfCameraOffsetForScaleChange(start, target, offset, pivot, viewport, viewport)
}

private fun IntSize.clamp(scale: Float, offset: Offset) =
    clampPdfSpreadCameraOffset(scale, offset, width.toFloat(), height.toFloat())

/** One pointer stream. A second finger can promote a pan to a pinch, never the reverse. */
internal class PdfSpreadGesture(
    initialScale: Float,
    initialOffset: Offset,
    private val locked: Boolean,
    private val touchSlop: Float,
) {
    private enum class Mode { Pending, Pan, Pinch }

    private var mode = Mode.Pending
    private var accumulatedZoom = 1f
    private var accumulatedPan = Offset.Zero
    var scale = initialScale
        private set
    var offset = initialOffset
        private set
    val started get() = mode != Mode.Pending
    val panning get() = mode == Mode.Pan

    fun update(count: Int, zoom: Float, pan: Offset, centroid: Offset, size: IntSize): Boolean {
        if (count < 1 || count == 1 && (locked || scale <= 1f)) return false
        accumulatedZoom *= zoom
        accumulatedPan += pan
        if (pdfPanBecomesPinch(count, accumulatedZoom, .025f)) {
            mode = Mode.Pinch
        } else if (!started && scale > 1f && accumulatedPan.getDistance() > touchSlop) {
            mode = Mode.Pan
        }
        if (!started) return false

        if (mode == Mode.Pinch && count > 1) {
            val next = (scale * zoom).coerceIn(1f, PDF_MAX_ZOOM_SCALE)
            if (centroid != Offset.Unspecified) {
                val ratio = next / scale
                val center = Offset(size.width / 2f, size.height / 2f)
                offset = offset * ratio + (centroid - center) * (1f - ratio)
            }
            scale = next
        }
        offset = size.clamp(scale, offset + pan)
        return true
    }
}
