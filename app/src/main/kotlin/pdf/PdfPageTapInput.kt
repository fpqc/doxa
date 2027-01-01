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
    onLinkClicked: (String) -> Unit,
    onInternalLinkClicked: (Int) -> Unit,
    isZoomEnabled: Boolean,
    isVerticalScroll: Boolean,
    doubleTapReaderCoordinates: (() -> LayoutCoordinates?)?,
    isEditMode: Boolean,
    selectedTool: InkType,
    isScrollLocked: Boolean,
    isStylusOnlyMode: Boolean,
    onNoteRequested: (String?) -> Unit,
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
    centeringOffsetXState: State<Float>,
    centeringOffsetYState: State<Float>,
    words: PdfPageWordSelection,
    inputScale: Float,
    screenToContentCoordinates: (Offset) -> Offset,
    bubbles: PdfPageBubbles,
    isBubbleZoomModeActive: Boolean,
    bubbleTapSlopPx: Float,
    pageLinks: List<PageLink>,
    userHighlightScreenRects: List<Pair<PdfUserHighlight, List<Rect>>>,
    marks: PdfPageMarks
): Modifier {
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    val currentOnRichTextTap by rememberUpdatedState(onRichTextTap)
    val currentOnPreSingleTap by rememberUpdatedState(onPreSingleTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val dispatch = rememberPdfTapDispatch(
        raster, words, onInternalLinkClicked, onLinkClicked, onNoteRequested, onSingleTap
    )
    val latestReaderCoordinates by rememberUpdatedState(doubleTapReaderCoordinates)
    val currentOnScaleChanged by rememberUpdatedState(onScaleChanged)
    val centeringOffsetX by centeringOffsetXState
    val centeringOffsetY by centeringOffsetYState
    val latestInputScale by rememberUpdatedState(inputScale)
    val latestScreenToContentCoordinates by rememberUpdatedState(screenToContentCoordinates)
    val currentBubbleZoomModeActive by rememberUpdatedState(isBubbleZoomModeActive)
    // A page replacement invalidates the detector. Renders within that page keep the same owner.
    return this.pointerInput(
        raster,
        raster.actualBitmapWidthPx,
        raster.actualBitmapHeightPx,
        words.customMenuState,
        pageLinks,
        centeringOffsetX,
        centeringOffsetY,
        isZoomEnabled,
        isVerticalScroll,
        isEditMode,
        selectedTool,
        isStylusOnlyMode,
        userHighlightScreenRects,
        bubbleTapSlopPx,
        isScrollLocked
    ) {
        val isTapDetectionAllowed = !isEditMode ||
                selectedTool == InkType.TEXT ||
                isStylusOnlyMode

        if (!isTapDetectionAllowed) {
            Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                "page.detector.disabled page=$pageIndex vertical=$isVerticalScroll edit=$isEditMode " +
                    "tool=$selectedTool stylusOnly=$isStylusOnlyMode"
            )
            pdfSplitZoomDiag(
                "page.detectorDisabled page=$pageIndex vertical=$isVerticalScroll " +
                    "edit=$isEditMode tool=$selectedTool stylusOnly=$isStylusOnlyMode"
            )
            return@pointerInput
        }

        val distance = with(density) { PDF_ONE_HAND_ZOOM_DRAG_DISTANCE_FOR_DOUBLE_DP.dp.toPx() }
        var startScale = 1f
        var startOffset = Offset.Zero
        fun canZoomPage() = isZoomEnabled && !isVerticalScroll && !isScrollLocked && raster.actualBitmapWidthPx > 0

        detectPdfTapAndOneHandZoomGestures(
            viewConfiguration = viewConfiguration,
            canStartOneHandZoom = { canZoomPage() },
            canHandleQuickDoubleTap = { canZoomPage() || (isVerticalScroll && currentOnDoubleTap != null) },
            consumeSingleTap = true,
            onTap = tap@{ offset ->
                if (selectionDismissal.dismiss() || currentOnPreSingleTap?.invoke(offset) == true) return@tap
                val point = latestScreenToContentCoordinates(offset)
                val width = raster.actualBitmapWidthPx.toFloat()
                val height = raster.actualBitmapHeightPx.toFloat()
                if (point.x !in 0f..width || point.y !in 0f..height) {
                    currentOnSingleTap(offset)
                    return@tap
                }
                if (currentOnRichTextTap?.invoke(pageIndex, point.x, point.y, width, height) == true) return@tap
                if (currentBubbleZoomModeActive && bubbles.consumeTap(point, bubbleTapSlopPx)) return@tap

                coroutineScope.launch {
                    val native = pdfDocumentItem.lookupPdfNativeTap(
                        pdfPageIndex, raster.actualBitmapWidthPx, raster.actualBitmapHeightPx,
                        raster.currentPageRotation, point,
                    )
                    val hit = resolvePdfTapHit(
                        point = point,
                        native = native,
                        annotations = marks.standardAnnotScreenRects,
                        highlights = userHighlightScreenRects,
                        links = pageLinks,
                        annotationTolerance = with(density) { 24.dp.toPx() } / latestInputScale,
                        highlightTolerance = with(density) { 16.dp.toPx() } / latestInputScale,
                    )
                    dispatch(hit, offset)
                }
            },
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
            onOneHandZoomEnd = {
                try {
                    if (camera.scale > 1f && camera.scale < 1.05f) {
                        camera.scale = 1f
                        camera.offset = Offset.Zero
                        currentOnScaleChanged(1f)
                    }
                } finally {
                    motion.isPaginationPageGestureActive = false
                    camera.isOneHandZooming = false
                }
            }
        )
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
