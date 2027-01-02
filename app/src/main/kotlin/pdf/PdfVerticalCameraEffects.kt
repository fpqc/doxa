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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.pdf.PDF_MAX_ZOOM_SCALE
import io.github.fpqc.doxa.shared.pdf.finitePdfZoomValue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

private const val VERTICAL_TILE_RENDER_IDLE_COOLDOWN_MS = 220L

/** Speed above which a fling is considered "fast", in screen px/s. Drives the prefetch window. */
private const val PDF_FAST_FLING_VELOCITY = 500f

private data class PdfCameraAnchorSignature(
    val widthPx: Float,
    val heightPx: Float,
    val pageCount: Int,
    val totalHeightPx: Float,
)

@OptIn(FlowPreview::class)
@Composable
internal fun PdfVerticalCamera.ObserveCamera(
    state: VerticalPdfReaderState,
    documentKey: String,
    reportsCameraToHost: Boolean,
    onZoomAndPanChanged: ((Float, Offset) -> Unit)?,
    layoutInfo: List<PdfPageLayout>,
    fullPagePositions: List<PdfVerticalPagePosition>,
) {
    LaunchedEffect(isDragging, isFlinging) {
        if (isDragging || isFlinging) {
            if (!isTileRenderIdleCooldownActive) {
                PdfVerticalPerfLog.d("tile-render-cooldown active=true reason=busy")
            }
            isTileRenderIdleCooldownActive = true
        } else if (isTileRenderIdleCooldownActive) {
            delay(VERTICAL_TILE_RENDER_IDLE_COOLDOWN_MS)
            PdfVerticalPerfLog.d(
                "tile-render-cooldown active=false idleFor=${VERTICAL_TILE_RENDER_IDLE_COOLDOWN_MS}ms"
            )
            isTileRenderIdleCooldownActive = false
        }
    }

    LaunchedEffect(
        layoutInfo, totalDocHeight, screenWidth, screenHeight, fitZoom, headerHeightPx,
        footerHeightPx,
    ) {
        PdfVerticalPerfLog.i(
            "layout-ready pages=${layoutInfo.size} totalH=${PdfVerticalPerfLog.f(totalDocHeight)} " +
                "screen=${PdfVerticalPerfLog.xy(screenWidth, screenHeight)} chrome=${PdfVerticalPerfLog.xy(headerHeightPx, footerHeightPx)} " +
                "fitZoom=${PdfVerticalPerfLog.f(fitZoom)} firstPageH=${PdfVerticalPerfLog.f(layoutInfo.firstOrNull()?.height ?: 0f)}"
        )
    }

    LaunchedEffect(fitZoom, screenWidth, screenHeight, layoutInfo) {
        pdfSplitZoomDiag(
            "vert.fitZoom viewport=(${screenWidth.diagF()}x${screenHeight.diagF()}) " +
                "fitZoom=${fitZoom.diagF()} cameraZoom=${cameraZoom.diagF()} " +
                "pan=(${cameraPanX.diagF()},${cameraPanY.diagF()}) pages=${layoutInfo.size} " +
                "docKey=$documentKey"
        )
    }
    ReportPosition(state, reportsCameraToHost, onZoomAndPanChanged, fullPagePositions)

    TrackMotion()
    SettleResolution(state)
}

@OptIn(FlowPreview::class)
@Composable
private fun PdfVerticalCamera.ReportPosition(
    state: VerticalPdfReaderState,
    reportsCameraToHost: Boolean,
    onZoomAndPanChanged: ((Float, Offset) -> Unit)?,
    fullPagePositions: List<PdfVerticalPagePosition>,
) {
    fun authoritativePageForCamera(zoom: Float, panY: Float): Int? {
        return mostVisiblePdfVerticalPageIndex(
            pages = fullPagePositions,
            panY = panY,
            zoom = zoom,
            screenHeight = screenHeight,
        )
    }

    LaunchedEffect(fullPagePositions, screenHeight) {
        state.updateAuthoritativeCurrentPage(
            authoritativePageForCamera(cameraZoom, cameraPanY) ?: 0
        )
    }

    LaunchedEffect(zoomAnimatable, panXAnimatable, panYAnimatable, fullPagePositions, screenHeight) {
        snapshotFlow {
            Triple(zoomAnimatable.value, panXAnimatable.value, panYAnimatable.value)
        }.collect { (zoom, panX, panY) ->
            // Direct manipulation already writes the rendered camera synchronously.
            // Animations and programmatic moves mirror their frame values here.
            if (!isInteracting && !isFlinging) {
                commitRenderedCamera(zoom, panX, panY)
            }
        }
    }

    // Reported only when the host asks for it. The consumer is the screen's camera mirror, which
    // persists the position panning was locked at (PdfViewerScreen.kt). Reporting per camera
    // frame while unlocked wrote two screen-scope snapshot states on every frame of every drag
    // and fling, invalidating the screen composition to keep two values nobody read.
    val latestOnZoomAndPanChanged by rememberUpdatedState(onZoomAndPanChanged)
    // Keyed on the flag so turning the lock on subscribes now: snapshotFlow emits the current
    // camera on subscription, so the host learns the camera the lock starts from rather than
    // waiting for the next move - which would have persisted the previous view's camera.
    LaunchedEffect(reportsCameraToHost) {
        snapshotFlow {
            Triple(cameraZoom, cameraPanX, cameraPanY)
        }.collect { (zoom, panX, panY) ->
            if (reportsCameraToHost) {
                latestOnZoomAndPanChanged?.invoke(zoom, Offset(panX, panY))
            }
        }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun PdfVerticalCamera.TrackMotion() {
    LaunchedEffect(isInteracting, isFlinging) {
        if (isInteracting || isFlinging) {
            var previousFrameNanos = withFrameNanos { it }
            while (isActive && (isInteracting || isFlinging)) {
                val frameNanos = withFrameNanos { it }
                val frameMs = (frameNanos - previousFrameNanos) / 1_000_000f
                previousFrameNanos = frameNanos
                if (frameMs >= 20f) {
                    PdfScrollTrace.d(
                        "FRAME slow=${PdfVerticalPerfLog.f(frameMs)}ms " +
                            "interacting=$isInteracting flinging=$isFlinging " +
                            "camera=${PdfVerticalPerfLog.xy(cameraPanX, cameraPanY)}"
                    )
                }
            }
        }
    }

    // Reads the live fling velocity published by the decay itself. The previous version polled
    // panXAnimatable.velocity / panYAnimatable.velocity, but the decay runs on throwaway
    // Animatable instances that are only synchronised after the decay ends, so both readings
    // were zero for the whole fling and isFastFlinging never became true.
    LaunchedEffect(isFlinging) {
        if (isFlinging) {
            isFastFlinging = true
            while (isActive && isFlinging) {
                val totalVelocity = max(abs(flingVelocity.x), abs(flingVelocity.y))
                isFastFlinging = totalVelocity > PDF_FAST_FLING_VELOCITY
                delay(50)
            }
        } else {
            isFastFlinging = false
        }
    }

}

@OptIn(FlowPreview::class)
@Composable
private fun PdfVerticalCamera.SettleResolution(
    state: VerticalPdfReaderState,
) {
    LaunchedEffect(isInteracting) {
        Timber.tag("PdfTouchDebug").i("VerticalReader: isInteracting changed to $isInteracting")
        PdfVerticalPerfLog.i(
            "interaction-state interacting=$isInteracting dragging=$isDragging flinging=$isFlinging " +
                "zoom=${PdfVerticalPerfLog.f(cameraZoom)} pan=${PdfVerticalPerfLog.xy(cameraPanX, cameraPanY)}"
        )
    }

    LaunchedEffect(highResScale) {
        Timber.tag("PdfPerformance").i("VerticalReader HighResScale changed to: $highResScale")
        PdfVerticalPerfLog.i(
            "high-res-scale scale=${PdfVerticalPerfLog.f(highResScale)} zoom=${PdfVerticalPerfLog.f(cameraZoom)} " +
                "interacting=$isInteracting flinging=$isFlinging fastFlinging=$isFastFlinging"
        )
    }

    LaunchedEffect(Unit) {
        snapshotFlow { isInteracting || isFlinging || isZoomAnimating }.collectLatest { isBusy ->
            Timber.tag("PdfDrawPerf").d(
                "VerticalReader Interaction State: isBusy=$isBusy (Interacting=$isInteracting, Flinging=$isFlinging, Fast=$isFastFlinging)"
            )
            PdfVerticalPerfLog.d(
                "render-resolution-gate busy=$isBusy interacting=$isInteracting flinging=$isFlinging " +
                    "fastFlinging=$isFastFlinging highRes=${PdfVerticalPerfLog.f(highResScale)} zoom=${PdfVerticalPerfLog.f(cameraZoom)}"
            )

            if (!isBusy) {
                delay(50)
                val target = cameraZoom
                if (highResScale != target) {
                    Timber.tag("PdfDrawPerf").v("VerticalReader: Updating highResScale to $target")
                    PdfVerticalPerfLog.i(
                        "high-res-scale-update from=${PdfVerticalPerfLog.f(highResScale)} to=${PdfVerticalPerfLog.f(target)} " +
                            "pan=${PdfVerticalPerfLog.xy(cameraPanX, cameraPanY)}"
                    )
                    highResScale = target
                }
            }
        }
    }

    LaunchedEffect(highResScale) {
        Timber.tag("PdfDrawPerf")
            .v("VerticalReader Scale: HighRes=$highResScale, Anim=${cameraZoom}")
    }
}

@Composable
internal fun PdfVerticalCamera.RestoreCamera(
    state: VerticalPdfReaderState,
    onZoomChange: (Float) -> Unit,
    isScrollLocked: Boolean,
    lockedState: Triple<Float, Float, Float>?,
    onZoomAndPanChanged: ((Float, Offset) -> Unit)?,
    layoutInfo: List<PdfPageLayout>,
    layoutHeight: Float,
) {
    var previousScreenWidth by remember { mutableFloatStateOf(0f) }
    var previousScreenHeight by remember { mutableFloatStateOf(0f) }
    val targetPageDuringResize = remember { mutableIntStateOf(-1) }

    if (previousScreenWidth != screenWidth || previousScreenHeight != screenHeight) {
        if (previousScreenWidth > 0f) {
            isResizing = true
            if (targetPageDuringResize.intValue == -1) {
                targetPageDuringResize.intValue = state.currentPage
            }
            pdfSplitZoomDiag(
                "vert.viewportResize viewport=(${previousScreenWidth.diagF()}x${previousScreenHeight.diagF()})" +
                    "->(${screenWidth.diagF()}x${screenHeight.diagF()}) zoom=${cameraZoom.diagF()} " +
                    "fitZoom=${fitZoom.diagF()} pan=(${cameraPanX.diagF()},${cameraPanY.diagF()}) " +
                    "page=${state.currentPage} locked=$isScrollLocked"
            )
        }
        previousScreenWidth = screenWidth
        previousScreenHeight = screenHeight
    }

    var isInitialLayout by remember { mutableStateOf(true) }
    var previousPageLayout by remember { mutableStateOf<List<PdfPageLayout>>(emptyList()) }

    val restored = remember { mutableStateOf(false) }

    LaunchedEffect(isScrollLocked, lockedState, totalDocHeight, screenWidth, isInteracting, isFlinging) {
        if (!restored.value && isScrollLocked && lockedState != null && totalDocHeight > 0f && screenWidth > 0f && !isInteracting && !isFlinging) {
            val (savedScale, savedPanX, savedPanY) = lockedState

            Timber.tag("PdfLockDiagnostic").i("RESTORING: Scale=$savedScale, X=$savedPanX, Y=$savedPanY")
            pdfSplitZoomDiag(
                "vert.lockedRestore zoom=${savedScale.diagF()} " +
                    "pan=(${savedPanX.diagF()},${savedPanY.diagF()}) " +
                    "fit=${fitZoom.diagF()} viewport=(${screenWidth.diagF()}x${screenHeight.diagF()})"
            )

            val zoomedDocWidth = screenWidth * savedScale
            val minPanX = if (zoomedDocWidth < screenWidth) (screenWidth - zoomedDocWidth) / 2f else -(zoomedDocWidth - screenWidth)
            val maxPanX = if (zoomedDocWidth < screenWidth) minPanX else 0f

            val zoomedDocHeight = totalDocHeight * savedScale
            val minPanY = (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(headerHeightPx)

            zoomAnimatable.stop()
            panXAnimatable.stop()
            panYAnimatable.stop()

            panXAnimatable.updateBounds(minPanX, maxPanX)
            panYAnimatable.updateBounds(minPanY, headerHeightPx)

            zoomAnimatable.snapTo(savedScale)
            panXAnimatable.snapTo(savedPanX)
            val restoredPanY = savedPanY.coerceIn(minPanY, headerHeightPx)
            panYAnimatable.snapTo(restoredPanY)
            commitRenderedCamera(savedScale, savedPanX, restoredPanY)

            Timber.tag("PdfLockDiagnostic").d("RESTORE SNAP COMPLETE: Scale=${cameraZoom}, X=${cameraPanX}, Y=${cameraPanY}")

            restored.value = true
        }
    }

    // Viewport keys (screenWidth/screenHeight) re-run this correction when
    // a split divider resizes the pane without changing page layout keys.
    var anchoredCameraLayout by remember { mutableStateOf(PdfCameraAnchorSignature(0f, 0f, -1, 0f)) }
    LaunchedEffect(layoutInfo, screenWidth, screenHeight, isInteracting, isFlinging, isZoomAnimating) {
        // Real page dimensions can arrive while the pointer or decay animation owns the
        // camera. Re-run this effect when motion ends instead of correcting underneath it.
        if (isInteracting || isFlinging || isZoomAnimating) {
            if (isResizing) pdfSplitZoomDiag("vert.resizeReanchorDeferred zoom=${cameraZoom.diagF()} fit=${fitZoom.diagF()}")
            return@LaunchedEffect
        }
        val currentAnchor = PdfCameraAnchorSignature(screenWidth, screenHeight, layoutInfo.size, layoutHeight)
        // The gesture-state keys re-run this effect after every pinch, tap,
        // or zoom animation. A re-anchor may only answer real viewport or
        // layout changes; re-fitting on every idle transition destroyed the
        // zoom a scroll-locked pane had just made with a pinch.
        if (!isInitialLayout && anchoredCameraLayout == currentAnchor) {
            return@LaunchedEffect
        }
        if (!isInitialLayout && isScrollLocked) {
            // A locked camera must re-fit on ANY viewport resize. Split
            // divider drags change pane bounds without flipping the
            // width/height orientation, so gating on orientation flips
            // left locked panes mis-fit after a resize.
            if (lockedState != null && !restored.value) {
                pdfSplitZoomDiag(
                    "vert.lockedReanchor.deferredRestore zoom=${cameraZoom.diagF()} " +
                        "layoutChanged=true restorePending=true"
                )
                return@LaunchedEffect
            }
            // A re-fit snaps to `fitZoom`, so it may only answer a change in the space the
            // camera lives in. Refining the page layout (real page sizes, more virtual pages)
            // leaves the viewport alone, and re-fitting there threw away the zoom a reopen had
            // just restored - which read as the document zooming back out to 100%.
            val viewportChanged = anchoredCameraLayout.widthPx != screenWidth ||
                anchoredCameraLayout.heightPx != screenHeight
            if (!viewportChanged) {
                pdfSplitZoomDiag(
                    "vert.lockedReanchor.skipped zoom=${cameraZoom.diagF()} " +
                        "layoutChanged=true viewport=(${screenWidth.diagF()}x${screenHeight.diagF()})"
                )
                anchoredCameraLayout = currentAnchor
                return@LaunchedEffect
            }
            restoreLockedViewport(
                restored,
                state, onZoomChange, onZoomAndPanChanged, layoutInfo, layoutHeight,
                targetPageDuringResize,
            )
        } else if (!isInitialLayout && !isScrollLocked) {
            restoreReadingAnchor(state, layoutInfo, layoutHeight, targetPageDuringResize, previousPageLayout)
        }

        if (!isInitialLayout) {
            delay(50)
            if (isResizing) {
                pdfSplitZoomDiag(
                    "vert.resizeEnd zoom=${cameraZoom.diagF()} fitZoom=${fitZoom.diagF()} " +
                        "pan=(${cameraPanX.diagF()},${cameraPanY.diagF()}) page=${state.currentPage}"
                )
            }
            isResizing = false
            targetPageDuringResize.intValue = -1
        }
        previousPageLayout = layoutInfo
        isInitialLayout = false
        anchoredCameraLayout = currentAnchor
    }
}

private suspend fun PdfVerticalCamera.restoreLockedViewport(
    restored: androidx.compose.runtime.MutableState<Boolean>,
    state: VerticalPdfReaderState,
    onZoomChange: (Float) -> Unit,
    onZoomAndPanChanged: ((Float, Offset) -> Unit)?,
    layoutInfo: List<PdfPageLayout>,
    layoutHeight: Float,
    targetPageDuringResize: androidx.compose.runtime.MutableIntState,
) {
    val targetPageIdx = if (targetPageDuringResize.intValue != -1) {
        targetPageDuringResize.intValue
    } else {
        state.currentPage
    }

    val newLayout = layoutInfo
    val pageLayout = newLayout.getOrNull(targetPageIdx)

    if (pageLayout != null) {
        val resetCamera = calculateLockedOrientationResetCamera(
            pageTopY = pageLayout.y,
            totalDocHeight = layoutHeight,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            headerHeightPx = headerHeightPx,
            footerHeightPx = footerHeightPx,
            fitZoom = fitZoom
        )
        pdfSplitZoomDiag(
            "vert.lockedReanchor targetPage=$targetPageIdx zoom=${cameraZoom.diagF()} " +
                "-> ${resetCamera.zoom.diagF()} pan=(${cameraPanX.diagF()},${cameraPanY.diagF()})"
        )

        panXAnimatable.updateBounds(null, null)
        panYAnimatable.updateBounds(null, null)

        coroutineScope {
            launch { zoomAnimatable.snapTo(resetCamera.zoom) }
            launch { panXAnimatable.snapTo(resetCamera.panX) }
            launch { panYAnimatable.snapTo(resetCamera.panY) }
        }

        commitRenderedCamera(resetCamera.zoom, resetCamera.panX, resetCamera.panY)
        state.updateAuthoritativeCurrentPage(targetPageIdx)
        restored.value = true
        onZoomChange(resetCamera.zoom)
        onZoomAndPanChanged?.invoke(resetCamera.zoom, Offset(resetCamera.panX, resetCamera.panY))
        Timber.tag("PdfLockDiagnostic").i(
            "Orientation changed while locked; reset zoom to fit and kept page $targetPageIdx"
        )
    }
}

private suspend fun PdfVerticalCamera.restoreReadingAnchor(
    state: VerticalPdfReaderState,
    layoutInfo: List<PdfPageLayout>,
    layoutHeight: Float,
    targetPageDuringResize: androidx.compose.runtime.MutableIntState,
    previousPageLayout: List<PdfPageLayout>,
) {
    val targetPageIdx = if (targetPageDuringResize.intValue != -1) {
        targetPageDuringResize.intValue
    } else {
        state.currentPage
    }

    val newLayout = layoutInfo
    val pageLayout = newLayout.getOrNull(targetPageIdx)

    if (pageLayout != null) {
        val currentZoom = cameraZoom
        val isFirstRealLayout = previousPageLayout.isEmpty()
        val shouldRefit = pdfVerticalResizeShouldRefit(
            currentZoom = currentZoom,
            fitZoom = fitZoom,
            isFirstRealLayout = isFirstRealLayout,
        )
        val targetZoom = if (shouldRefit) fitZoom else currentZoom
        val isViewportResize = targetPageDuringResize.intValue != -1
        pdfSplitZoomDiag(
            "vert.resizeReanchor targetPage=$targetPageIdx zoom=${currentZoom.diagF()} " +
                "fitZoom=${fitZoom.diagF()} isFit=$shouldRefit targetZoom=${targetZoom.diagF()} " +
                "isViewportResize=$isViewportResize firstLayout=$isFirstRealLayout " +
                "pan=(${cameraPanX.diagF()},${cameraPanY.diagF()})"
        )
        val oldAnchorPage = if (!isViewportResize && !isFirstRealLayout && previousPageLayout.isNotEmpty()) {
            val oldDocumentCenter = (screenHeight / 2f - cameraPanY) /
                currentZoom.coerceAtLeast(0.01f)
            previousPageLayout.firstOrNull {
                oldDocumentCenter in it.y..(it.y + it.height)
            } ?: previousPageLayout.getOrNull(targetPageIdx)
        } else {
            null
        }

        // Geometry refinement must preserve the PDF point currently under the
        // viewport centre. Snapping to the page top made mixed-size documents
        // visibly jump when their real aspect ratios arrived.
        val targetPanY = if (oldAnchorPage != null) {
            preservedPdfVerticalPanY(
                oldPanY = cameraPanY,
                oldZoom = currentZoom,
                newZoom = targetZoom,
                viewportAnchorY = screenHeight / 2f,
                oldPageTopY = oldAnchorPage.y,
                oldPageHeight = oldAnchorPage.height,
                newPageTopY = pageLayout.y,
                newPageHeight = pageLayout.height,
            )
        } else {
            headerHeightPx - (pageLayout.y * targetZoom)
        }
        val zoomedDocHeight = layoutHeight * targetZoom
        val minPanY = (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(headerHeightPx)
        val finalPanY = targetPanY.coerceIn(minPanY, headerHeightPx)

        val targetPanX = if (shouldRefit) {
            if ((screenWidth * targetZoom) < screenWidth) {
                (screenWidth - (screenWidth * targetZoom)) / 2f
            } else 0f
        } else {
            // A divider drag resizes the viewport without touching the
            // camera; a pan preserved from the old width can sit outside
            // the new bounds and made the next pinch/fling jump to the
            // left edge. Clamp it into the resized viewport.
            preservedPdfVerticalPanXAfterViewportResize(
                panX = cameraPanX,
                zoom = targetZoom,
                viewportWidth = screenWidth,
            )
        }

        panXAnimatable.updateBounds(null, null)
        panYAnimatable.updateBounds(null, null)

        coroutineScope {
            launch { zoomAnimatable.snapTo(targetZoom) }
            launch { panXAnimatable.snapTo(targetPanX) }
            launch { panYAnimatable.snapTo(finalPanY) }
        }
        commitRenderedCamera(targetZoom, targetPanX, finalPanY)
        pdfSplitZoomDiag(
            "vert.resizeReanchor.applied zoom=${cameraZoom.diagF()} " +
                "pan=(${cameraPanX.diagF()},${cameraPanY.diagF()})"
        )
    }
}

@Composable
internal fun PdfVerticalCamera.BindScroll(
    state: VerticalPdfReaderState,
    pdfDocument: StableHolder<ReaderDocument>,
    documentKey: String,
    onZoomChange: (Float) -> Unit,
    isScrollLocked: Boolean,
    zoomResets: PdfZoomResets?,
    layoutInfo: List<PdfPageLayout>,
) {
    ResetZoom(pdfDocument, documentKey, onZoomChange, isScrollLocked, zoomResets)
    LaunchedEffect(
        totalDocHeight, screenHeight, headerHeightPx, footerHeightPx,
        isInteracting, isFlinging, isResizing, isZoomAnimating
    ) {
        if (
            zoomAnimatable.isRunning || panXAnimatable.isRunning || panYAnimatable.isRunning ||
            isInteracting || isFlinging || isResizing || isZoomAnimating
        ) {
            return@LaunchedEffect
        }

        val currentPanY = cameraPanY
        val currentPanX = cameraPanX
        val currentZoom = cameraZoom

        val (z, x, y) = clampCamera(currentZoom, currentPanX, currentPanY)

        if (z != currentZoom) {
            pdfSplitZoomDiag(
                "vert.clampSnapZoom zoom=${currentZoom.diagF()} -> ${z.diagF()} " +
                    "fit=${fitZoom.diagF()} max=$PDF_MAX_ZOOM_SCALE"
            )
        }
        if (y != currentPanY) {
            panYAnimatable.snapTo(y)
            commitRenderedCamera(currentZoom, currentPanX, y)
        }
        if (x != currentPanX) {
            if (isScrollLocked) {
                Timber.tag("PdfLockDiagnostic").d("FORCED SNAP: X=$currentPanX to $x")
            }
            panXAnimatable.snapTo(x)
            commitRenderedCamera(currentZoom, x, cameraPanY)
        }
    }

    BindPageScrolling(state, layoutInfo)
}

@Composable
private fun PdfVerticalCamera.ResetZoom(
    pdfDocument: StableHolder<ReaderDocument>,
    documentKey: String,
    onZoomChange: (Float) -> Unit,
    isScrollLocked: Boolean,
    zoomResets: PdfZoomResets?,
) {
    PdfZoomResetEffect(
        zoomResets, documentKey, pdfDocument.item, screenWidth, screenHeight, fitZoom, isScrollLocked,
    ) {
        if (needsPdfZoomReset(cameraZoom, fitZoom, isScrollLocked)) {
            pdfSplitZoomDiag("vert.resetZoomTrigger zoom=${cameraZoom.diagF()} -> fit=${fitZoom.diagF()}")
            zoomAnimatable.stop()
            panXAnimatable.stop()
            panYAnimatable.stop()

            val startZoom = cameraZoom
            val startPanX = cameraPanX
            val startPanY = cameraPanY

            val pivotScreenX = screenWidth / 2f
            val pivotScreenY = screenHeight / 2f

            val pivotContentX = (pivotScreenX - startPanX) / startZoom
            val pivotContentY = (pivotScreenY - startPanY) / startZoom

            val rawNextPanX = pivotScreenX - (pivotContentX * fitZoom)
            val rawNextPanY = pivotScreenY - (pivotContentY * fitZoom)

            val (finalZoom, finalX, finalY) = clampCamera(fitZoom, rawNextPanX, rawNextPanY)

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
        }
    }

}

@Composable
private fun PdfVerticalCamera.BindPageScrolling(
    state: VerticalPdfReaderState,
    layoutInfo: List<PdfPageLayout>,
) {
    LaunchedEffect(layoutInfo, totalDocHeight, screenHeight, headerHeightPx) {
        val calculateTargetPanY = { index: Int ->
            if (index in layoutInfo.indices) {
                val targetPage = layoutInfo[index]
                val currentZoom = cameraZoom

                val screenCenterY = screenHeight / 2f
                val pageCenterY = (targetPage.y + targetPage.height / 2f) * currentZoom

                val targetPanY = screenCenterY - pageCenterY

                val zoomedDocHeight = totalDocHeight * currentZoom
                val minPanY = (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(
                    headerHeightPx
                )

                targetPanY.coerceIn(minPanY, headerHeightPx)
            } else {
                null
            }
        }

        state.scrollToPageHandler = { index ->
            val clampedPanY = calculateTargetPanY(index)
            if (clampedPanY != null) {
                panYAnimatable.animateTo(clampedPanY, animationSpec = tween(500))
                commitRenderedCamera(cameraZoom, cameraPanX, clampedPanY)
            }
        }

        state.snapToPageHandler = { index ->
            val clampedPanY = calculateTargetPanY(index)
            Timber.tag("PdfPositionDebug").d("VerticalReader: snapToPage($index) called. ClampedPanY: $clampedPanY")
            if (clampedPanY != null) {
                panYAnimatable.snapTo(clampedPanY)
                commitRenderedCamera(cameraZoom, cameraPanX, clampedPanY)
            }
        }

        state.scrollByHandler = { delta ->
            val currentZoom = cameraZoom
            val zoomedDocHeight = totalDocHeight * currentZoom

            val minPanY = (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(headerHeightPx)

            val targetPanY = (cameraPanY - delta).coerceIn(minPanY, headerHeightPx)

            if (abs(targetPanY - cameraPanY) > 0.5f) {
                panYAnimatable.animateTo(
                    targetValue = targetPanY,
                    animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing)
                )
                commitRenderedCamera(currentZoom, cameraPanX, targetPanY)
            }
        }

        state.scrollToTopHandler = {
            panYAnimatable.animateTo(
                targetValue = headerHeightPx,
                animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing)
            )
            commitRenderedCamera(cameraZoom, cameraPanX, headerHeightPx)
        }

        state.scrollToBottomHandler = {
            val currentZoom = cameraZoom
            val zoomedDocHeight = totalDocHeight * currentZoom
            val minPanY = (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(headerHeightPx)
            panYAnimatable.animateTo(
                targetValue = minPanY,
                animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing)
            )
            commitRenderedCamera(currentZoom, cameraPanX, minPanY)
        }
    }
}

@Composable
internal fun PdfVerticalCamera.AutoScroll(
    isAutoScrollPlaying: Boolean,
    isAutoScrollTempPaused: Boolean,
    autoScrollSpeed: Float,
    onInteractionListener: () -> Unit,
    fullPagePositions: List<PdfVerticalPagePosition>,
) {
    LaunchedEffect(
        isAutoScrollPlaying,
        isAutoScrollTempPaused,
        autoScrollSpeed,
        totalDocHeight,
        screenHeight,
        fullPagePositions,
        isInteracting,
        isFlinging,
    ) {
        if (isAutoScrollPlaying && !isAutoScrollTempPaused && !isInteracting && !isFlinging) {
            val baseSpeedPxPerSec = 80f
            var lastFrameTime = withFrameNanos { it }

            while (isActive) {
                val frameTime = withFrameNanos { it }
                val deltaSeconds = (frameTime - lastFrameTime) / 1_000_000_000f
                lastFrameTime = frameTime

                if (deltaSeconds > 0.1f) continue

                val pixelMove = (baseSpeedPxPerSec * autoScrollSpeed) * deltaSeconds

                val currentPanY = cameraPanY
                val currentZoom = cameraZoom
                val zoomedDocHeight = totalDocHeight * currentZoom

                val minPanY = (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(headerHeightPx)

                val newPanY = (currentPanY - pixelMove).coerceIn(minPanY, headerHeightPx)

                panYAnimatable.snapTo(newPanY)
                commitRenderedCamera(cameraZoom, cameraPanX, newPanY)

                @Suppress("ControlFlowWithEmptyBody") if (newPanY <= minPanY + 0.1f) {
                    // Reached end
                }
            }
        }
    }

    LaunchedEffect(isInteracting) {
        if (isInteracting && isAutoScrollPlaying) {
            onInteractionListener()
        }
    }
}

@Composable
internal fun PdfVerticalCamera.FollowCursor(
    isEditMode: Boolean,
    selectedTool: InkType,
    richTextController: RichTextController?,
    isScrollLocked: Boolean,
    textDockCoversBottom: Boolean,
    density: Density,
    imeBottom: Int,
    layoutInfo: List<PdfPageLayout>,
) {
    // Bottom space the text toolbar covers while the keyboard is open.
    // The cursor-follow window and the scroll clamp both reserve it so a
    // new line lands above the bar instead of under it.
    val textDockReservePx = with(density) {
        if (textDockCoversBottom) PdfTextDockHeight.toPx() else 0f
    }

    // Cursor-follow arming: typing/tapping re-arms (cursor rect changes),
    // a manual drag or fling disarms so free scroll sticks instead of
    // snapping back to the caret on release.
    var cursorFollowArmed by remember { mutableStateOf(true) }
    var lastFollowCursorPage by remember { mutableIntStateOf(-1) }
    var lastFollowCursorRect by remember { mutableStateOf<Rect?>(null) }

    LaunchedEffect(isInteracting, isFlinging) {
        if ((isInteracting || isFlinging) && cursorFollowArmed) {
            cursorFollowArmed = false
            pdfRichCursorTrace(
                "follow disarm userScroll interacting=$isInteracting flinging=$isFlinging"
            )
        }
    }

    ConstrainCamera(isEditMode, selectedTool, isScrollLocked, imeBottom, textDockReservePx)

    LaunchedEffect(
        richTextController?.cursorPageIndex,
        richTextController?.cursorRectInPage,
        imeBottom,
        textDockReservePx,
        density,
        isEditMode,
        selectedTool,
        layoutInfo,
        isInteracting,
        isFlinging,
    ) {
        val controller = richTextController ?: return@LaunchedEffect

        if (imeBottom == 0 || !isEditMode || selectedTool != InkType.TEXT || isInteracting || isFlinging) {
            return@LaunchedEffect
        }

        val pageIndex = controller.cursorPageIndex
        val cursorRect = controller.cursorRectInPage

        if (pageIndex < 0 || cursorRect == null) {
            pdfRichCursorTrace("follow skip page=$pageIndex rect=null ime=$imeBottom")
            return@LaunchedEffect
        }

        if (pageIndex != lastFollowCursorPage || cursorRect != lastFollowCursorRect) {
            lastFollowCursorPage = pageIndex
            lastFollowCursorRect = cursorRect
            if (!cursorFollowArmed) {
                pdfRichCursorTrace("follow rearm edit page=$pageIndex rect=${cursorRect.pdfRichCursorSummary()}")
            }
            cursorFollowArmed = true
        }
        if (!cursorFollowArmed) {
            pdfRichCursorTrace("follow skip disarmed page=$pageIndex rect=${cursorRect.pdfRichCursorSummary()}")
            return@LaunchedEffect
        }

        followCaret(
            textDockCoversBottom, density, imeBottom, layoutInfo, cursorRect, pageIndex,
            textDockReservePx,
        )
    }
}

@Composable
private fun PdfVerticalCamera.ConstrainCamera(
    isEditMode: Boolean,
    selectedTool: InkType,
    isScrollLocked: Boolean,
    imeBottom: Int,
    textDockReservePx: Float,
) {
    LaunchedEffect(
        headerHeightPx,
        footerHeightPx,
        totalDocHeight,
        screenHeight,
        imeBottom,
        textDockReservePx,
        isEditMode,
        selectedTool,
        isInteracting,
        isFlinging,
        isResizing
    ) {
        if (isInteracting || isFlinging || isResizing) return@LaunchedEffect

        val currentZoom = cameraZoom
        val zoomedDocHeight = totalDocHeight * currentZoom
        val zoomedDocWidth = screenWidth * currentZoom

        val isAnimating = zoomAnimatable.isRunning || panYAnimatable.isRunning || panXAnimatable.isRunning

        val isTextEditing = isEditMode && selectedTool == InkType.TEXT && imeBottom > 0
        val effectiveFooterPx = if (isTextEditing) 0f else footerHeightPx
        val extraScrollForIme = if (isTextEditing) imeBottom.toFloat() + textDockReservePx else 0f

        val minPanY = (screenHeight - effectiveFooterPx - zoomedDocHeight - extraScrollForIme).coerceAtMost(headerHeightPx)

        val minPanX: Float
        val maxPanX: Float
        if (zoomedDocWidth < screenWidth) {
            val centeredX = (screenWidth - zoomedDocWidth) / 2f
            minPanX = centeredX
            maxPanX = centeredX
        } else {
            minPanX = -(zoomedDocWidth - screenWidth)
            maxPanX = 0f
        }

        if (!isAnimating) {
            if (isScrollLocked) {
                Timber.tag("PdfLockDiagnostic").v("CLAMP CHECK: X=${cameraPanX} | Allowed Range=[$minPanX, $maxPanX]")
            }
            panYAnimatable.updateBounds(lowerBound = minPanY, upperBound = headerHeightPx)
            panXAnimatable.updateBounds(lowerBound = minPanX, upperBound = maxPanX)
        } else {
            panYAnimatable.updateBounds(
                lowerBound = minOf(panYAnimatable.lowerBound ?: minPanY, minPanY),
                upperBound = maxOf(panYAnimatable.upperBound ?: headerHeightPx, headerHeightPx)
            )
            panXAnimatable.updateBounds(
                lowerBound = minOf(panXAnimatable.lowerBound ?: minPanX, minPanX),
                upperBound = maxOf(panXAnimatable.upperBound ?: maxPanX, maxPanX)
            )
        }
    }
}

private suspend fun PdfVerticalCamera.followCaret(
    textDockCoversBottom: Boolean,
    density: Density,
    imeBottom: Int,
    layoutInfo: List<PdfPageLayout>,
    cursorRect: Rect,
    pageIndex: Int,
    textDockReservePx: Float,
) {
    val pageLayout = layoutInfo.find { it.index == pageIndex }

    if (pageLayout != null) {
        val currentPanY = cameraPanY
        val currentZoom = cameraZoom

        val topSafePx = with(density) { 80.dp.toPx() }
        val caretPadPx = with(density) { 12.dp.toPx() }
        val window = PdfCursorFollowWindow(
            screenHeightPx = screenHeight,
            imeBottomPx = imeBottom.toFloat(),
            dockReservePx = if (textDockCoversBottom) textDockReservePx else 0f,
            topSafePx = topSafePx,
            caretPaddingPx = caretPadPx,
        )
        val requiredShift = pdfCursorFollowShift(
            cursorTopDocPx = pageLayout.y + cursorRect.top,
            cursorBottomDocPx = pageLayout.y + cursorRect.bottom,
            zoom = currentZoom,
            panY = currentPanY,
            window = window,
        )
        val cursorTopScreen = (pageLayout.y + cursorRect.top) * currentZoom + currentPanY
        val cursorBottomScreen = (pageLayout.y + cursorRect.bottom) * currentZoom + currentPanY
        val visibleBottom = screenHeight - imeBottom - window.dockReservePx

        if (abs(requiredShift) > 10f) {
            val targetPanY = currentPanY + requiredShift
            pdfRichCursorTrace(
                "follow apply page=$pageIndex cursorScreen=${cursorTopScreen.roundToInt()}..${cursorBottomScreen.roundToInt()} " +
                    "visible=${topSafePx.roundToInt()}..${visibleBottom.roundToInt()} shift=${requiredShift.roundToInt()} " +
                    "panY=${currentPanY.roundToInt()}->${targetPanY.roundToInt()}"
            )
            panYAnimatable.snapTo(targetPanY)
            commitRenderedCamera(currentZoom, cameraPanX, targetPanY)
        } else {
            pdfRichCursorTrace(
                "follow visible page=$pageIndex cursorScreen=${cursorTopScreen.roundToInt()}..${cursorBottomScreen.roundToInt()} " +
                    "visible=${topSafePx.roundToInt()}..${visibleBottom.roundToInt()}"
            )
        }
    }
}
