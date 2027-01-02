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
import androidx.compose.ui.input.pointer.pointerInput
import io.github.fpqc.doxa.shared.pdf.sharedPdfInkSamplesForChange
import io.github.fpqc.doxa.shared.pdf.sharedPdfInkEventTimeOrigin
import io.github.fpqc.doxa.shared.pdf.sharedPdfIsEraserOverride
import io.github.fpqc.doxa.shared.pdf.SHARED_PDF_INK_MIN_SAMPLE_DISTANCE_PX
import io.github.fpqc.doxa.shared.pdf.SharedPdfInkSample
import io.github.fpqc.doxa.shared.sharedPdfStylusBarrelPressed
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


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
    val hovering by rememberUpdatedState(stylusButtonHovering)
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
        if (!ownsDrawingTool) return@pointerInput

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
                if (latestIsScrolling || latestBitmapWidthPx <= 0 || latestBitmapHeightPx <= 0) return@awaitEachGesture
                if (isStylusOnlyMode && down.type == PointerType.Touch) return@awaitEachGesture
                stroke.resumeStrokeTiles?.cancel()
                stroke.isDrawingStroke = true
                var completed = false
                try {
                    completed = drawPageStroke(
                        down, hovering, selectedTool, viewConfiguration.touchSlop, motion, drawingState,
                        ::toPagePoint, { latestIsScrolling }, onDrawStart, onDraw, onDrawEnd,
                    )
                    if (completed) {
                        // Keep tiles frozen briefly between strokes, including a quick second stroke.
                        stroke.resumeStrokeTiles = coroutineScope.launch {
                            delay(PDF_TILE_STROKE_RESUME_DELAY_MS)
                            stroke.isDrawingStroke = false
                        }
                    }
                } finally {
                    if (!completed) stroke.isDrawingStroke = false
                    motion.eraserPosition = null
                    motion.isStylusEraserOverride = false
                }
            }
        } finally {
            stroke.resumeStrokeTiles?.cancel()
            stroke.isDrawingStroke = false
        }
    }
}

private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.drawPageStroke(
    down: androidx.compose.ui.input.pointer.PointerInputChange,
    stylusButtonHovering: Boolean, selectedTool: InkType, touchSlop: Float,
    motion: PdfPageMotion, drawingState: PdfDrawingState?,
    toPagePoint: (Offset, Long) -> PdfPoint?, scrolling: () -> Boolean,
    onDrawStart: (PdfPoint, Boolean) -> Unit, onDraw: (PdfPoint, Boolean) -> Unit, onDrawEnd: () -> Unit,
): Boolean {
    val buttons = currentEvent.buttons
    var isEraserOverride = sharedPdfIsEraserOverride(
        pointerType = down.type,
        stylusButtonPressed = buttons.isSecondaryPressed ||
            buttons.isPrimaryPressed ||
            stylusButtonHovering
    )
    motion.isStylusEraserOverride = isEraserOverride

    val dragPointerId = down.id
    val startPos = down.position
    val slopPendingSamples = PdfStrokeStart(startPos, touchSlop, down.type)
    var strokeInFlight = false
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

    try {
        while (true) {
            val event = awaitPointerEvent()
            if (scrolling() || event.changes.size > 1) return false
            val change = event.changes.firstOrNull { it.id == dragPointerId } ?: return false
            val finished = change.changedToUp()
            if (!change.pressed && !finished) return false

            if (!isEraserOverride && down.type == PointerType.Stylus &&
                sharedPdfStylusBarrelPressed(event)
            ) {
                isEraserOverride = true
                motion.isStylusEraserOverride = true
            }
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
            if (!strokeInFlight) {
                if (!slopPendingSamples.ready(samples, finished)) continue
                val start = toPagePoint(startPos, eventTimeOrigin + down.uptimeMillis) ?: return false
                onDrawStart(start, isEraserOverride)
                strokeInFlight = true
                slopPendingSamples.drain(::feedSample)
            } else {
                samples.forEach { feedSample(it) }
            }
            change.consume()
            if (finished) {
                onDrawEnd()
                strokeInFlight = false
                return true
            }
        }
    } finally {
        // A missing pointer, consumed up, second finger or detector restart must discard partial ink.
        if (strokeInFlight) {
            drawingState?.onDrawCancel()
        }
    }
}
