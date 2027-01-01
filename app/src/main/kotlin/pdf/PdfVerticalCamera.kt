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
// PdfVerticalReader.kt
@file:Suppress("COMPOSE_APPLIER_CALL_MISMATCH", "VariableNeverRead")

package io.github.fpqc.doxa.pdf

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.shared.pdf.PDF_MAX_ZOOM_SCALE
import io.github.fpqc.doxa.shared.pdf.finitePdfZoomValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One pane owns the rendered pose and all motion targeting it. Viewport-only
 * changes update geometry without invalidating a running gesture or animation. */
internal class PdfVerticalCamera(
    screenWidth: State<Float>,
    screenHeight: State<Float>,
    headerHeightPx: State<Float>,
    footerHeightPx: State<Float>,
    totalDocHeight: State<Float>,
    fitZoom: State<Float>,
) {
    val screenWidth by screenWidth
    val screenHeight by screenHeight
    val headerHeightPx by headerHeightPx
    val footerHeightPx by footerHeightPx
    val totalDocHeight by totalDocHeight
    val fitZoom by fitZoom

    var isFlinging by mutableStateOf(false)
    var verticalFlingJob by mutableStateOf<Job?>(null)
    var gestureCameraTakeoverJob by mutableStateOf<Job?>(null)
    var isFastFlinging by mutableStateOf(false)
    var isInteracting by mutableStateOf(false)
    var isZoomAnimating by mutableStateOf(false)
    var isDragging by mutableStateOf(false)
    var isScrollPreparing by mutableStateOf(false)
    var scrollTraceGestureId by mutableLongStateOf(0L)

    // Live fling velocity, in screen px/s, kept out of Compose state because it is written on
    // every fling frame and only read by the prefetch window. The previous code polled
    // panX/panYAnimatable.velocity, but the decay runs on throwaway Animatable instances, so
    // those readings were always zero and isFastFlinging could never become true.
    val flingVelocity = PdfVerticalFlingVelocity()
    val frameStats = PdfScrollFrameStats()

    var isTileRenderIdleCooldownActive by mutableStateOf(false)
    val zoomAnimatable = Animatable(this.fitZoom)
    val panXAnimatable = Animatable(
        if (this.screenWidth * this.fitZoom < this.screenWidth) {
            (this.screenWidth - this.screenWidth * this.fitZoom) / 2f
        } else 0f
    )
    val panYAnimatable = Animatable(0f)
    var cameraZoom by mutableFloatStateOf(this.fitZoom)
        private set
    var cameraPanX by mutableFloatStateOf(panXAnimatable.value)
        private set
    var cameraPanY by mutableFloatStateOf(0f)
        private set
    var cameraEpoch by mutableLongStateOf(0L)
    var isVerticalOneHandZooming by mutableStateOf(false)
    var isResizing by mutableStateOf(false)
    var highResScale by mutableFloatStateOf(1f)
    val currentScaleProvider = { cameraZoom }

    /** Invalidate the outgoing decay before cancellation can run its finally block.
     * The new input may never fling, so it must clear busy state immediately. */
    fun takeOverFling(): Long {
        cameraEpoch = nextPdfVerticalCameraEpoch(cameraEpoch)
        verticalFlingJob?.cancel()
        verticalFlingJob = null
        clearFlingMotion()
        return cameraEpoch
    }

    fun finishFling(epoch: Long) {
        if (epoch == cameraEpoch) clearFlingMotion()
    }

    private fun clearFlingMotion() {
        flingVelocity.clear()
        isFlinging = false
        isFastFlinging = false
    }

    fun scrollWheel(scope: CoroutineScope, scrollDeltaY: Float, scrollStepPx: Float) {
        val minPanY = (screenHeight - footerHeightPx - totalDocHeight * cameraZoom)
            .coerceAtMost(headerHeightPx)
        val targetPanY = pdfTouchpadScrollTargetPanY(
            currentPanY = cameraPanY,
            scrollDeltaY = scrollDeltaY,
            scrollStepPx = scrollStepPx,
            minPanY = minPanY,
            maxPanY = headerHeightPx,
        )
        if (targetPanY == cameraPanY) return

        val epoch = takeOverFling()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            panYAnimatable.stop()
            if (cameraEpoch == epoch) panYAnimatable.snapTo(targetPanY)
        }
        commitRenderedCamera(cameraZoom, cameraPanX, targetPanY)
    }

    /**
     * Publishes the camera for this frame.
     *
     * The authoritative-page lookup used to run here, on every drag frame and every fling
     * frame, walking the whole page list. It also ran a second time from the
     * `visiblePages` collector. It is now driven once per settled camera by a single
     * throttled flow, so a fling frame does no page-list work at all.
     */
    fun commitRenderedCamera(zoom: Float, panX: Float, panY: Float) {
        cameraZoom = zoom
        cameraPanX = panX
        cameraPanY = panY
    }

    fun clampCamera(
        targetZoom: Float, targetPanX: Float, targetPanY: Float
    ): Triple<Float, Float, Float> {
        val safeFitZoom = finitePdfZoomValue(fitZoom, 1f).coerceIn(0.1f, PDF_MAX_ZOOM_SCALE)
        val constrainedZoom = finitePdfZoomValue(targetZoom, safeFitZoom)
            .coerceIn(safeFitZoom, PDF_MAX_ZOOM_SCALE)
        val safeScreenWidth = finitePdfZoomValue(screenWidth).coerceAtLeast(0f)
        val safeScreenHeight = finitePdfZoomValue(screenHeight).coerceAtLeast(0f)
        val safeDocumentHeight = finitePdfZoomValue(totalDocHeight).coerceAtLeast(0f)
        val safeHeaderHeight = finitePdfZoomValue(headerHeightPx).coerceAtLeast(0f)
        val safeFooterHeight = finitePdfZoomValue(footerHeightPx).coerceAtLeast(0f)
        val zoomedDocWidth = safeScreenWidth * constrainedZoom
        val zoomedDocHeight = safeDocumentHeight * constrainedZoom

        val constrainedX = if (zoomedDocWidth < safeScreenWidth) {
            (safeScreenWidth - zoomedDocWidth) / 2f
        } else {
            val maxPanX = 0f
            val minPanX = -(zoomedDocWidth - safeScreenWidth)
            finitePdfZoomValue(targetPanX).coerceIn(minPanX, maxPanX)
        }

        // Hard limit is the document edge; the overscroll limit is where the stretch runs out.
        // Clamping only to the hard limit is what made the ends of a document a dead wall.
        val hardMinPanY = if (zoomedDocHeight < (safeScreenHeight - safeHeaderHeight - safeFooterHeight)) {
            safeHeaderHeight
        } else {
            (safeScreenHeight - safeFooterHeight - zoomedDocHeight).coerceAtMost(safeHeaderHeight)
        }

        val constrainedY = resolveVerticalPanYWithOverscroll(
            requestedPanY = finitePdfZoomValue(targetPanY, safeHeaderHeight),
            hardMinPanY = hardMinPanY,
            hardMaxPanY = safeHeaderHeight,
            viewportHeightPx = safeScreenHeight,
        )

        // X has no overscroll: horizontal room is bounded by zoom, and the centred case
        // (zoomedDocWidth < screenWidth) must stay pinned.

        return Triple(constrainedZoom, constrainedX, constrainedY)
    }

    fun updatePanBoundsForZoom(finalZoom: Float) {
        val safeScreenWidth = finitePdfZoomValue(screenWidth).coerceAtLeast(0f)
        val safeScreenHeight = finitePdfZoomValue(screenHeight).coerceAtLeast(0f)
        val safeDocumentHeight = finitePdfZoomValue(totalDocHeight).coerceAtLeast(0f)
        val safeHeaderHeight = finitePdfZoomValue(headerHeightPx).coerceAtLeast(0f)
        val safeFooterHeight = finitePdfZoomValue(footerHeightPx).coerceAtLeast(0f)
        val safeZoom = finitePdfZoomValue(finalZoom, 1f).coerceAtLeast(0.1f)
        val zoomedDocWidth = safeScreenWidth * safeZoom
        val (finalMinX, finalMaxX) = if (zoomedDocWidth < safeScreenWidth) {
            val centeredX = (safeScreenWidth - zoomedDocWidth) / 2f
            centeredX to centeredX
        } else {
            -(zoomedDocWidth - safeScreenWidth) to 0f
        }
        panXAnimatable.updateBounds(lowerBound = finalMinX, upperBound = finalMaxX)

        val zoomedDocHeight = safeDocumentHeight * safeZoom
        val minPanY = (safeScreenHeight - safeFooterHeight - zoomedDocHeight).coerceAtMost(safeHeaderHeight)
        panYAnimatable.updateBounds(lowerBound = minPanY, upperBound = safeHeaderHeight)
    }
}

@Composable
internal fun rememberPdfVerticalCamera(
    screenWidth: Float,
    screenHeight: Float,
    headerHeightPx: Float,
    footerHeightPx: Float,
    totalDocHeight: Float,
    fitZoom: Float,
): PdfVerticalCamera {
    val screenWidthState = rememberUpdatedState(screenWidth)
    val screenHeightState = rememberUpdatedState(screenHeight)
    val headerHeightPxState = rememberUpdatedState(headerHeightPx)
    val footerHeightPxState = rememberUpdatedState(footerHeightPx)
    val totalDocHeightState = rememberUpdatedState(totalDocHeight)
    val fitZoomState = rememberUpdatedState(fitZoom)
    return remember {
        PdfVerticalCamera(
            screenWidthState,
            screenHeightState,
            headerHeightPxState,
            footerHeightPxState,
            totalDocHeightState,
            fitZoomState,
        )
    }
}
