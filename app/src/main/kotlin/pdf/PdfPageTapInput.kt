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
import androidx.compose.foundation.gestures.detectTapGestures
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.math.max
import kotlin.math.min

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
    pdfPageIndex: Int,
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
                val nativeResult = withContext(Dispatchers.IO) {
                    try {
                        pdfDocumentItem.openPage(pdfPageIndex)?.use { page ->
                            val nativeTap = (page as? PdfPageWrapper)?.resolveNativeTap(
                                documentWrapper = pdfDocumentItem as? PdfDocumentWrapper,
                                bitmapWidthPx = raster.actualBitmapWidthPx,
                                bitmapHeightPx = raster.actualBitmapHeightPx,
                                pageRotation = raster.currentPageRotation,
                                deviceX = tapInContentCoords.x.toInt(),
                                deviceY = tapInContentCoords.y.toInt()
                            ) ?: return@withContext 0

                            if (!nativeTap.resolvedNativePointer) {
                                Timber.tag("PdfInteraction").e("Could not find native pointer for page $pdfPageIndex")
                                return@withContext 0
                            }

                            if (nativeTap.linkInfo != null) {
                                Timber.tag("PdfLinkDiagnostic").i(">>> Native Link Info Extracted: ${nativeTap.linkInfo}")
                                if (nativeTap.linkInfo.startsWith("URI:")) {
                                    val url = nativeTap.linkInfo.substringAfter("URI:")
                                    withContext(Dispatchers.Main) { onLinkClicked(url) }
                                    return@withContext 1
                                } else if (nativeTap.linkInfo.startsWith("PAGE:")) {
                                    val targetPage = nativeTap.linkInfo.substringAfter("PAGE:").toIntOrNull()
                                    if (targetPage != null && targetPage >= 0) {
                                        withContext(Dispatchers.Main) { onInternalLinkClicked(targetPage) }
                                        return@withContext 1
                                    }
                                }
                            }

                            if (nativeTap.clickHandled) {
                                return@withContext 2
                            }
                            return@withContext 0
                        } ?: 0
                    } catch (e: Exception) {
                        Timber.tag("PdfInteraction").e(e, "Interaction error")
                        0
                    }
                }

                if (nativeResult == 2) {
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                        "page.onTap.nativeAction page=$pageIndex vertical=$isVerticalScroll"
                    )
                    Timber.tag("PdfInteraction").i("Action detected. Refreshing page.")
                    raster.tiles = emptyList()
                    raster.bitmapState = null
                    raster.isLoadingPage = true
                    raster.currentRenderedPageId = "ACTION_${System.currentTimeMillis()}"
                    return@launch
                } else if (nativeResult == 1) {
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                        "page.onTap.nativeLink page=$pageIndex vertical=$isVerticalScroll"
                    )
                    return@launch
                }

                val annotHitTolerance = with(density) { 24.dp.toPx() } / latestInputScale
                val hitTolerance = with(density) { 16.dp.toPx() } / latestInputScale

                Timber.d("detectTapGestures: Tap at bitmap coords (${tapXInBitmap.toInt()}, ${tapYInBitmap.toInt()})")

                var tappedRect: Rect? = null
                val hitHighlightPair = userHighlightScreenRects.findLast { pair ->
                    val hit = pair.second.find { r ->
                        val hitLeft = r.left - hitTolerance
                        val hitTop = r.top - hitTolerance
                        val hitRight = r.right + hitTolerance
                        val hitBottom = r.bottom + hitTolerance

                        tapXInBitmap in hitLeft..hitRight && tapYInBitmap >= hitTop && tapYInBitmap <= hitBottom
                    }
                    if (hit != null) {
                        tappedRect = hit
                        true
                    } else false
                }

                val standardHit = marks.standardAnnotScreenRects.findLast { (annot, screenRect) ->
                    if (annot.subtype == 2) return@findLast false

                    val left = min(screenRect.left, screenRect.right)
                    val right = max(screenRect.left, screenRect.right)
                    val top = min(screenRect.top, screenRect.bottom)
                    val bottom = max(screenRect.top, screenRect.bottom)

                    val inflatedHitBox = Rect(
                        (left - annotHitTolerance).toInt(),
                        (top - annotHitTolerance).toInt(),
                        (right + annotHitTolerance).toInt(),
                        (bottom + annotHitTolerance).toInt()
                    )

                    inflatedHitBox.contains(tapInContentCoords.x.toInt(), tapInContentCoords.y.toInt())
                }

                if (standardHit != null) {
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                        "page.onTap.annotationHit page=$pageIndex vertical=$isVerticalScroll"
                    )
                    val (annot, screenRect) = standardHit
                    words.customMenuState = CustomPdfMenuState(
                        selectedText = annot.contents ?: "No comment",
                        anchorRect = screenRect,
                        charRange = Pair(-1, -1),
                        isComment = true,
                        author = annot.author,
                        annotation = annot
                    )
                    return@launch
                }

                if (hitHighlightPair != null && tappedRect != null) {
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                        "page.onTap.highlightHit page=$pageIndex vertical=$isVerticalScroll"
                    )
                    val hitHighlight = hitHighlightPair.first
                    onNoteRequested(hitHighlight.id)
                    return@launch
                }

                val clickedLink = pageLinks.firstOrNull { link ->
                    link.tapBounds.contains(tapXInBitmap.toInt(), tapYInBitmap.toInt())
                }

                if (clickedLink != null) {
                    val destinationPage = clickedLink.destPageIdx
                    val externalUrl = clickedLink.url
                    Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                        "page.onTap.fallbackLink page=$pageIndex vertical=$isVerticalScroll " +
                            "dest=$destinationPage url=${externalUrl != null}"
                    )
                    Timber.d("PdfPageComposable: Fallback pageLinks intercepted click.")
                    if (destinationPage != null && destinationPage >= 0) {
                        onInternalLinkClicked(destinationPage)
                    } else if (externalUrl != null) {
                        onLinkClicked(externalUrl)
                    }
                    return@launch
                }

                Timber.tag(PDF_ONE_HAND_ZOOM_TRACE_TAG).d(
                    "page.onTap.singleTap page=$pageIndex vertical=$isVerticalScroll"
                )
                currentOnSingleTap(tapOffset)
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
