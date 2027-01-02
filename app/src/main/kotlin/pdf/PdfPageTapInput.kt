package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.State
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.ViewConfiguration
import kotlinx.coroutines.CoroutineScope
import android.graphics.Rect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import timber.log.Timber

@Composable
internal fun Modifier.pdfTapInput(
    pageIndex: Int,
    onScaleChanged: (Float) -> Unit,
    selectionDismissal: PdfSelectionDismissal,
    actions: PdfPageActions,
    isZoomEnabled: Boolean,
    isVerticalScroll: Boolean,
    doubleTapReaderCoordinates: (() -> LayoutCoordinates?)?,
    ink: PdfPageInk,
    isScrollLocked: Boolean,
    pdfDocumentItem: ReaderDocument,
    raster: PdfPageRaster,
    density: Density,
    viewConfiguration: ViewConfiguration,
    coroutineScope: CoroutineScope,
    motion: PdfPageMotion,
    camera: PdfPageCamera,
    onSingleTap: (Offset?) -> Unit,
    onRichTextTap: ((pageIndex: Int, xInBitmapPx: Float, yInBitmapPx: Float, bitmapWidthPx: Float, bitmapHeightPx: Float) -> Boolean)?,
    onPreSingleTap: ((Offset) -> Boolean)?,
    onDoubleTap: ((Offset) -> Unit)?,
    pdfPageIndex: Int?,
    geometry: PdfPageGeometry,
    words: PdfPageWordSelection,
    bubbles: PdfPageBubbles,
    isBubbleZoomModeActive: Boolean,
    bubbleTapSlopPx: Float,
    marks: PdfPageMarks
): Modifier {
    val tap by rememberUpdatedState(pageTapHandler(
        pageIndex, raster, words, actions, selectionDismissal, onSingleTap, onRichTextTap, onPreSingleTap,
        geometry, bubbles, isBubbleZoomModeActive, bubbleTapSlopPx, coroutineScope, pdfDocumentItem, pdfPageIndex, marks, density,
    ))
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val latestReaderCoordinates by rememberUpdatedState(doubleTapReaderCoordinates)
    val currentOnScaleChanged by rememberUpdatedState(onScaleChanged)
    if (ink.isEditMode && ink.selectedTool != InkType.TEXT && !ink.isStylusOnlyMode) return this
    return pointerInput(
        raster, raster.actualBitmapWidthPx, raster.actualBitmapHeightPx, words.customMenuState,
        marks.pageLinks, geometry.centeringOffsetXState.value, geometry.centeringOffsetYState.value,
        isZoomEnabled, isVerticalScroll, ink.isEditMode, ink.selectedTool, ink.isStylusOnlyMode,
        marks.userHighlightScreenRects, bubbleTapSlopPx, isScrollLocked, pageIndex, pdfPageIndex,
    ) {
        val distance = with(density) { PDF_ONE_HAND_ZOOM_DRAG_DISTANCE_FOR_DOUBLE_DP.dp.toPx() }
        var startScale = 1f
        var startOffset = Offset.Zero
        fun canZoomPage() = isZoomEnabled && !isVerticalScroll && !isScrollLocked && raster.actualBitmapWidthPx > 0

        detectPdfTapAndOneHandZoomGestures(
            viewConfiguration = viewConfiguration,
            canStartOneHandZoom = { canZoomPage() },
            canHandleQuickDoubleTap = { canZoomPage() || (isVerticalScroll && currentOnDoubleTap != null) },
            consumeSingleTap = true,
            onTap = { tap(it) },
            onQuickDoubleTap = { offset ->
                if (canZoomPage()) {
                    coroutineScope.launch {
                        camera.zoomAtTap(motion, raster, size, offset) { currentOnScaleChanged(it) }
                    }
                } else if (isVerticalScroll) {
                    currentOnDoubleTap?.invoke(motion.readerPivot(latestReaderCoordinates?.invoke(), offset))
                }
            },
            // Only paginated pages can enter this detector's hold path. Vertical
            // drag zoom belongs to the gesture detector on the whole reader.
            onOneHandZoomHoldStart = {
                camera.isOneHandZooming = true
                motion.cancelFling()
                startScale = camera.scale
                startOffset = camera.offset
            },
            onOneHandZoom = { _, drag ->
                motion.isPaginationPageGestureActive = true
                camera.dragZoom(raster, size, startScale, startOffset, drag, distance)
                currentOnScaleChanged(camera.scale)
            },
            onOneHandZoomEnd = { camera.finishPageZoom(motion, currentOnScaleChanged) },
        )
    }
}

private fun PdfPageCamera.finishPageZoom(motion: PdfPageMotion, currentOnScaleChanged: (Float) -> Unit) {
    try {
        if (scale > 1f && scale < 1.05f) {
            scale = 1f
            offset = Offset.Zero
            currentOnScaleChanged(1f)
        }
    } finally {
        motion.isPaginationPageGestureActive = false
        isOneHandZooming = false
    }
}

@Composable
private fun pageTapHandler(
    pageIndex: Int, raster: PdfPageRaster, words: PdfPageWordSelection, actions: PdfPageActions,
    selectionDismissal: PdfSelectionDismissal,
    onSingleTap: (Offset?) -> Unit,
    onRichTextTap: ((pageIndex: Int, xInBitmapPx: Float, yInBitmapPx: Float, bitmapWidthPx: Float, bitmapHeightPx: Float) -> Boolean)?,
    onPreSingleTap: ((Offset) -> Boolean)?,
    geometry: PdfPageGeometry, bubbles: PdfPageBubbles, isBubbleZoomModeActive: Boolean, bubbleTapSlopPx: Float,
    coroutineScope: CoroutineScope, pdfDocumentItem: ReaderDocument, pdfPageIndex: Int?, marks: PdfPageMarks, density: Density,
): (Offset) -> Unit {
    val dispatch = rememberPdfTapDispatch(
        raster, words, actions.onInternalLinkClicked, actions.onLinkClicked, actions.onNoteRequested, onSingleTap,
    )
    return tap@{ offset ->
        if (selectionDismissal.dismiss() || onPreSingleTap?.invoke(offset) == true) return@tap
        val point = geometry.screenToContent(offset)
        val width = raster.actualBitmapWidthPx.toFloat()
        val height = raster.actualBitmapHeightPx.toFloat()
        if (point.x !in 0f..width || point.y !in 0f..height) {
            onSingleTap(offset)
            return@tap
        }
        if (onRichTextTap?.invoke(pageIndex, point.x, point.y, width, height) == true) return@tap
        if (isBubbleZoomModeActive && bubbles.consumeTap(point, bubbleTapSlopPx)) return@tap

        coroutineScope.launch {
            val native = pdfDocumentItem.lookupPdfNativeTap(
                pdfPageIndex, raster.actualBitmapWidthPx, raster.actualBitmapHeightPx,
                raster.currentPageRotation, point,
            )
            val hit = resolvePdfTapHit(
                point = point,
                native = native,
                annotations = marks.standardAnnotScreenRects,
                highlights = marks.userHighlightScreenRects,
                links = marks.pageLinks,
                annotationTolerance = with(density) { 24.dp.toPx() } / geometry.inputScale,
                highlightTolerance = with(density) { 16.dp.toPx() } / geometry.inputScale,
            )
            dispatch(hit, offset)
        }
    }
}

private fun PdfPageBubbles.consumeTap(point: Offset, hitSlop: Float): Boolean {
    if (detectedBubbles.isEmpty()) return false
    val hit = detectedBubbles.indexOfFirst {
        isTapInsideBubble(bubble = it, tapX = point.x, tapY = point.y, hitSlopPx = hitSlop)
    }
    if (hit == -1 && expandedBubbleIndex == -1) return false
    expandedBubbleIndex = if (hit == expandedBubbleIndex) -1 else hit
    return true
}

// Lookup may suspend across a recomposition. The page and selection belong
// to the raster scope, but the host actions must be read at dispatch time.
@Composable
internal fun rememberPdfTapDispatch(
    raster: PdfPageRaster,
    words: PdfPageWordSelection,
    onInternalLinkClicked: (Int) -> Unit,
    onLinkClicked: (String) -> Unit,
    onNoteRequested: (String?) -> Unit,
    onSingleTap: (Offset?) -> Unit
): (PdfTapHit, Offset) -> Unit {
    val destination by rememberUpdatedState(onInternalLinkClicked)
    val url by rememberUpdatedState(onLinkClicked)
    val note by rememberUpdatedState(onNoteRequested)
    val background by rememberUpdatedState(onSingleTap)
    return { hit, tapOffset ->
        when (hit) {
            is PdfTapHit.Destination -> destination(hit.page)
            is PdfTapHit.Url -> url(hit.value)
            PdfTapHit.Refresh -> {
                raster.tiles = emptyList()
                raster.bitmapState = null
                raster.isLoadingPage = true
                raster.currentRenderedPageId = "ACTION_${System.currentTimeMillis()}"
            }
            is PdfTapHit.Comment -> words.customMenuState = CustomPdfMenuState(
                selectedText = hit.annotation.contents ?: "No comment",
                anchorRect = hit.anchor,
                charRange = -1 to -1,
                isComment = true,
                author = hit.annotation.author,
                annotation = hit.annotation,
            )
            is PdfTapHit.Note -> note(hit.id)
            PdfTapHit.Consumed -> Unit
            PdfTapHit.Background -> background(tapOffset)
        }
    }
}
