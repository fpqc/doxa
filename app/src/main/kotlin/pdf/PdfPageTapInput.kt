package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.State
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.ViewConfiguration
import kotlinx.coroutines.CoroutineScope
import io.github.fpqc.doxa.shared.pdf.PDF_MAX_ZOOM_SCALE
import io.github.fpqc.doxa.shared.pdf.pdfDoubleTapTargetScale
import android.graphics.Rect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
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
    onDoubleTapDragZoomStart: ((Offset) -> Unit)?,
    onDoubleTapDragZoom: ((Offset, Float) -> Unit)?,
    onDoubleTapDragZoomEnd: (() -> Unit)?,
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
    val currentOnDoubleTapDragZoomStart by rememberUpdatedState(onDoubleTapDragZoomStart)
    val currentOnDoubleTapDragZoom by rememberUpdatedState(onDoubleTapDragZoom)
    val currentOnDoubleTapDragZoomEnd by rememberUpdatedState(onDoubleTapDragZoomEnd)
    val latestScale by rememberUpdatedState(camera.scale)
    val latestOffset by rememberUpdatedState(camera.offset)
    val centeringOffsetX by centeringOffsetXState
    val centeringOffsetY by centeringOffsetYState
    val latestInputScale by rememberUpdatedState(inputScale)
    val latestScreenToContentCoordinates by rememberUpdatedState(screenToContentCoordinates)
    val currentDetectedBubbles by rememberUpdatedState(bubbles.detectedBubbles)
    val currentExpandedBubbleIndex by rememberUpdatedState(bubbles.expandedBubbleIndex)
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

        val oneHandZoomDistancePx = with(density) {
            PDF_ONE_HAND_ZOOM_DRAG_DISTANCE_FOR_DOUBLE_DP.dp.toPx()
        }
        var oneHandZoomStartScale = 1f
        var oneHandZoomStartOffset = Offset.Zero

        fun canZoomByDoubleTap(): Boolean {
            return (isZoomEnabled && !isVerticalScroll && !isScrollLocked && raster.actualBitmapWidthPx > 0) ||
                (isVerticalScroll && currentOnDoubleTap != null)
        }

        Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
            "page.detector.enabled page=$pageIndex vertical=$isVerticalScroll zoomEnabled=$isZoomEnabled " +
                "scrollLocked=$isScrollLocked bitmap=${raster.actualBitmapWidthPx}x${raster.actualBitmapHeightPx} " +
                "scale=$latestScale offset=$latestOffset hasDoubleTap=${currentOnDoubleTap != null} " +
                "hasDragZoom=${currentOnDoubleTapDragZoom != null}"
        )
        pdfSplitZoomDiag(
            "page.detectorEnabled page=$pageIndex vertical=$isVerticalScroll " +
                "zoomEnabled=$isZoomEnabled scrollLocked=$isScrollLocked " +
                "bitmap=${raster.actualBitmapWidthPx}x${raster.actualBitmapHeightPx} scale=${latestScale.diagF()} " +
                "hasDoubleTap=${currentOnDoubleTap != null}"
        )

        detectPdfTapAndOneHandZoomGestures(
            viewConfiguration = viewConfiguration,
            canStartOneHandZoom = {
                isZoomEnabled && !isVerticalScroll && !isScrollLocked && raster.actualBitmapWidthPx > 0
            },
            canHandleQuickDoubleTap = { canZoomByDoubleTap() },
            consumeSingleTap = true,
            onTap = tapDetector@{ tapOffset ->
                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                    "page.onTap page=$pageIndex vertical=$isVerticalScroll offset=$tapOffset"
                )
                if (selectionDismissal.dismiss()) return@tapDetector
                if (currentOnPreSingleTap?.invoke(tapOffset) == true) {
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                        "page.onTap.preSingleTapConsumed page=$pageIndex vertical=$isVerticalScroll"
                    )
                    return@tapDetector
                }

                val tapInContentCoords = latestScreenToContentCoordinates(tapOffset)
                val tapXInBitmap = tapInContentCoords.x
                val tapYInBitmap = tapInContentCoords.y
                val isWithinContentBounds =
                    tapXInBitmap in 0f..raster.actualBitmapWidthPx.toFloat() &&
                        tapYInBitmap in 0f..raster.actualBitmapHeightPx.toFloat()

                if (!isWithinContentBounds) {
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                        "page.onTap.outsideContent page=$pageIndex vertical=$isVerticalScroll " +
                            "bitmapTap=(${tapXInBitmap.toInt()},${tapYInBitmap.toInt()})"
                    )
                    currentOnSingleTap(tapOffset)
                    return@tapDetector
                }

                Timber.tag("BubbleZoom").d("Tap inside bounds. modeActive=$currentBubbleZoomModeActive, detectedBubbles=${currentDetectedBubbles.size}, tapPos=($tapXInBitmap, $tapYInBitmap)")

                if (currentOnRichTextTap?.invoke(
                        pageIndex,
                        tapXInBitmap,
                        tapYInBitmap,
                        raster.actualBitmapWidthPx.toFloat(),
                        raster.actualBitmapHeightPx.toFloat()
                    ) == true
                ) {
                    return@tapDetector
                }

                if (currentBubbleZoomModeActive && currentDetectedBubbles.isNotEmpty()) {
                    val tappedBubbleIndex = currentDetectedBubbles.indexOfFirst { bubble ->
                        isTapInsideBubble(
                            bubble = bubble,
                            tapX = tapXInBitmap,
                            tapY = tapYInBitmap,
                            hitSlopPx = bubbleTapSlopPx
                        )
                    }

                    Timber.tag("BubbleZoom").d("Tapped bubble index: $tappedBubbleIndex (expandedIndex=$currentExpandedBubbleIndex)")

                    if (tappedBubbleIndex != -1) {
                        bubbles.expandedBubbleIndex = if (currentExpandedBubbleIndex == tappedBubbleIndex) {
                            -1
                        } else {
                            tappedBubbleIndex
                        }
                        return@tapDetector
                    } else if (currentExpandedBubbleIndex != -1) {
                        bubbles.expandedBubbleIndex = -1
                        return@tapDetector
                    }
                }

                coroutineScope.launch {
                    val native = pdfDocumentItem.lookupPdfNativeTap(
                        pdfPageIndex, raster.actualBitmapWidthPx, raster.actualBitmapHeightPx,
                        raster.currentPageRotation, tapInContentCoords,
                    )
                    val hit = resolvePdfTapHit(
                        point = tapInContentCoords,
                        native = native,
                        annotations = marks.standardAnnotScreenRects,
                        highlights = userHighlightScreenRects,
                        links = pageLinks,
                        annotationTolerance = with(density) { 24.dp.toPx() } / latestInputScale,
                        highlightTolerance = with(density) { 16.dp.toPx() } / latestInputScale,
                    )
                    when (hit) {
                        is PdfTapHit.Destination -> onInternalLinkClicked(hit.page)
                        is PdfTapHit.Url -> onLinkClicked(hit.value)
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
                        is PdfTapHit.Note -> onNoteRequested(hit.id)
                        PdfTapHit.Consumed -> Unit
                        PdfTapHit.Background -> currentOnSingleTap(tapOffset)
                    }
                }
            },
            onQuickDoubleTap = quickDoubleTap@{ tapOffset ->
            pdfZoomDiagnostic(
                "page=$pageIndex quickDoubleTap received vertical=$isVerticalScroll " +
                    "local=$tapOffset canZoom=${canZoomByDoubleTap()} scale=$latestScale"
            )
            pdfSplitZoomDiag(
                "page.quickDoubleTapReceived page=$pageIndex vertical=$isVerticalScroll " +
                    "scale=${latestScale.diagF()} offset=$tapOffset"
            )
            if (!canZoomByDoubleTap()) {
                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                    "page.quickDoubleTap.blocked page=$pageIndex vertical=$isVerticalScroll " +
                        "zoomEnabled=$isZoomEnabled scrollLocked=$isScrollLocked bitmapWidth=${raster.actualBitmapWidthPx}"
                )
                pdfSplitZoomDiag(
                    "page.quickDoubleTapBlocked page=$pageIndex vertical=$isVerticalScroll " +
                        "zoomEnabled=$isZoomEnabled scrollLocked=$isScrollLocked " +
                        "bitmapWidth=${raster.actualBitmapWidthPx} hasDoubleTap=${currentOnDoubleTap != null}"
                )
                return@quickDoubleTap
            }
            Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                "page.quickDoubleTap page=$pageIndex vertical=$isVerticalScroll offset=$tapOffset " +
                    "scale=$latestScale"
            )
            if (isZoomEnabled && !isVerticalScroll && !isScrollLocked) {
                if (raster.actualBitmapWidthPx == 0) return@quickDoubleTap
                coroutineScope.launch {
                    val startScale = latestScale
                    val targetScale = pdfDoubleTapTargetScale(startScale)

                    val startOffset = latestOffset
                    val viewportSize = Size(size.width.toFloat(), size.height.toFloat())
                    val contentSize = Size(
                        raster.actualBitmapWidthPx.toFloat(),
                        raster.actualBitmapHeightPx.toFloat()
                    )
                    val targetOffset = if (targetScale <= 1.1f) {
                        Offset.Zero
                    } else {
                        centeredPdfCameraOffsetForScaleChange(
                            previousScale = startScale,
                            nextScale = targetScale,
                            previousOffset = startOffset,
                            pivot = tapOffset,
                            viewportSize = viewportSize,
                            contentSize = contentSize
                        )
                    }

                    try {
                        motion.isTransforming = true
                        Animatable(0f).animateTo(
                            1f, animationSpec = tween(
                                durationMillis = 300
                            )
                        ) {
                            val progress = value
                            camera.scale = androidx.compose.ui.util.lerp(
                                startScale, targetScale, progress
                            )
                            camera.offset = androidx.compose.ui.geometry.lerp(
                                startOffset, targetOffset, progress
                            )
                            onScaleChanged(camera.scale)
                        }
                        if (camera.scale <= 1.05f) {
                            camera.scale = 1f
                            camera.offset = Offset.Zero
                            onScaleChanged(camera.scale)
                        }
                    } finally {
                        motion.isTransforming = false
                    }
                }
            } else if (isVerticalScroll && currentOnDoubleTap != null) {
                // The vertical camera is expressed in reader-root coordinates, while this
                // recognizer receives a point local to an individual page. `localToRoot`
                // maps to the window root, which in split view also contains the split
                // toolbar and the other pane; converting through the reader's own
                // coordinates keeps the pivot inside the pane that owns the camera.
                val readerOffset = doubleTapReaderCoordinates
                    ?.invoke()
                    ?.takeIf { it.isAttached }
                    ?.let { readerCoords ->
                        motion.layoutCoordinates?.let { pageCoords ->
                            readerCoords.localPositionOf(pageCoords, tapOffset)
                        }
                    }
                    ?: motion.layoutCoordinates?.localToRoot(tapOffset)
                    ?: tapOffset
                pdfZoomDiagnostic(
                    "page=$pageIndex verticalDoubleTap forward local=$tapOffset root=$readerOffset " +
                        "hasCoordinates=${motion.layoutCoordinates != null} hasReaderCoords=${doubleTapReaderCoordinates?.invoke() != null}"
                )
                currentOnDoubleTap!!(readerOffset)
            }
        },
            onOneHandZoomHoldStart = { _ ->
                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                    "page.oneHandHoldStart page=$pageIndex vertical=$isVerticalScroll " +
                        "scale=$latestScale offset=$latestOffset scrollLocked=$isScrollLocked"
                )
                camera.isOneHandZooming = true
                if (isZoomEnabled && !isVerticalScroll && !isScrollLocked && raster.actualBitmapWidthPx > 0) {
                    motion.paginationPanFlingJob?.cancel()
                    motion.paginationPanFlingJob = null
                    oneHandZoomStartScale = latestScale
                    oneHandZoomStartOffset = latestOffset
                } else if (isVerticalScroll && !isScrollLocked) {
                    currentOnDoubleTapDragZoomStart?.invoke(Offset(size.width / 2f, size.height / 2f))
                }
            },
            onOneHandZoom = { _, totalDragY ->
                if (isZoomEnabled && !isVerticalScroll && !isScrollLocked && raster.actualBitmapWidthPx > 0) {
                    motion.isPaginationPageGestureActive = true
                    val pivot = Offset(size.width / 2f, size.height / 2f)
                    val newScale = pdfOneHandZoomScale(
                        startScale = oneHandZoomStartScale,
                        totalDragY = totalDragY,
                        dragDistanceForDoublePx = oneHandZoomDistancePx,
                        minScale = 1f,
                        maxScale = PDF_MAX_ZOOM_SCALE
                    )
                    val viewportSize = Size(size.width.toFloat(), size.height.toFloat())
                    val contentSize = Size(
                        raster.actualBitmapWidthPx.toFloat(),
                        raster.actualBitmapHeightPx.toFloat()
                    )
                    camera.scale = newScale
                    camera.offset = centeredPdfCameraOffsetForScaleChange(
                        previousScale = oneHandZoomStartScale,
                        nextScale = newScale,
                        previousOffset = oneHandZoomStartOffset,
                        pivot = pivot,
                        viewportSize = viewportSize,
                        contentSize = contentSize
                    )
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).v(
                        "page.oneHandUpdate page=$pageIndex dragY=$totalDragY scale=$newScale offset=${camera.offset}"
                    )
                    onScaleChanged(camera.scale)
                } else if (isVerticalScroll && !isScrollLocked) {
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).v(
                        "page.oneHandUpdate.verticalForward page=$pageIndex dragY=$totalDragY"
                    )
                    currentOnDoubleTapDragZoom?.invoke(Offset(size.width / 2f, size.height / 2f), totalDragY)
                }
            },
            onOneHandZoomEnd = { _ ->
                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                    "page.oneHandEnd page=$pageIndex vertical=$isVerticalScroll scale=${camera.scale} offset=${camera.offset}"
                )
                if (isZoomEnabled && !isVerticalScroll && !isScrollLocked && raster.actualBitmapWidthPx > 0) {
                    if (camera.scale > 1f && camera.scale < 1.05f) {
                        pdfSplitZoomDiag(
                            "page.snapBackToBase page=$pageIndex scale=${camera.scale.diagF()}"
                        )
                        camera.scale = 1f
                        camera.offset = Offset.Zero
                        onScaleChanged(camera.scale)
                    }
                    motion.isPaginationPageGestureActive = false
                } else if (isVerticalScroll && !isScrollLocked) {
                    currentOnDoubleTapDragZoomEnd?.invoke()
                }
                camera.isOneHandZooming = false
            }
        )
    }
}
