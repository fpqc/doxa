package io.github.fpqc.doxa.pdf

import androidx.compose.ui.platform.ViewConfiguration
import kotlinx.coroutines.CoroutineScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import io.github.fpqc.doxa.shared.pdf.sharedPdfInkSamplesForChange
import io.github.fpqc.doxa.shared.pdf.sharedPdfInkEventTimeOrigin
import io.github.fpqc.doxa.shared.pdf.sharedPdfIsEraserOverride
import io.github.fpqc.doxa.shared.pdf.SHARED_PDF_INK_MIN_SAMPLE_DISTANCE_PX
import io.github.fpqc.doxa.shared.pdf.SharedPdfInkSample
import io.github.fpqc.doxa.shared.sharedPdfStylusBarrelPressed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber


/**
 * Grace period after a stroke ends before high-res tile rendering resumes.
 * Short enough that a genuinely finished stroke sharpens quickly; long enough
 * that a fast follow-up stroke starts while tiles are still frozen — without
 * it, the queued catch-up burst (up to 12 tiles per page through one pdfium
 * mutex, doubled in spread mode) steals the next stroke's frames, which reads
 * as first-stroke lag or dropped quick strokes.
 */
private const val PDF_TILE_STROKE_RESUME_DELAY_MS = 150L

@Composable
internal fun Modifier.pdfInkInput(
    pageIndex: Int,
    isVerticalScroll: Boolean,
    isEditMode: Boolean,
    drawingState: PdfDrawingState?,
    onDrawStart: (PdfPoint, Boolean) -> Unit,
    onDraw: (PdfPoint, Boolean) -> Unit,
    onDrawEnd: () -> Unit,
    selectedTool: InkType,
    isStylusOnlyMode: Boolean,
    stylusButtonHovering: Boolean,
    isHighlighterSnapEnabled: Boolean,
    viewConfiguration: ViewConfiguration,
    coroutineScope: CoroutineScope,
    motion: PdfPageMotion,
    stroke: PdfPageStroke,
    isScrolling: Boolean,
    screenToContentCoordinates: (Offset) -> Offset,
    raster: PdfPageRaster
): Modifier {
    val latestIsScrolling by rememberUpdatedState(isScrolling)
    val latestScreenToContentCoordinates by rememberUpdatedState(screenToContentCoordinates)
    val latestBitmapWidthPx by rememberUpdatedState(raster.actualBitmapWidthPx)
    val latestBitmapHeightPx by rememberUpdatedState(raster.actualBitmapHeightPx)
    // A page replacement invalidates the detector. Renders within that page keep the same owner.
    return this.pointerInput(
        raster,
        isEditMode,
        isVerticalScroll,
        selectedTool,
        isStylusOnlyMode,
        isHighlighterSnapEnabled
    ) {
        // Only gesture *identity* keys restart this detector. Everything
        // else a stroke can race with is read live (see
        // latestBitmapWidthPx / latestIsScrolling), because a restart
        // here would drop the tail of the stroke that was in flight.

        val ownsDrawingTool = pdfInkOwnsPageGesture(isEditMode, selectedTool) && !isVerticalScroll

        // Tracked outside awaitEachGesture so the teardown handler below
        // can cancel a stroke that never reached its up event.
        var strokeInFlight = false

        fun toPagePoint(screenOffset: Offset, timestamp: Long): PdfPoint? {
            val widthPx = latestBitmapWidthPx
            val heightPx = latestBitmapHeightPx
            if (widthPx <= 0 || heightPx <= 0) return null
            // Read the up-to-date state per sample, not when this
            // pointerInput block starts: after a zoom/pan the page is
            // drawn with the new camera while a captured lambda would
            // still map through the old one. The detector must not be
            // restarted here, or a stroke in flight loses its tail.
            val contentPos = latestScreenToContentCoordinates(screenOffset)
            return PdfPoint(
                x = (contentPos.x / widthPx).coerceIn(0f, 1f),
                y = (contentPos.y / heightPx).coerceIn(0f, 1f),
                timestamp = timestamp
            )
        }

        try {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)

                if (!ownsDrawingTool) {
                    return@awaitEachGesture
                }

                // A pan owns the touch while it is scrolling, and there
                // is no bitmap to normalise against until the page has
                // rendered one.
                if (latestIsScrolling) {
                    return@awaitEachGesture
                }
                if (latestBitmapWidthPx <= 0 || latestBitmapHeightPx <= 0) {
                    return@awaitEachGesture
                }

                Timber.tag("PointerTypeDebug").d("Page $pageIndex: Input Type detected: ${down.type}")

                if (isStylusOnlyMode && down.type == PointerType.Touch) {
                    return@awaitEachGesture
                }

                // Any gesture that can become a stroke freezes high-res
                // tile rendering until the gesture resolves (see
                // shouldPauseHighResTileRendering). Clearing in finally
                // covers every exit path: up, cancel, multi-touch bail.
                stroke.resumeStrokeTiles?.cancel()
                stroke.isDrawingStroke = true

                val buttons = currentEvent.buttons
                Timber.tag("StylusDebug").d(
                    "Page $pageIndex | Type: ${down.type} | isPrimary: ${buttons.isPrimaryPressed} | isSecondary: ${buttons.isSecondaryPressed} | isTertiary: ${buttons.isTertiaryPressed} | buttonsString: $buttons"
                )

                var isEraserOverride = sharedPdfIsEraserOverride(
                    pointerType = down.type,
                    stylusButtonPressed = buttons.isSecondaryPressed ||
                        buttons.isPrimaryPressed ||
                        stylusButtonHovering
                )
                motion.isStylusEraserOverride = isEraserOverride

                val dragPointerId = down.id
                val startPos = down.position
                var dragStarted = false
                val slopPendingSamples = PdfStrokeStart(
                    startPos, viewConfiguration.touchSlop, down.type
                )
                var lastEmittedPosition: Offset? = down.position
                val eventTimeOrigin = sharedPdfInkEventTimeOrigin(
                    epochMillis = System.currentTimeMillis(),
                    uptimeMillis = down.uptimeMillis
                )

                fun feedSample(sample: SharedPdfInkSample) {
                    if (selectedTool == InkType.ERASER || isEraserOverride) {
                        motion.eraserPosition = sample.position
                    }
                    if (!strokeInFlight) return
                    val point = toPagePoint(
                        sample.position,
                        eventTimeOrigin + sample.eventTimeMillis
                    ) ?: return
                    onDraw(point, isEraserOverride)
                }

                if (selectedTool == InkType.ERASER || isEraserOverride) {
                    motion.eraserPosition = down.position
                }

                while (true) {
                    val event = awaitPointerEvent()

                    // A scroll that started mid-stroke means the gesture
                    // became a pan; the partial ink is not a stroke the
                    // reader should keep.
                    if (latestIsScrolling) {
                        if (dragStarted) {
                            drawingState?.onDrawCancel()
                            strokeInFlight = false
                        }
                        stroke.isDrawingStroke = false
                        motion.eraserPosition = null
                        motion.isStylusEraserOverride = false
                        return@awaitEachGesture
                    }

                    if (event.changes.size > 1) {
                        if (dragStarted) {
                            drawingState?.onDrawCancel()
                        }
                        strokeInFlight = false
                        motion.eraserPosition = null
                        motion.isStylusEraserOverride = false
                        stroke.isDrawingStroke = false
                        return@awaitEachGesture
                    }

                    val change = event.changes.firstOrNull {
                        it.id == dragPointerId
                    }
                    if (change == null) {
                        strokeInFlight = false
                        stroke.isDrawingStroke = false
                        return@awaitEachGesture
                    }

                    val finished = change.changedToUp()
                    if (!change.pressed && !finished) {
                        if (strokeInFlight) drawingState?.onDrawCancel()
                        strokeInFlight = false
                        stroke.isDrawingStroke = false
                        motion.eraserPosition = null
                        motion.isStylusEraserOverride = false
                        return@awaitEachGesture
                    }

                    // The barrel
                    // button is re-read every event, so pressing it
                    // mid-stroke switches to the eraser instead of
                    // waiting for the next stroke.
                    if (!isEraserOverride && down.type == PointerType.Stylus &&
                        sharedPdfStylusBarrelPressed(event)
                    ) {
                        isEraserOverride = true
                        motion.isStylusEraserOverride = true
                    }

                    // A single change can carry a whole batch of
                    // coalesced samples; only the last one is in
                    // `position`. Feed all of them, or the curve between
                    // two of them is drawn as a chord.
                    val samples = sharedPdfInkSamplesForChange(
                        historical = change.historical.map {
                            SharedPdfInkSample(it.position, it.uptimeMillis)
                        },
                        current = SharedPdfInkSample(
                            change.position,
                            change.uptimeMillis
                        ),
                        lastEmittedPosition = lastEmittedPosition,
                        minDistancePx = SHARED_PDF_INK_MIN_SAMPLE_DISTANCE_PX
                    )
                    // Up may carry the only movement in a short mark.
                    // Advance even below slop to avoid replaying duplicates.
                    if (samples.isNotEmpty()) lastEmittedPosition = samples.last().position
                    if (!dragStarted) {
                        if (!slopPendingSamples.ready(samples, finished)) continue
                        dragStarted = true
                        val startPoint = toPagePoint(
                            startPos,
                            eventTimeOrigin + down.uptimeMillis
                        )
                        if (startPoint == null) {
                            strokeInFlight = false
                            stroke.isDrawingStroke = false
                            return@awaitEachGesture
                        }
                        onDrawStart(startPoint, isEraserOverride)
                        strokeInFlight = true
                        slopPendingSamples.drain(::feedSample)
                    } else {
                        samples.forEach { feedSample(it) }
                    }
                    change.consume()
                    if (finished) {
                        onDrawEnd()
                        strokeInFlight = false
                        motion.eraserPosition = null
                        motion.isStylusEraserOverride = false
                        // Resume tile rendering only after the post-stroke
                        // commit (persist/undo push in onDrawEnd callers)
                        // has been composed through. Resuming immediately
                        // lets the queued zoomed-tile catch-up burst — 12
                        // tiles per page through one pdfium mutex, doubled
                        // in spread mode — steal the next stroke's frames,
                        // which read as first-stroke lag or dropped quick
                        // strokes between fast separate strokes.
                        stroke.isDrawingStroke = true
                        stroke.resumeStrokeTiles = coroutineScope.launch {
                            delay(PDF_TILE_STROKE_RESUME_DELAY_MS)
                            stroke.isDrawingStroke = false
                        }
                        return@awaitEachGesture
                    }

                }
            }
        } finally {
            // Gesture detector torn down (key change / disposal). Tile
            // rendering must never stay frozen across detector restarts,
            // and a stroke that never reached its up event must not stay
            // open in the shared drawing state.
            if (strokeInFlight) {
                drawingState?.onDrawCancel()
                strokeInFlight = false
            }
            stroke.isDrawingStroke = false
            motion.eraserPosition = null
            motion.isStylusEraserOverride = false
        }
    }
}
