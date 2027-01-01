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

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import io.github.fpqc.doxa.shared.pdf.PDF_MAX_ZOOM_SCALE
import io.github.fpqc.doxa.shared.pdf.finitePdfZoomValue
import io.github.fpqc.doxa.shared.pdf.pdfVerticalDoubleTapTargetScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber

internal class PdfVerticalTapZoom(
    private val camera: PdfVerticalCamera,
    private val scope: CoroutineScope,
    distance: State<Float>,
    locked: State<Boolean>,
    changed: State<(Float) -> Unit>,
) {
    private val oneHandZoomDistancePx by distance
    private val isScrollLocked by locked
    private val onZoomChange by changed
    private var oneHandZoomStartZoom by mutableFloatStateOf(camera.fitZoom)
    private var oneHandZoomStartPan by mutableStateOf(Offset.Zero)
    private var oneHandZoomPivotScreen by mutableStateOf(Offset.Zero)
    private var oneHandZoomFinalCamera by mutableStateOf(Triple(camera.fitZoom, 0f, 0f))

    val onDoubleTapToZoom: (Offset) -> Unit = { tapScreenOffset ->
        with(camera) {
            pdfZoomDiagnostic(
                "vertical camera callback tap=$tapScreenOffset locked=$isScrollLocked " +
                    "zoom=${cameraZoom} pan=(${cameraPanX},${cameraPanY}) fit=$fitZoom"
            )
            pdfSplitZoomDiag(
                "vert.doubleTap tap=$tapScreenOffset zoom=${cameraZoom.diagF()} " +
                    "fitZoom=${fitZoom.diagF()} locked=$isScrollLocked"
            )
            val currentZoom = cameraZoom

            val targetZoom = pdfVerticalDoubleTapTargetScale(currentZoom, fitZoom)
            pdfZoomDiagnostic("vertical camera target startZoom=$currentZoom targetZoom=$targetZoom")

            val startPanX = cameraPanX
            val startPanY = cameraPanY

            scope.launch {
                val pendingTakeover = gestureCameraTakeoverJob
                pendingTakeover?.join()
                if (gestureCameraTakeoverJob === pendingTakeover) {
                    gestureCameraTakeoverJob = null
                }
                isZoomAnimating = true
                try {
                    zoomAnimatable.stop()
                    panXAnimatable.stop()
                    panYAnimatable.stop()

                    val pivotContentX = (tapScreenOffset.x - startPanX) / currentZoom
                    val pivotContentY = (tapScreenOffset.y - startPanY) / currentZoom

                    val rawNextPanX = tapScreenOffset.x - (pivotContentX * targetZoom)
                    val rawNextPanY = tapScreenOffset.y - (pivotContentY * targetZoom)

                    val (finalZoom, finalX, finalY) = clampCamera(targetZoom, rawNextPanX, rawNextPanY)
                    pdfZoomDiagnostic(
                        "vertical camera clamped zoom=$finalZoom pan=($finalX,$finalY) " +
                            "rawPan=($rawNextPanX,$rawNextPanY)"
                    )
                    pdfSplitZoomDiag(
                        "vert.doubleTap.animate start=${currentZoom.diagF()} " +
                            "target=${targetZoom.diagF()} final=${finalZoom.diagF()} " +
                            "pan=(${finalX.diagF()},${finalY.diagF()})"
                    )

                    panXAnimatable.updateBounds(
                        lowerBound = minOf(finitePdfZoomValue(panXAnimatable.lowerBound ?: finalX, finalX), finalX, finitePdfZoomValue(startPanX, finalX)),
                        upperBound = maxOf(finitePdfZoomValue(panXAnimatable.upperBound ?: finalX, finalX), finalX, finitePdfZoomValue(startPanX, finalX))
                    )
                    panYAnimatable.updateBounds(
                        lowerBound = minOf(finitePdfZoomValue(panYAnimatable.lowerBound ?: finalY, finalY), finalY, finitePdfZoomValue(startPanY, finalY)),
                        upperBound = maxOf(finitePdfZoomValue(panYAnimatable.upperBound ?: finalY, finalY), finalY, finitePdfZoomValue(startPanY, finalY))
                    )

                    coroutineScope {
                        launch { zoomAnimatable.animateTo(finalZoom, animationSpec = tween(400, easing = FastOutSlowInEasing)) }
                        launch { panXAnimatable.animateTo(finalX, animationSpec = tween(400, easing = FastOutSlowInEasing)) }
                        launch { panYAnimatable.animateTo(finalY, animationSpec = tween(400, easing = FastOutSlowInEasing)) }
                    }

                    onZoomChange(cameraZoom)

                    updatePanBoundsForZoom(finalZoom)
                    pdfZoomDiagnostic(
                        "vertical camera animation complete zoom=${cameraZoom} " +
                            "pan=(${cameraPanX},${cameraPanY})"
                    )
                } finally {
                    isZoomAnimating = false
                    pdfZoomDiagnostic(
                        "vertical camera animation end/cancel zoom=${cameraZoom} " +
                            "pan=(${cameraPanX},${cameraPanY})"
                    )
                }
            }
        }
    }

    val onDoubleTapDragZoomStart: (Offset) -> Unit = {
        with(camera) {
            if (!isScrollLocked) {
                verticalFlingJob?.cancel()
                verticalFlingJob = null
                cameraEpoch = nextPdfVerticalCameraEpoch(cameraEpoch)
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    zoomAnimatable.stop()
                    panXAnimatable.stop()
                    panYAnimatable.stop()
                    panXAnimatable.updateBounds(null, null)
                    panYAnimatable.updateBounds(null, null)
                }
                isVerticalOneHandZooming = true
                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                    "vertical.oneHandStart requestedPivot=$it center=(${(screenWidth / 2f).toInt()},${(screenHeight / 2f).toInt()}) " +
                        "zoom=${cameraZoom} pan=(${cameraPanX},${cameraPanY})"
                )
                oneHandZoomPivotScreen = Offset(screenWidth / 2f, screenHeight / 2f)
                oneHandZoomStartZoom = cameraZoom
                oneHandZoomStartPan = Offset(cameraPanX, cameraPanY)
                oneHandZoomFinalCamera = Triple(
                    oneHandZoomStartZoom,
                    oneHandZoomStartPan.x,
                    oneHandZoomStartPan.y,
                )
                isInteracting = true
                isDragging = true
            }
        }
    }

    val onDoubleTapDragZoom: (Offset, Float) -> Unit = { _, totalDragY ->
        with(camera) {
            if (!isScrollLocked) {
                val screenDragY = totalDragY * oneHandZoomStartZoom
                val targetZoom = pdfOneHandZoomScale(
                    startScale = oneHandZoomStartZoom,
                    totalDragY = screenDragY,
                    dragDistanceForDoublePx = oneHandZoomDistancePx,
                    minScale = fitZoom,
                    maxScale = PDF_MAX_ZOOM_SCALE
                )
                val rawPan = topLeftPdfPanForScaleChange(
                    previousScale = oneHandZoomStartZoom,
                    nextScale = targetZoom,
                    previousPan = oneHandZoomStartPan,
                    pivot = oneHandZoomPivotScreen
                )
                val (finalZoom, finalX, finalY) = clampCamera(targetZoom, rawPan.x, rawPan.y)
                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).v(
                    "vertical.oneHandUpdate dragY=$totalDragY screenDragY=$screenDragY " +
                        "targetZoom=$targetZoom finalZoom=$finalZoom pan=($finalX,$finalY)"
                )
                onZoomChange(finalZoom)
                oneHandZoomFinalCamera = Triple(finalZoom, finalX, finalY)
                commitRenderedCamera(finalZoom, finalX, finalY)
            }
        }
    }

    val onDoubleTapDragZoomEnd: () -> Unit = {
        with(camera) {
            val wasOneHandZooming = isVerticalOneHandZooming
            isVerticalOneHandZooming = false
            if (!isScrollLocked || wasOneHandZooming) {
                cameraEpoch = nextPdfVerticalCameraEpoch(cameraEpoch)
                val finalCamera = oneHandZoomFinalCamera
                scope.launch {
                    zoomAnimatable.snapTo(finalCamera.first)
                    panXAnimatable.snapTo(finalCamera.second)
                    panYAnimatable.snapTo(finalCamera.third)
                    val currentZoom = finalCamera.first
                    if (currentZoom > fitZoom && currentZoom < fitZoom * 1.05f) {
                        pdfSplitZoomDiag(
                            "vert.oneHandSnapToFit zoom=${currentZoom.diagF()} -> ${fitZoom.diagF()} " +
                                "pan=(${cameraPanX.diagF()},${cameraPanY.diagF()})"
                        )
                        val (finalZoom, finalX, finalY) = clampCamera(
                            fitZoom,
                            cameraPanX,
                            cameraPanY
                        )
                        coroutineScope {
                            launch { zoomAnimatable.animateTo(finalZoom, animationSpec = tween(180, easing = FastOutSlowInEasing)) }
                            launch { panXAnimatable.animateTo(finalX, animationSpec = tween(180, easing = FastOutSlowInEasing)) }
                            launch { panYAnimatable.animateTo(finalY, animationSpec = tween(180, easing = FastOutSlowInEasing)) }
                        }
                        onZoomChange(finalZoom)
                        updatePanBoundsForZoom(finalZoom)
                    } else {
                        updatePanBoundsForZoom(currentZoom)
                    }
                    isInteracting = false
                    isDragging = false
                }
                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                    "vertical.oneHandEnd zoom=${finalCamera.first} pan=(${finalCamera.second},${finalCamera.third})"
                )
            }
        }
    }

}
