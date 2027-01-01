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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.pdf.PDF_MAX_ZOOM_SCALE
import io.github.fpqc.doxa.shared.ui.launchScrollPhysics
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

@Composable
internal fun PdfVerticalCamera.gestureModifier(
    state: VerticalPdfReaderState,
    onZoomChange: (Float) -> Unit,
    onPageClick: () -> Unit,
    isEditMode: Boolean,
    drawingState: PdfDrawingState,
    selectedTool: InkType,
    isScrollLocked: Boolean,
    isStylusOnlyMode: Boolean,
    isHighlighterSnapEnabled: Boolean,
    showPageGap: Boolean,
    verticalPageBackgroundColor: Color,
    density: Density,
    viewConfiguration: ViewConfiguration,
    scope: CoroutineScope,
    layoutInfo: List<PdfPageLayout>,
    fullPagePositions: List<PdfVerticalPagePosition>,
    selectionDismissal: PdfSelectionDismissal,
    globalDrawingModifier: Modifier,
    tapZoom: PdfVerticalTapZoom,
): Modifier {
    val currentOnPageClick by rememberUpdatedState(onPageClick)

    return Modifier
        .fillMaxSize()
        .background(if (showPageGap) Color.Transparent else verticalPageBackgroundColor)
        // Touchpads send scroll events rather than press-and-drag changes.
        // The custom PDF camera handles the latter itself, so explicitly
        // translate wheel/trackpad deltas into bounded vertical panning.
        .pointerInput(totalDocHeight, screenHeight, headerHeightPx, footerHeightPx, fullPagePositions) {
            val scrollStepPx = with(density) { 48.dp.toPx() }
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type != PointerEventType.Scroll) continue

                    val scrollDeltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    if (scrollDeltaY == 0f) continue

                    val zoomedDocumentHeight = totalDocHeight * cameraZoom
                    val minPanY = (
                        screenHeight - footerHeightPx - zoomedDocumentHeight
                    ).coerceAtMost(headerHeightPx)
                    val targetPanY = pdfTouchpadScrollTargetPanY(
                        currentPanY = cameraPanY,
                        scrollDeltaY = scrollDeltaY,
                        scrollStepPx = scrollStepPx,
                        minPanY = minPanY,
                        maxPanY = headerHeightPx
                    )

                    if (targetPanY != cameraPanY) {
                        verticalFlingJob?.cancel()
                        verticalFlingJob = null
                        cameraEpoch = nextPdfVerticalCameraEpoch(cameraEpoch)
                        scope.launch(start = CoroutineStart.UNDISPATCHED) {
                            panYAnimatable.stop()
                            panYAnimatable.snapTo(targetPanY)
                        }
                        commitRenderedCamera(cameraZoom, cameraPanX, targetPanY)
                    }
                    event.changes.forEach { it.consume() }
                }
            }
        }
        .then(globalDrawingModifier)
        // Vertical zoom gestures live here so page tap handlers do not steal
        // alternating double-tap-hold attempts.
        .pointerInput(
            layoutInfo,
            isEditMode,
            selectedTool,
            isStylusOnlyMode,
            isScrollLocked
        ) {
            val isTapDetectionAllowed = !isEditMode ||
                    selectedTool == InkType.TEXT ||
                    isStylusOnlyMode

            if (!isTapDetectionAllowed) {
                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                    "vertical.rootDetector.disabled edit=$isEditMode tool=$selectedTool stylusOnly=$isStylusOnlyMode"
                )
                return@pointerInput
            }

            Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                "vertical.rootDetector.enabled scrollLocked=$isScrollLocked edit=$isEditMode " +
                    "tool=$selectedTool pages=${layoutInfo.size} zoom=${cameraZoom}"
            )

            fun isOverPage(screenOffset: Offset): Boolean {
                val zoom = cameraZoom.takeIf { it > 0f } ?: fitZoom
                val docX = (screenOffset.x - cameraPanX) / zoom
                val docY = (screenOffset.y - cameraPanY) / zoom
                return layoutInfo.any { page ->
                    docX >= 0f &&
                        docX <= page.width &&
                        docY >= page.y &&
                        docY <= page.y + page.height
                }
            }

            detectPdfTapAndOneHandZoomGestures(
                viewConfiguration = viewConfiguration,
                canStartOneHandZoom = { !isScrollLocked },
                // Visible pages own ordinary double-tap zoom so the tap can be converted
                // from page-local coordinates exactly once. The root still owns the
                // double-tap-and-drag gesture, including starts in page gaps.
                canHandleQuickDoubleTap = { false },
                consumeSingleTap = false,
                onTap = { offset ->
                    val overPage = isOverPage(offset)
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                        "vertical.rootTap offset=$offset overPage=$overPage"
                    )
                    if (!overPage) {
                        if (!selectionDismissal.dismiss()) currentOnPageClick()
                    }
                },
                onQuickDoubleTap = { offset ->
                    pdfZoomDiagnostic("vertical root quickDoubleTap ignored position=$offset")
                },
                onOneHandZoomHoldStart = { offset ->
                    if (!isScrollLocked) {
                        Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                            "vertical.rootOneHandHoldStart offset=$offset"
                        )
                        tapZoom.onDoubleTapDragZoomStart(offset)
                    }
                },
                onOneHandZoom = { offset, totalDragY ->
                    if (!isScrollLocked) {
                        tapZoom.onDoubleTapDragZoom(offset, totalDragY)
                    }
                },
                onOneHandZoomEnd = { _ ->
                    if (!isScrollLocked || isVerticalOneHandZooming) {
                        Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d("vertical.rootOneHandEnd")
                        tapZoom.onDoubleTapDragZoomEnd()
                    }
                }
            )
        }
        // Keys are the things that change what this detector *does*, never the document
        // geometry. `totalDocHeight` and `fullPagePositions` used to be keys: any relayout
        // that produced new list instances tore the detector down and restarted
        // `awaitEachGesture` mid-gesture, silently dropping the camera takeover and leaving
        // the next pointer event to start from a stale origin. Those values are now read
        // through `rememberUpdatedState` inside the body instead.
        .pointerInput(
            isEditMode,
            selectedTool,
            isScrollLocked,
            isStylusOnlyMode,
            isHighlighterSnapEnabled
        ) {
            val tracker = VelocityTracker()
            val decay = splineBasedDecay<Float>(this)
            val touchSlop = viewConfiguration.touchSlop
            // Document geometry, read live rather than captured as a pointerInput key so a
            // relayout cannot restart this gesture loop.
            val latestTotalDocHeight = totalDocHeight
            val latestScreenHeight = screenHeight

            awaitEachGesture {
                Timber.tag("PdfTouchDebug").v(
                    "VerticalReader: Gesture Loop Start. isEditMode=$isEditMode"
                )

                val down = awaitFirstDown(requireUnconsumed = false)
                scrollTraceGestureId = nextPdfVerticalCameraEpoch(scrollTraceGestureId)
                val traceGestureId = scrollTraceGestureId
                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                    "vertical.scrollDetector.down consumed=${down.isConsumed} pos=${down.position} " +
                        "zoom=${cameraZoom} pan=(${cameraPanX},${cameraPanY})"
                )
                isInteracting = true
                isDragging = false
                // Prepare the lightweight page-rendering path on ACTION_DOWN so its
                // recomposition does not land on the first visible post-slop movement.
                // Actual camera ownership and gesture consumption still wait for slop.
                isScrollPreparing = !isEditMode ||
                    selectedTool == InkType.TEXT ||
                    (isStylusOnlyMode && down.type == PointerType.Touch)
                val gestureStartNanos = PdfVerticalPerfLog.nowNanos()
                var gestureLastSampleMs = System.currentTimeMillis()
                var gestureEventCount = 0
                var gestureConsumedEventCount = 0
                var gestureCanceledEventCount = 0
                var gestureZoomEventCount = 0
                var gestureMaxPanDelta = 0f
                var traceLastEventUptime = down.uptimeMillis
                var tracePreviousEventUptime = down.uptimeMillis
                PdfVerticalPerfLog.i(
                    "gesture-start type=${down.type} scrollLocked=$isScrollLocked edit=$isEditMode tool=$selectedTool " +
                        "zoom=${PdfVerticalPerfLog.f(cameraZoom)} highRes=${PdfVerticalPerfLog.f(highResScale)} " +
                        "pan=${PdfVerticalPerfLog.xy(cameraPanX, cameraPanY)} currentPage=${state.currentPage} " +
                        "visible=${state.firstVisiblePage}-${state.lastVisiblePage}"
                )

                Timber.tag("PointerTypeDebug").d("VerticalReader: Input Type detected: ${down.type}")

                val isDrawingGesture = isEditMode &&
                        selectedTool != InkType.TEXT &&
                        (!isStylusOnlyMode || down.type != PointerType.Touch)

                if (isDrawingGesture && down.pressed) {
                    // The ink detector owns single-pointer input. A dot can go straight
                    // from DOWN to UP, so inspect that first event before waiting again.
                    // This branch skips the camera cleanup below, including on cancellation.
                    var handedToCamera = false
                    try {
                        var event = awaitPointerEvent()
                        if (event.changes.size == 1) {
                            while (event.changes.any { it.id == down.id && it.pressed }) {
                                event = awaitPointerEvent()
                            }
                            return@awaitEachGesture
                        }
                        handedToCamera = true
                    } finally {
                        if (!handedToCamera) isInteracting = false
                    }
                }

                Timber.tag("PdfTouchDebug").v(
                    "VerticalReader: Proceeding with gesture logic..."
                )

                // User input must take ownership of the camera before its starting
                // values are sampled. Launching this work allowed an in-flight fling
                // to advance after the samples below, which made the document jump
                // slightly when a finger interrupted deceleration.
                val wasFlinging = verticalFlingJob?.isActive == true && isFlinging
                // Read before the cancel clears it. Used only to decide how aggressively to
                // prefetch for the arriving gesture: a touch that lands mid-fling is about to
                // continue moving fast, so the window is widened immediately.
                val interruptedFlingVelocity = flingVelocity.y
                frameStats.gestureDown(PdfVerticalPerfLog.nowNanos())
                verticalFlingJob?.cancel()
                verticalFlingJob = null
                flingVelocity.clear()
                isFlinging = false
                cameraEpoch = nextPdfVerticalCameraEpoch(cameraEpoch)
                val gestureCameraEpoch = cameraEpoch
                val takeoverStartNanos = PdfVerticalPerfLog.nowNanos()
                gestureCameraTakeoverJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    // Vertical motion is the primary path. Stop it first so a canceled
                    // decay cannot advance while the new gesture samples its origin.
                    panYAnimatable.stop()
                    panXAnimatable.stop()
                    zoomAnimatable.stop()
                    panXAnimatable.updateBounds(null, null)
                    panYAnimatable.updateBounds(null, null)
                    PdfScrollTrace.d(
                        "g=$traceGestureId TAKEOVER duration=${PdfVerticalPerfLog.elapsedMs(takeoverStartNanos)}ms " +
                            "camera=${PdfVerticalPerfLog.xy(cameraPanX, cameraPanY)} epoch=$gestureCameraEpoch"
                    )
                    pdfZoomDiagnostic(
                        "vertical scrollDetector camera takeover complete epoch=$gestureCameraEpoch " +
                            "zoom=${cameraZoom} pan=(${cameraPanX},${cameraPanY})"
                    )
                }

                tracker.resetTracking()
                tracker.addPointerInputChange(down)

                var accumulatedZoom = cameraZoom
                var accumulatedPanX = cameraPanX
                var accumulatedPanY = cameraPanY
                val sampledTakeoverPanX = accumulatedPanX
                val sampledTakeoverPanY = accumulatedPanY
                var cameraTakeoverRebased = gestureCameraTakeoverJob?.isCompleted != false

                var totalPanDistance = 0f
                var netGesturePan = Offset.Zero
                // A touch that arrests an active fling owns the scroll immediately.
                // Requiring touch slop again discards the first part of every short,
                // consecutive swipe and makes those swipes feel as if they do not add up.
                var panLocked = wasFlinging
                var gestureDisambiguationMode = if (wasFlinging) 1 else 0
                var gestureZoomAccumulator = 1f
                var lastLoggedPinchZoom = Float.NaN
                // Set when a child consumes the gesture. Compose's Scrollable cancels the
                // drag in that case and starts no fling, because the child owns the
                // interaction and a fling would move content the child is acting on. This
                // reader used to fall through to the fling with whatever velocity the
                // tracker held, which is what turned a short 1cm glide ending on a tappable
                // glyph into an abrupt unrequested throw.
                var childConsumedGesture = false

                do {
                    val event = awaitPointerEvent()
                    gestureEventCount++
                    // Real pointer history, including the release sample, gives short
                    // flicks the same stable velocity estimation as standard scrollables.
                    event.changes.firstOrNull { it.id == down.id }?.let(tracker::addPointerInputChange)
                    val isMultiTouch = event.changes.size > 1
                    val canceled = event.changes.any { it.isConsumed } && !isMultiTouch

                    if (isVerticalOneHandZooming && !isMultiTouch) {
                        Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).v(
                            "vertical.scrollDetector.skipOneHandActive events=$gestureEventCount " +
                                "changes=${event.changes.joinToString { change ->
                                    "pressed=${change.pressed},consumed=${change.isConsumed},moved=${change.positionChanged()}"
                                }}"
                        )
                        continue
                    }

                    if (canceled) {
                        gestureCanceledEventCount++
                        childConsumedGesture = true
                        Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                            "vertical.scrollDetector.canceledByConsumed mode=$gestureDisambiguationMode " +
                                "events=$gestureEventCount changes=${event.changes.joinToString { change ->
                                    "pressed=${change.pressed},consumed=${change.isConsumed},moved=${change.positionChanged()}"
                                }}"
                        )
                        pdfSplitZoomDiag(
                            "vert.gestureCanceledByConsumed mode=$gestureDisambiguationMode " +
                                "events=$gestureEventCount zoom=${cameraZoom.diagF()} " +
                                "pan=(${cameraPanX.diagF()},${cameraPanY.diagF()})"
                        )
                        Timber.tag("PdfTouchDebug").v(
                            "VerticalReader: Event Canceled (Child consumed?)."
                        )
                    }

                    if (!canceled) {
                        if (!cameraTakeoverRebased && gestureCameraTakeoverJob?.isCompleted == true) {
                            // If cancellation needed a dispatcher turn, preserve every
                            // pointer delta but rebase it onto the decay's exact stop point.
                            accumulatedPanX += cameraPanX - sampledTakeoverPanX
                            accumulatedPanY += cameraPanY - sampledTakeoverPanY
                            cameraTakeoverRebased = true
                        }
                        if (isEditMode && isMultiTouch) {
                            drawingState.onDrawCancel()
                        }

                        val zoomChange = event.calculateZoom()
                        val rawPanChange = event.calculatePan()
                        val panChange = if (isScrollLocked && !isMultiTouch) Offset(0f, rawPanChange.y) else rawPanChange

                        val centroid = event.calculateCentroid(useCurrent = false)
                        val panMagnitude = panChange.getDistance()
                        val currentCentroidSize = event.calculateCentroidSize(
                            useCurrent = true
                        )
                        val previousCentroidSize = currentCentroidSize / zoomChange
                        val spanMagnitude = abs(
                            currentCentroidSize - previousCentroidSize
                        )

                        totalPanDistance += panMagnitude
                        netGesturePan += panChange
                        gestureMaxPanDelta = max(gestureMaxPanDelta, panMagnitude)
                        gestureZoomAccumulator *= zoomChange
                        if (abs(zoomChange - 1f) > 0.001f) {
                            gestureZoomEventCount++
                        }

                        val isZoomPastSlop = abs(gestureZoomAccumulator - 1f) > 0.05f
                        val isPanPastSlop = netGesturePan.getDistance() > touchSlop
                        var justAcquiredPan = false

                        if (gestureDisambiguationMode == 0) {
                            if (isPanPastSlop || isZoomPastSlop) {
                                if (spanMagnitude > panMagnitude * 1.5f) {
                                    gestureDisambiguationMode = 2
                                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                                        "vertical.scrollDetector.modeZoom span=$spanMagnitude pan=$panMagnitude totalPan=$totalPanDistance"
                                    )
                                    pdfSplitZoomDiag(
                                        "vert.modeZoom span=${spanMagnitude.diagF()} pan=${panMagnitude.diagF()} " +
                                            "zoom=${cameraZoom.diagF()} zoomAccum=${gestureZoomAccumulator.diagF()} " +
                                            "multi=$isMultiTouch"
                                    )
                                    Timber.tag("PdfTouchDebug").d(
                                        "Locked to ZOOM (Span > Pan * 1.5)"
                                    )
                                } else {
                                    gestureDisambiguationMode = 1
                                    justAcquiredPan = true
                                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                                        "vertical.scrollDetector.modePan span=$spanMagnitude pan=$panMagnitude totalPan=$totalPanDistance"
                                    )
                                    pdfSplitZoomDiag(
                                        "vert.modePan span=${spanMagnitude.diagF()} pan=${panMagnitude.diagF()} " +
                                            "zoom=${cameraZoom.diagF()} multi=$isMultiTouch"
                                    )
                                    Timber.tag("PdfTouchDebug").d(
                                        "Locked to PAN (Pan Dominant)"
                                    )
                                }
                            }
                        } else if (gestureDisambiguationMode == 1) {
                            if (spanMagnitude > (panMagnitude * 3f) && spanMagnitude > 4f) {
                                gestureDisambiguationMode = 2
                                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                                    "vertical.scrollDetector.modePanToZoom span=$spanMagnitude pan=$panMagnitude"
                                )
                                pdfSplitZoomDiag(
                                    "vert.modePanToZoom span=${spanMagnitude.diagF()} pan=${panMagnitude.diagF()} " +
                                        "zoom=${cameraZoom.diagF()}"
                                )
                                Timber.tag("PdfTouchDebug").d(
                                    "Breakout: Switching PAN -> ZOOM"
                                )
                            }
                        }

                        val isTouchInput = event.changes.all { it.type == PointerType.Touch }
                        val shouldScroll = (panLocked || gestureDisambiguationMode != 0) &&
                                (!isEditMode || selectedTool == InkType.TEXT || isMultiTouch || (isStylusOnlyMode && isTouchInput))
                        var appliedPanForTrace = Offset.Zero

                        if (shouldScroll) {
                            isScrollPreparing = false
                            panLocked = true
                            isDragging = true
                            val appliedPanChange = if (justAcquiredPan) {
                                pdfPanAfterTouchSlop(netGesturePan, touchSlop)
                            } else {
                                panChange
                            }
                            appliedPanForTrace = appliedPanChange
                            if (zoomChange != 1f || appliedPanChange != Offset.Zero) {

                                var effectiveZoomChange = zoomChange
                                if (gestureDisambiguationMode == 1) effectiveZoomChange = 1f

                                val oldZoom = accumulatedZoom
                                val rawTargetZoom = oldZoom * effectiveZoomChange
                                val constrainedZoom = rawTargetZoom.coerceIn(fitZoom, PDF_MAX_ZOOM_SCALE)

                                val prevCentroid = centroid - appliedPanChange
                                val contentPivotX = (prevCentroid.x - accumulatedPanX) / oldZoom
                                val contentPivotY = (prevCentroid.y - accumulatedPanY) / oldZoom

                                val rawNewPanX = centroid.x - (contentPivotX * constrainedZoom)
                                val rawNewPanY = centroid.y - (contentPivotY * constrainedZoom)

                                val (finalZoom, finalX, finalY) = clampCamera(
                                    constrainedZoom, rawNewPanX, rawNewPanY
                                )

                                accumulatedZoom = finalZoom
                                accumulatedPanX = finalX
                                accumulatedPanY = finalY

                                if (accumulatedZoom != cameraZoom) {
                                    if (abs(accumulatedZoom - lastLoggedPinchZoom) > 0.02f) {
                                        lastLoggedPinchZoom = accumulatedZoom
                                        pdfSplitZoomDiag(
                                            "vert.pinchApply zoom=${accumulatedZoom.diagF()} " +
                                                "prev=${cameraZoom.diagF()} fit=${fitZoom.diagF()} " +
                                                "pan=(${accumulatedPanX.diagF()},${accumulatedPanY.diagF()})"
                                        )
                                    }
                                    onZoomChange(accumulatedZoom)
                                }

                                // Direct manipulation has one authoritative state: the
                                // state rendered below. Do not enqueue finger samples behind
                                // the UI dispatcher; applying them here preserves every
                                // delta and removes the release-time catch-up correction.
                                commitRenderedCamera(
                                    accumulatedZoom,
                                    accumulatedPanX,
                                    accumulatedPanY,
                                )

                                val consumedChanges = event.changes.count { it.positionChanged() }
                                event.changes.forEach {
                                    if (it.positionChanged()) it.consume()
                                }
                                if (consumedChanges > 0) {
                                    gestureConsumedEventCount++
                                }

                                val nowMs = System.currentTimeMillis()
                                if (nowMs - gestureLastSampleMs >= PdfVerticalPerfLog.SAMPLE_INTERVAL_MS) {
                                    gestureLastSampleMs = nowMs
                                    PdfVerticalPerfLog.d(
                                        "gesture-drag-sample events=$gestureEventCount consumed=$gestureConsumedEventCount " +
                                            "mode=$gestureDisambiguationMode multi=$isMultiTouch panDelta=${PdfVerticalPerfLog.f(panMagnitude)} " +
                                            "totalPan=${PdfVerticalPerfLog.f(totalPanDistance)} zoomChange=${PdfVerticalPerfLog.f(zoomChange)} " +
                                            "zoom=${PdfVerticalPerfLog.f(accumulatedZoom)} pan=${PdfVerticalPerfLog.xy(accumulatedPanX, accumulatedPanY)} " +
                                            "highRes=${PdfVerticalPerfLog.f(highResScale)}"
                                    )
                                }
                            }
                        }
                        val traceChange = event.changes.firstOrNull { it.id == down.id }
                        val traceNow = traceChange?.uptimeMillis ?: traceLastEventUptime
                        val traceEventDeltaMs = traceNow - tracePreviousEventUptime
                        tracePreviousEventUptime = traceNow
                        if (
                            traceNow - traceLastEventUptime >= PdfScrollTrace.FRAME_SAMPLE_INTERVAL_MS ||
                            traceChange?.pressed == false
                        ) {
                            traceLastEventUptime = traceNow
                            PdfScrollTrace.d(
                                "g=$traceGestureId MOVE t=$traceNow pressed=${traceChange?.pressed} events=$gestureEventCount " +
                                    "rawPan=${PdfVerticalPerfLog.xy(panChange.x, panChange.y)} applied=${PdfVerticalPerfLog.xy(appliedPanForTrace.x, appliedPanForTrace.y)} " +
                                    "eventDt=${traceEventDeltaMs}ms history=${traceChange?.historical?.size ?: 0} " +
                                    "net=${PdfVerticalPerfLog.xy(netGesturePan.x, netGesturePan.y)} mode=$gestureDisambiguationMode locked=$panLocked " +
                                    "takeoverDone=$cameraTakeoverRebased target=${PdfVerticalPerfLog.xy(accumulatedPanX, accumulatedPanY)} " +
                                    "actual=${PdfVerticalPerfLog.xy(cameraPanX, cameraPanY)}"
                            )
                        }
                    }
                } while (!canceled && event.changes.any { it.pressed })

                val gestureDurationMs = PdfVerticalPerfLog.elapsedMs(gestureStartNanos)
                isScrollPreparing = false
                frameStats.gestureUp(PdfVerticalPerfLog.nowNanos())

                if (!cameraTakeoverRebased && gestureCameraTakeoverJob?.isCompleted == true) {
                    accumulatedPanX += cameraPanX - sampledTakeoverPanX
                    accumulatedPanY += cameraPanY - sampledTakeoverPanY
                    cameraTakeoverRebased = true
                }

                if (panLocked) {
                    val velocity = tracker.calculateVelocity()
                    val minFlingVelocity = viewConfiguration.minimumFlingVelocity
                    val (finalZoom, finalX, finalY) = clampCamera(
                        accumulatedZoom, accumulatedPanX, accumulatedPanY
                    )
                    pdfSplitZoomDiag(
                        "vert.gestureEnd panLocked=true zoom=${finalZoom.diagF()} " +
                            "pan=(${finalX.diagF()},${finalY.diagF()}) " +
                            "zoomAccum=${gestureZoomAccumulator.diagF()} mode=$gestureDisambiguationMode"
                    )
                    // The rendered camera is already at the exact pointer position. Keep the
                    // Animatables synchronized as backing state without a visible correction.
                    cameraEpoch = nextPdfVerticalCameraEpoch(cameraEpoch)
                    commitRenderedCamera(finalZoom, finalX, finalY)
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        zoomAnimatable.snapTo(finalZoom)
                        panXAnimatable.snapTo(finalX)
                        panYAnimatable.snapTo(finalY)
                    }
                    if (isInteracting) {
                        Timber.tag("PdfTouchDebug").v("VerticalReader: Interaction ended")
                        isInteracting = false
                    }
                    isDragging = false
                    val zoomedDocWidth = screenWidth * finalZoom
                    val zoomedDocHeight = totalDocHeight * finalZoom

                    val flingMinX: Float
                    val flingMaxX: Float
                    if (zoomedDocWidth < screenWidth) {
                        val centeredX = (screenWidth - zoomedDocWidth) / 2f
                        flingMinX = centeredX
                        flingMaxX = centeredX
                    } else {
                        flingMinX = -(zoomedDocWidth - screenWidth)
                        flingMaxX = 0f
                    }

                    // Where the document actually ends.
                    val hardMinPanY =
                        (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(headerHeightPx)
                    // The decay runs to the elastic limit, not the hard one, so a fling into
                    // the end of the document overshoots and settles the way every other
                    // Android scrolling surface does. Bound to the limit rather than the hard
                    // edge, otherwise animateDecay stops dead mid-curve.
                    val overscrollMinPanY = pdfVerticalOverscrollLimitPx(
                        hardLimitPx = hardMinPanY,
                        viewportHeightPx = screenHeight,
                        outwardSign = -1,
                    )
                    val overscrollMaxPanY = pdfVerticalOverscrollLimitPx(
                        hardLimitPx = headerHeightPx,
                        viewportHeightPx = screenHeight,
                        outwardSign = 1,
                    )
                    val resolvedFling = resolvePdfFlingVelocity(
                        rawX = velocity.x,
                        rawY = velocity.y,
                        displacementX = netGesturePan.x,
                        displacementY = netGesturePan.y,
                        minimumVelocity = minFlingVelocity,
                        maximumVelocity = viewConfiguration.maximumFlingVelocity,
                        allowHorizontal = !isScrollLocked,
                    )
                    // A child owns the interaction from the moment it consumes the gesture, so no fling is
                    // launched: same contract as Compose's Scrollable, and the fix for a
                    // short glide that ended over a tappable glyph throwing the document.
                    val flingX = if (childConsumedGesture) 0f else resolvedFling.x
                    val flingY = if (childConsumedGesture) 0f else resolvedFling.y
                    val shouldRunFling = flingX != 0f || flingY != 0f ||
                        accumulatedZoom !in fitZoom..PDF_MAX_ZOOM_SCALE
                    PdfScrollTrace.d(
                        "g=$traceGestureId UP duration=${gestureDurationMs}ms events=$gestureEventCount " +
                            "path=${PdfVerticalPerfLog.f(totalPanDistance)} net=${PdfVerticalPerfLog.xy(netGesturePan.x, netGesturePan.y)} " +
                            "releaseVelocity=${PdfVerticalPerfLog.xy(velocity.x, velocity.y)} interrupted=${PdfVerticalPerfLog.f(interruptedFlingVelocity)} childConsumed=$childConsumedGesture " +
                            "fling=${PdfVerticalPerfLog.xy(flingX, flingY)} min=${PdfVerticalPerfLog.f(minFlingVelocity)} " +
                            "final=${PdfVerticalPerfLog.xy(finalX, finalY)} actual=${PdfVerticalPerfLog.xy(cameraPanX, cameraPanY)}"
                    )
                    PdfVerticalPerfLog.i(
                        "gesture-end duration=${gestureDurationMs}ms events=$gestureEventCount consumed=$gestureConsumedEventCount " +
                            "canceled=$gestureCanceledEventCount zoomEvents=$gestureZoomEventCount maxPanDelta=${PdfVerticalPerfLog.f(gestureMaxPanDelta)} " +
                            "totalPan=${PdfVerticalPerfLog.f(totalPanDistance)} mode=$gestureDisambiguationMode panLocked=$panLocked shouldRunFling=$shouldRunFling " +
                            "velocity=${PdfVerticalPerfLog.xy(velocity.x, velocity.y)} fling=${PdfVerticalPerfLog.xy(flingX, flingY)} " +
                            "zoom=${PdfVerticalPerfLog.f(finalZoom)} pan=${PdfVerticalPerfLog.xy(finalX, finalY)}"
                    )

                    if (shouldRunFling) {
                        // Publish ownership before launching so idle effects cannot run in
                        // the release-to-fling scheduling gap.
                        isFlinging = true
                        val flingCameraEpoch = cameraEpoch
                        // UNDISPATCHED, like the gesture takeover above. A dispatched launch
                        // leaves a scheduling gap between pointer-up and the first decay
                        // frame in which the camera is frozen; under render load that reads
                        // as a stall followed by a jump, which is the reported micro-hop.
                        //
                        // The pinned motion scale is the other half of #484: with the system
                        // animator duration scale at 0f, Compose plays this decay at its end
                        // value on the first frame, so the whole fling lands as one jump.
                        // Scroll physics must not be disabled by "Remove animations", which
                        // is how every platform scroll surface already behaves.
                        verticalFlingJob = scope.launchScrollPhysics(
                            start = CoroutineStart.UNDISPATCHED,
                        ) {
                            val flingStartNanos = PdfVerticalPerfLog.nowNanos()
                            frameStats.flingStart(flingStartNanos)
                            PdfVerticalPerfLog.i(
                                "fling-start fling=${PdfVerticalPerfLog.xy(flingX, flingY)} " +
                                    "boundsX=${PdfVerticalPerfLog.xy(flingMinX, flingMaxX)} boundsY=${PdfVerticalPerfLog.xy(hardMinPanY, headerHeightPx)} overscrollY=${PdfVerticalPerfLog.xy(overscrollMinPanY, overscrollMaxPanY)} " +
                                    "zoomedDocH=${PdfVerticalPerfLog.f(zoomedDocHeight)} highRes=${PdfVerticalPerfLog.f(highResScale)}"
                            )
                            try {
                                // Start decay from the exact final drag position. A pending
                                // camera update must never land after the fling has begun.
                                zoomAnimatable.snapTo(finalZoom)
                                panXAnimatable.snapTo(finalX)
                                panYAnimatable.snapTo(finalY)
                                if (accumulatedZoom !in fitZoom..PDF_MAX_ZOOM_SCALE) {
                                    zoomAnimatable.animateTo(
                                        finalZoom, animationSpec = tween(300)
                                    )
                                }
                                onZoomChange(zoomAnimatable.targetValue)

                                // Both axes decay independently, as Android scroll physics
                                // does, but they share one committed camera per frame.
                                //
                                // Each decay used to call commitRenderedCamera itself and read
                                // the *other* axis back out of Compose state. On a diagonal
                                // fling the two coroutines then overwrote each other with
                                // one-frame-stale values, which the eye reads as jitter. The
                                // pending values below are plain locals written by whichever
                                // axis advanced this frame, so a frame always commits a
                                // self-consistent pair.
                                var pendingX = finalX
                                var pendingY = finalY
                                var pendingVelocityX = flingX
                                var pendingVelocityY = flingY

                                fun commitFlingFrame() {
                                    frameStats.beginFrame(PdfVerticalPerfLog.nowNanos())
                                    commitRenderedCamera(finalZoom, pendingX, pendingY)
                                    flingVelocity.x = pendingVelocityX
                                    flingVelocity.y = pendingVelocityY
                                    flingVelocity.frameCount += 1
                                    frameStats.flingFrame(
                                        PdfVerticalPerfLog.nowNanos(),
                                        pendingVelocityY,
                                    )
                                }

                                coroutineScope {
                                    if (flingX != 0f) {
                                        launch {
                                            Animatable(finalX).apply {
                                                updateBounds(flingMinX, flingMaxX)
                                                animateDecay(flingX, decay) {
                                                    pendingX = value
                                                    pendingVelocityX = this.velocity
                                                    commitFlingFrame()
                                                }
                                            }
                                        }
                                    }
                                    if (flingY != 0f) {
                                        launch {
                                            Animatable(finalY).apply {
                                                // Bounded to the elastic limit, not the hard
                                                // document edge, so the fling can overshoot
                                                // the last page the way every other Android
                                                // scrolling surface does instead of stopping
                                                // dead mid-curve.
                                                updateBounds(overscrollMinPanY, overscrollMaxPanY)
                                                animateDecay(flingY, decay) {
                                                    pendingY = value
                                                    pendingVelocityY = this.velocity
                                                    commitFlingFrame()
                                                }
                                            }
                                        }
                                    }
                                }

                                // Spring back out of any overscroll. Runs only when the
                                // decay actually left the document past a hard edge, so the
                                // ordinary fling path pays nothing.
                                if (pendingY < hardMinPanY || pendingY > headerHeightPx) {
                                    // Back to the hard edge, not to wherever the elastic
                                    // mapping happens to put an overscrolled value: the
                                    // gesture ended there, so that is where it settles.
                                    val settled = pendingY.coerceIn(hardMinPanY, headerHeightPx)
                                    if (settled != pendingY) {
                                        Animatable(pendingY).animateTo(
                                            settled,
                                            animationSpec = spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMediumLow,
                                            ),
                                        ) {
                                            pendingY = value
                                            commitFlingFrame()
                                        }
                                    }
                                }

                                // Animatables are retained only as programmatic-animation
                                // drivers. Synchronize them after direct decay, never between
                                // a fling frame and the rendered camera.
                                panXAnimatable.updateBounds(null, null)
                                panYAnimatable.updateBounds(null, null)
                                panXAnimatable.snapTo(cameraPanX)
                                panYAnimatable.snapTo(cameraPanY)
                            } finally {
                                val endingVelocityX = flingVelocity.x
                                val endingVelocityY = flingVelocity.y
                                frameStats.endFrame()
                                frameStats.flingEnd(PdfVerticalPerfLog.nowNanos())
                                flingVelocity.clear()
                                PdfVerticalPerfLog.i(
                                    "fling-end duration=${PdfVerticalPerfLog.elapsedMs(flingStartNanos)}ms " +
                                        "zoom=${PdfVerticalPerfLog.f(cameraZoom)} pan=${PdfVerticalPerfLog.xy(cameraPanX, cameraPanY)} " +
                                        "velocity=${PdfVerticalPerfLog.xy(endingVelocityX, endingVelocityY)} " +
                                        frameStats.summary()
                                )
                                Timber.tag(SCROLL_BOUNDS_TAG).i(
                                    "VerticalReader scroll pacing: ${frameStats.dump()}"
                                )
                                // A newer gesture/fling owns this flag after advancing the
                                // camera epoch; an older canceled decay must not clear it.
                                if (cameraEpoch == flingCameraEpoch) {
                                    isFlinging = false
                                }
                                PdfScrollTrace.d(
                                    "g=$traceGestureId END duration=${PdfVerticalPerfLog.elapsedMs(flingStartNanos)}ms " +
                                        "camera=${PdfVerticalPerfLog.xy(cameraPanX, cameraPanY)} " +
                                        "velocity=${PdfVerticalPerfLog.xy(endingVelocityX, endingVelocityY)} " +
                                        "stillOwner=${cameraEpoch == flingCameraEpoch}"
                                )
                            }
                        }
                    } else {
                        panXAnimatable.updateBounds(flingMinX, flingMaxX)
                        panYAnimatable.updateBounds(hardMinPanY, headerHeightPx)
                    }
                } else {
                    cameraEpoch = nextPdfVerticalCameraEpoch(cameraEpoch)
                    PdfScrollTrace.d(
                        "g=$traceGestureId UP_NO_SCROLL duration=${gestureDurationMs}ms events=$gestureEventCount " +
                            "path=${PdfVerticalPerfLog.f(totalPanDistance)} net=${PdfVerticalPerfLog.xy(netGesturePan.x, netGesturePan.y)} " +
                            "mode=$gestureDisambiguationMode canceled=$gestureCanceledEventCount"
                    )
                    if (isInteracting) {
                        Timber.tag("PdfTouchDebug").v("VerticalReader: Interaction ended")
                        isInteracting = false
                    }
                    isDragging = false
                    PdfVerticalPerfLog.i(
                        "gesture-end duration=${gestureDurationMs}ms events=$gestureEventCount consumed=$gestureConsumedEventCount " +
                            "canceled=$gestureCanceledEventCount zoomEvents=$gestureZoomEventCount maxPanDelta=${PdfVerticalPerfLog.f(gestureMaxPanDelta)} " +
                            "totalPan=${PdfVerticalPerfLog.f(totalPanDistance)} mode=$gestureDisambiguationMode panLocked=false no-fling " +
                            "zoom=${PdfVerticalPerfLog.f(accumulatedZoom)} pan=${PdfVerticalPerfLog.xy(accumulatedPanX, accumulatedPanY)}"
                    )
                }
            }
        }
}
