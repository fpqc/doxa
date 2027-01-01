// PdfPageComposable
@file:Suppress(
    "RemoveRedundantQualifierName", "COMPOSE_APPLIER_CALL_MISMATCH", "UnusedVariable", "unused"
)
package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.ReaderTheme
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.loadReaderTextureBitmap
import io.github.fpqc.doxa.ml.SpeechBubble
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode
import androidx.compose.runtime.State
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.roundToInt

enum class Handle {
    START, END
}
internal fun Throwable.readablePdfErrorDetail(): String {
    return localizedMessage?.takeIf { it.isNotBlank() }
        ?: javaClass.simpleName.takeIf { it.isNotBlank() }
        ?: "Unknown error"
}

private const val PDF_TILE_RENDER_IDLE_COOLDOWN_MS = 220L

@Stable
data class StableHolder<T>(val item: T)

@Stable
data class PageStaticData(
    val bitmap: StableHolder<Bitmap?>,
    val tiles: StableHolder<List<PdfTile>>,
    val shouldDrawHighResTiles: Boolean,
    val effectiveScale: Float,
    val centeringOffsetX: Float,
    val centeringOffsetY: Float,
    val canvasWidth: Float,
    val canvasHeight: Float,
    val targetWidth: Int,
    val targetHeight: Int,
    val colorFilter: StableHolder<ColorFilter?>,
    val isDarkMode: Boolean,
    val excludeImages: Boolean,
    val reverseColorMode: PdfReverseColorMode,
    val imageRects: StableHolder<List<android.graphics.Rect>>,
    val textureBitmap: StableHolder<ImageBitmap?>,
    val textureAlpha: Float,
    val textureBlendMode: BlendMode
)

@Stable
data class PageSelectionData(
    val pageLinks: StableHolder<List<PageLink>>,
    val showAllTextHighlights: Boolean,
    val actualBitmapWidthPx: Int,
    val actualBitmapHeightPx: Int,
    val mergedAllTextPageHighlightRects: StableHolder<List<Rect>>,
    val mergedTtsHighlightRects: StableHolder<List<Rect>>,
    val mergedSearchFocusedRects: StableHolder<List<Rect>>,
    val mergedSearchAllRects: StableHolder<List<Rect>>,
    val searchHighlightMode: SearchHighlightMode,
    val mergedSelectionRects: StableHolder<List<Rect>>,
    val centeringOffsetX: Float,
    val centeringOffsetY: Float,
    val linkHighlightColor: Color,
    val scrimColorForTextHighlight: Color,
    val allTextPageHighlightColor: Color,
    val ttsHighlightColor: Color,
    val selectionHighlightColor: Color,
    val pageIndex: Int,
    val userHighlightScreenRects: StableHolder<List<Pair<PdfUserHighlight, List<Rect>>>>,
    val customHighlightColors: StableHolder<Map<PdfHighlightColor, Color>>
)

/**
 * The viewport that decides whether a page's zoom must be discarded.
 *
 * The aspect-fitted turn sheet can change as page dimensions become available.
 * Use the stable pager slot when available and page bounds for vertical reading.
 */
internal fun resolvePdfPageZoomResetViewport(
    stableHostViewport: Pair<Dp, Dp>?,
    pageViewport: Pair<Dp, Dp>,
): Pair<Dp, Dp> = stableHostViewport ?: pageViewport

@Composable
internal fun PdfPageComposable(
    pdfDocument: StableHolder<ReaderDocument>,
    documentKey: String,
    pageIndex: Int,
    totalPages: Int,
    modifier: Modifier = Modifier,
    virtualPage: VirtualPage? = null,
    onScaleChanged: (Float) -> Unit,
    externalScale: Float = 1f,
    showAllTextHighlights: Boolean,
    onHighlightLoading: (Boolean) -> Unit,
    searchQuery: String = "",
    searchHighlightMode: SearchHighlightMode = SearchHighlightMode.ALL,
    searchResultToHighlight: SearchResult?,
    onPreSingleTap: ((Offset) -> Boolean)? = null,
    onSingleTap: (Offset?) -> Unit,
    selectionDismissal: PdfSelectionDismissal,
    // Page rich-text cursor placement (native vertical reader): invoked with
    // bitmap-space coords when a tap lands inside page content. Return true
    // to consume (bars stay put while editing). Null everywhere else.
    onRichTextTap: ((pageIndex: Int, xInBitmapPx: Float, yInBitmapPx: Float, bitmapWidthPx: Float, bitmapHeightPx: Float) -> Boolean)? = null,
    onWordSelectedForAiDefinition: (String) -> Unit,
    onTranslateText: (String) -> Unit,
    onSearchText: (String) -> Unit,
    ttsHighlightData: TtsHighlightData?,
    onLinkClicked: (String) -> Unit,
    onInternalLinkClicked: (Int) -> Unit,
    isBookmarked: Boolean,
    onBookmarkClick: () -> Unit,
    onTwoFingerSwipe: (direction: Int) -> Unit = {},
    placeholderBitmap: Bitmap? = null,
    isZoomEnabled: Boolean = true,
    // Page-local layout changes must not reset the paginated camera.
    zoomResetViewport: Pair<Dp, Dp>? = null,
    // Shared spread zoom camera (2-page paginated mode): the zoom transform
    // lives on the spread Row's graphicsLayer, so the per-page scale/offset
    // state cannot describe the visible region. When set, the high-res tile
    // loop inverts THIS camera (plus the page's placement in the Row) instead
    // of the per-page transform, so tiles land under the real viewport
    // wherever the user pans/zooms. Null keeps the legacy per-page behavior.
    // A provider on purpose: reading the camera state inside the tile
    // snapshotFlow defers it off composition, so panning never recomposes the
    // page.
    spreadCameraProvider: (() -> PdfSpreadCameraContext?)? = null,
    isScrolling: Boolean = false,
    lazyListState: LazyListState? = null,
    isVerticalScroll: Boolean = false,
    showPageNumberOverlay: Boolean = true,
    visualScaleProvider: () -> Float = { 1f },
    zoomResets: PdfZoomResets? = null,
    onTtsHighlightCenterCalculated: ((Float) -> Unit)? = null,
    onSearchHighlightCenterCalculated: ((Float) -> Unit)? = null,
    activeTheme: ReaderTheme = ReaderTheme("no_theme", "No Theme", Color.Unspecified, Color.Unspecified, false),
    activeTextureAlpha: Float = 0.55f,
    excludeImages: Boolean = false,
    reverseColorMode: PdfReverseColorMode = PdfReverseColorMode.RGB,
    onDoubleTap: ((Offset) -> Unit)? = null,
    onDoubleTapDragZoomStart: ((Offset) -> Unit)? = null,
    onDoubleTapDragZoom: ((Offset, Float) -> Unit)? = null,
    onDoubleTapDragZoomEnd: (() -> Unit)? = null,
    doubleTapReaderCoordinates: (() -> LayoutCoordinates?)? = null,
    isEditMode: Boolean = false,
    drawingState: PdfDrawingState? = null,
    pageAnnotations: () -> List<PdfAnnotation> = { emptyList() },
    onDrawStart: (PdfPoint, Boolean) -> Unit = { _, _ -> },
    onDraw: (PdfPoint, Boolean) -> Unit = { _, _ -> },
    onDrawEnd: () -> Unit = {},
    visibleScreenRect: () -> IntRect? = { null },
    selectedTool: InkType = InkType.PEN,
    richTextController: RichTextController? = null,
    textBoxes: List<PdfTextBox> = emptyList(),
    selectedTextBoxId: String? = null,
    onTextBoxChange: (PdfTextBox) -> Unit = {},
    onTextBoxSelect: (String) -> Unit = {},
    onTextBoxMenuAction: (PdfTextBoxMenuAction) -> Unit = {},
    textBoxState: PdfViewerTextBoxSurfaceState,
    onTextBoxDragStart: (PdfTextBox, Offset, Offset) -> Unit = { _, _, _ -> },
    onTextBoxDrag: (Offset) -> Unit = {},
    onTextBoxDragEnd: () -> Unit = {},
    onTextBoxDragCancel: () -> Unit = onTextBoxDragEnd,
    onDragPageTurn: (Int) -> Unit = {},
    draggingBoxId: String? = null,
    isScrollLocked: Boolean = false,
    isVisible: Boolean = true,
    isActivePage: Boolean = true,
    isBubbleZoomModeActive: Boolean = false,
    isStylusOnlyMode: Boolean = false,
    stylusButtonHovering: Boolean = false,
    isAutoScrollPlaying: Boolean = false,
    isHighlighterSnapEnabled: Boolean = false,
    userHighlights: List<PdfUserHighlight> = emptyList(),
    onHighlightAdd: (Int, Pair<Int, Int>, String, PdfHighlightColor, HighlightStyle) -> Unit = { _,_,_,_,_ -> },
    onHighlightUpdate: (String, PdfHighlightColor, HighlightStyle?) -> Unit = { _,_,_ -> },
    onHighlightDelete: (String) -> Unit = {},
    onNoteRequested: (String?) -> Unit = {},
    onTts: (Int, Int) -> Unit = { _, _ -> },
    activeToolThickness: Float = 0f,
    eraserToolThickness: Float = 0f,
    customHighlightColors: Map<PdfHighlightColor, Color> = emptyMap(),
    onPaletteClick: (() -> Unit)? = null,
    lockedState: Triple<Float, Float, Float>? = null,
    onZoomAndPanChanged: ((Float, Offset) -> Unit)? = null,
    onDetectBubbles: suspend (Int, Bitmap) -> List<SpeechBubble> = { _, _ -> emptyList() },
) {
    val pdfDocumentItem = pdfDocument.item
    val targetPageId = remember(documentKey, virtualPage, pageIndex) {
        pdfRenderPageId(documentKey, pageIndex, virtualPage)
    }
    val raster = remember(targetPageId, pdfDocumentItem) { PdfPageRaster(targetPageId) }
    val density = LocalDensity.current
    val context = LocalContext.current
    // Retire taps, flings and animation callbacks with the source page. Tile recycling
    // stays in the slot lifetime so a pending pool return survives a replacement.
    val coroutineScope = raster.rememberInputScope()
    val tileCleanupScope = rememberCoroutineScope()
    val slotCoordinates = remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    val motion = remember(raster) { PdfPageMotion(slotCoordinates) }

    // True while an ink stroke is being drawn. High-res tile rendering freezes
    // for the duration: zoomed pages render up to PDF_MAX_VISIBLE_TILE_COUNT
    // tiles per page through one serialized pdfium mutex, and that churn made
    // strokes lag (worst in 2-page spread mode where both pages tile).
    val stroke = remember(raster) { PdfPageStroke() }
    val initialCamera = initialPdfPageCamera(
        isZoomEnabled = isZoomEnabled,
        isVerticalScroll = isVerticalScroll,
        isScrollLocked = isScrollLocked,
        lockedState = lockedState
    )
    val camera = remember(raster) { PdfPageCamera(initialCamera) }
    val shouldPauseHighResTileRendering = pausePdfHighResTiles(
        isScrolling, isVerticalScroll, motion, stroke,
    )
    PdfPageCameraUpdates(
        pageIndex, onScaleChanged, isZoomEnabled, zoomResetViewport, isVerticalScroll, zoomResets,
        isScrollLocked, lockedState, onZoomAndPanChanged, pdfDocumentItem, targetPageId, camera,
    )

    val effectiveScale = if (isZoomEnabled && !isVerticalScroll) camera.scale else externalScale
    val effectiveOffset = if (isZoomEnabled && !isVerticalScroll) camera.offset else Offset.Zero

    val isPdfPage = virtualPage == null || virtualPage is VirtualPage.PdfPage
    val pdfPageIndex = (virtualPage as? VirtualPage.PdfPage)?.pdfIndex ?: pageIndex

    val currentVisualScale by rememberUpdatedState(visualScaleProvider)
    val teardropPx = remember(density) {
        derivedStateOf { with(density) { 24.dp.toPx() / currentVisualScale() } }
    }


    val words = remember(raster) { PdfPageWordSelection() }

    val needsTilingNow = shouldRenderPdfHighResTiles(
        effectiveScale = effectiveScale,
        targetWidthPx = raster.actualBitmapWidthPx,
        targetHeightPx = raster.actualBitmapHeightPx,
        isVerticalScroll = isVerticalScroll,
        isActivePage = isActivePage
    )

    val canvasWidthPx = remember { mutableFloatStateOf(0f) }
    val canvasHeightPx = remember { mutableFloatStateOf(0f) }

    val isDarkMode = activeTheme.isDark || activeTheme.id == "reverse"
    // The reverse-color mode only has meaning for the PDF reverse theme. Keep a
    // persisted mode inert while another theme is selected.
    val effectiveReverseColorMode = if (activeTheme.id == "reverse") {
        reverseColorMode
    } else {
        PdfReverseColorMode.RGB
    }
    val backgroundColor = remember(activeTheme, isVerticalScroll) {
        if (activeTheme.id == "no_theme" || activeTheme.id == "system") {
            if (isVerticalScroll) Color.White else Color.Black
        } else if (activeTheme.id == "reverse") {
            if (isVerticalScroll) Color.Black else Color.White
        } else {
            activeTheme.backgroundColor
        }
    }

    val centeringOffsetXState = remember(raster) {
        derivedStateOf { (canvasWidthPx.floatValue - raster.actualBitmapWidthPx) / 2f }
    }
    val centeringOffsetYState = remember(raster) {
        derivedStateOf { (canvasHeightPx.floatValue - raster.actualBitmapHeightPx) / 2f }
    }

    val magnifierZoomFactor = 2.0f

    val centeringOffsetX by centeringOffsetXState
    val centeringOffsetY by centeringOffsetYState
    val inputScale = if (isZoomEnabled && !isVerticalScroll) camera.scale else 1f
    val inputOffset = if (isZoomEnabled && !isVerticalScroll) camera.offset else Offset.Zero

    val contentToScreenCoordinates: (Offset) -> Offset = { contentOffset ->
        pdfPageContentToScreenPoint(
            content = contentOffset,
            canvasWidth = canvasWidthPx.floatValue,
            canvasHeight = canvasHeightPx.floatValue,
            pageCentering = Offset(centeringOffsetX, centeringOffsetY),
            cameraScale = inputScale,
            cameraOffset = inputOffset,
        )
    }

    val bubbles = remember(raster) { PdfPageBubbles() }
    PdfPageBubbleLifecycle(
        onScaleChanged, isZoomEnabled, isVerticalScroll, isScrollLocked, isActivePage,
        isBubbleZoomModeActive, onDetectBubbles, pdfDocumentItem, targetPageId, raster, isPdfPage,
        pdfPageIndex, camera, bubbles, canvasWidthPx, canvasHeightPx, coroutineScope,
    )

    @Suppress("DEPRECATION") val clipboardManager = LocalClipboardManager.current

    val hasSelection = words.customMenuState != null || words.selectionCharRange.value != null
    if (hasSelection) {
        DisposableEffect(selectionDismissal, words) {
            val clear = words::clear
            selectionDismissal.register(clear)
            onDispose { selectionDismissal.unregister(clear) }
        }
    }

    val marks = remember(raster) { PdfPageMarks() }
    PdfPageMarkEffects(
        pageIndex, virtualPage, showAllTextHighlights, onHighlightLoading, searchQuery,
        searchResultToHighlight, isScrolling, onSearchHighlightCenterCalculated, userHighlights,
        pdfDocumentItem, raster, isPdfPage, pdfPageIndex, camera, marks, effectiveScale,
    )
    val imageScreenRects = marks.imageScreenRects
    val placeholderRenderBitmap = rememberPdfReverseBitmap(
        bitmap = placeholderBitmap,
        mode = effectiveReverseColorMode,
        protectedRects = if (excludeImages) imageScreenRects else emptyList(),
        targetWidth = raster.actualBitmapWidthPx.takeIf { it > 0 } ?: placeholderBitmap?.width ?: 0,
        targetHeight = raster.actualBitmapHeightPx.takeIf { it > 0 } ?: placeholderBitmap?.height ?: 0,
    )

    PdfPageTileLifecycle(
        pageIndex, virtualPage, spreadCameraProvider, isScrolling, isVerticalScroll,
        visibleScreenRect, isVisible, isActivePage, isAutoScrollPlaying, pdfDocumentItem, raster,
        isPdfPage, pdfPageIndex, effectiveScale, effectiveOffset, centeringOffsetX,
        centeringOffsetY, canvasWidthPx, canvasHeightPx, needsTilingNow,
        shouldPauseHighResTileRendering, tileCleanupScope,
    )

    BoxWithConstraints(
        modifier = modifier.pdfPageInput(
            pageIndex, onScaleChanged, onPreSingleTap, onSingleTap, selectionDismissal, onRichTextTap,
            onLinkClicked, onInternalLinkClicked, onTwoFingerSwipe, isZoomEnabled, isScrolling,
            isVerticalScroll, visualScaleProvider, onDoubleTap, onDoubleTapDragZoomStart,
            onDoubleTapDragZoom, onDoubleTapDragZoomEnd, doubleTapReaderCoordinates, isEditMode,
            drawingState, onDrawStart, onDraw, onDrawEnd, selectedTool, isScrollLocked,
            isBubbleZoomModeActive, isStylusOnlyMode, stylusButtonHovering, isHighlighterSnapEnabled,
            onNoteRequested, pdfDocumentItem, raster, isPdfPage, pdfPageIndex, camera, words, motion,
            stroke, marks, bubbles, canvasWidthPx, canvasHeightPx, coroutineScope,
            centeringOffsetXState, centeringOffsetYState, contentToScreenCoordinates, inputScale,
            inputOffset,
        ),
        contentAlignment = Alignment.Center
    ) {
        PdfPageCameraEffects(
            pageIndex = pageIndex,
            onScaleChanged = onScaleChanged,
            externalScale = externalScale,
            isZoomEnabled = isZoomEnabled,
            zoomResetViewport = zoomResetViewport,
            isVerticalScroll = isVerticalScroll,
            isEditMode = isEditMode,
            selectedTool = selectedTool,
            richTextController = richTextController,
            isScrollLocked = isScrollLocked,
            lockedState = lockedState,
            density = density,
            camera = camera,
            raster = raster,
        )
        PdfPageSpeechEffect(
            pageIndex = pageIndex,
            virtualPage = virtualPage,
            ttsHighlightData = ttsHighlightData,
            lazyListState = lazyListState,
            isVerticalScroll = isVerticalScroll,
            onTtsHighlightCenterCalculated = onTtsHighlightCenterCalculated,
            pdfDocumentItem = pdfDocumentItem,
            camera = camera,
            isPdfPage = isPdfPage,
            pdfPageIndex = pdfPageIndex,
            raster = raster,
        )
        Box(modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(backgroundColor)) {
            val currentContainerMaxWidth = this@BoxWithConstraints.maxWidth
            val currentContainerMaxHeight = this@BoxWithConstraints.maxHeight

            val containerWidthPx = with(density) { this@BoxWithConstraints.maxWidth.toPx() }
            val containerHeightPx = with(density) { this@BoxWithConstraints.maxHeight.toPx() }

            val centeringOffsetX = (containerWidthPx - raster.actualBitmapWidthPx) / 2f
            val centeringOffsetY = (containerHeightPx - raster.actualBitmapHeightPx) / 2f

            RenderPdfPageBitmap(
                pageIndex = pageIndex,
                virtualPage = virtualPage,
                externalScale = externalScale,
                isVerticalScroll = isVerticalScroll,
                isVisible = isVisible,
                pdfDocumentItem = pdfDocumentItem,
                targetPageId = targetPageId,
                raster = raster,
                density = density,
                context = context,
                isPdfPage = isPdfPage,
                pdfPageIndex = pdfPageIndex,
                currentContainerMaxWidth = currentContainerMaxWidth,
                currentContainerMaxHeight = currentContainerMaxHeight,
            )
            when {
                raster.isLoadingPage -> {
                    PdfLoadingPage(
                        modifier, placeholderRenderBitmap,
                    )
                }

                raster.pageErrorMessage != null -> {
                    Text(
                        text = raster.pageErrorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .padding(16.dp)
                            .align(Alignment.Center)
                    )
                }

                raster.bitmapState != null && raster.actualBitmapWidthPx > 0 && raster.actualBitmapHeightPx > 0 -> {
                    val staticData = rememberPdfStaticData(
                        pageIndex, isScrolling, isVerticalScroll, activeTheme, activeTextureAlpha, excludeImages,
                        reverseColorMode, raster, motion, marks, effectiveScale, isDarkMode, centeringOffsetX,
                        centeringOffsetY, canvasWidthPx, canvasHeightPx, needsTilingNow,
                        shouldPauseHighResTileRendering, effectiveReverseColorMode,
                    )
                    val selectionData = rememberPdfSelectionData(
                        pageIndex, showAllTextHighlights, searchHighlightMode, customHighlightColors, raster,
                        words, marks, isDarkMode, centeringOffsetX, centeringOffsetY,
                    )

                    val centeringPaddingEnd =
                        with(density) { centeringOffsetX.coerceAtLeast(0f).toDp() }
                    val centeringPaddingTop =
                        with(density) { centeringOffsetY.coerceAtLeast(0f).toDp() }

                    PdfPageRenderer(
                        staticData = staticData,
                        selectionData = selectionData,
                        totalPages = totalPages,
                        annotationsProvider = pageAnnotations,
                        drawingState = drawingState,
                        onCanvasSizeChanged = { w, h ->
                            if (canvasWidthPx.floatValue != w || canvasHeightPx.floatValue != h) {
                                canvasWidthPx.floatValue = w
                                canvasHeightPx.floatValue = h
                            }
                        },
                        scale = camera.scale,
                        uiScale = effectiveScale,
                        offset = camera.offset,
                        startHandlePos = words.startHandleContentPosition.value,
                        endHandlePos = words.endHandleContentPosition.value,
                        teardropWidthPx = teardropPx.value,
                        onHighlightAdd = onHighlightAdd,
                        onHighlightUpdate = onHighlightUpdate,
                        onHighlightDelete = onHighlightDelete,
                        onTts = onTts,
                        onNote = onNoteRequested,
                        teardropHeightPx = teardropPx.value,
                        activeDraggingHandle = words.activeDraggingHandle,
                        showMagnifier = motion.showMagnifier,
                        magnifierCenterTarget = motion.magnifierBitmapCenterTarget,
                        magnifierZoomFactor = magnifierZoomFactor,
                        menuState = words.customMenuState,
                        onMenuDismiss = words::clear,
                        onCopy = { textToCopy ->
                            clipboardManager.setText(AnnotatedString(textToCopy))
                            words.clear()
                        },
                        onAiDefine = { textToDefine ->
                            onWordSelectedForAiDefinition(textToDefine.trim())
                            words.clear()
                        },
                        onTranslate = { textToTranslate ->
                            onTranslateText(textToTranslate.trim())
                            words.clear()
                        },
                        onSearch = { textToSearch ->
                            onSearchText(textToSearch.trim())
                            words.clear()
                        },
                        onSelectAll = {
                            words.customMenuState = null
                            if (isPdfPage) coroutineScope.launch {
                                words.selectAll(pdfDocumentItem, pdfPageIndex, raster)
                            }
                        },
                        isBookmarked = isBookmarked,
                        onBookmarkClick = onBookmarkClick,
                        centeringPaddingTop = centeringPaddingTop,
                        centeringPaddingEnd = centeringPaddingEnd,
                        layoutCoordinates = motion.layoutCoordinates,
                        contentToScreenCoordinates = contentToScreenCoordinates,
                        density = density,
                        isVerticalScroll = isVerticalScroll,
                        showPageNumberOverlay = showPageNumberOverlay,
                        isScrolling = isScrolling,
                        isEditMode = isEditMode,
                        selectedTool = selectedTool,
                        eraserPosition = motion.eraserPosition,
                        isStylusEraserOverride = motion.isStylusEraserOverride,
                        activeToolThickness = activeToolThickness,
                        eraserToolThickness = eraserToolThickness,
                        richTextController = richTextController,
                        textBoxes = textBoxes,
                        selectedTextBoxId = selectedTextBoxId,
                        onTextBoxChange = onTextBoxChange,
                        onTextBoxSelect = onTextBoxSelect,
                        onTextBoxMenuAction = onTextBoxMenuAction,
                        textBoxState = textBoxState,
                        onTextBoxDragStart = onTextBoxDragStart,
                        onTextBoxDrag = onTextBoxDrag,
                        onTextBoxDragEnd = onTextBoxDragEnd,
                        onTextBoxDragCancel = onTextBoxDragCancel,
                        onDragPageTurn = onDragPageTurn,
                        draggingBoxId = draggingBoxId,
                        onPaletteClick = onPaletteClick,
                        isBubbleZoomModeActive = isBubbleZoomModeActive,
                        isActivePage = isActivePage,
                        isDetectingBubbles = bubbles.isDetectingBubbles,
                        detectedBubbles = bubbles.detectedBubbles,
                        animatingBubbleIndex = bubbles.animatingBubbleIndex,
                        bubbleExpansionProgress = bubbles.bubbleExpansionProgress.value,
                        expandedBubbleRender = bubbles.expandedBubbleRender
                    )
                }

                else -> {
                    Text(
                        text = stringResource(R.string.error_unable_to_display_page, pageIndex + 1),
                        modifier = Modifier
                            .padding(16.dp)
                            .align(Alignment.Center)
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberPdfStaticData(
    pageIndex: Int,
    isScrolling: Boolean,
    isVerticalScroll: Boolean,
    activeTheme: ReaderTheme,
    activeTextureAlpha: Float,
    excludeImages: Boolean,
    reverseColorMode: PdfReverseColorMode,
    raster: PdfPageRaster,
    motion: PdfPageMotion,
    marks: PdfPageMarks,
    effectiveScale: Float,
    isDarkMode: Boolean,
    centeringOffsetX: Float,
    centeringOffsetY: Float,
    canvasWidthPx: MutableFloatState,
    canvasHeightPx: MutableFloatState,
    needsTilingNow: Boolean,
    shouldPauseHighResTileRendering: Boolean,
    effectiveReverseColorMode: PdfReverseColorMode,
): PageStaticData {
    val context = LocalContext.current
    val imageScreenRects = marks.imageScreenRects
    val colorFilter = remember(activeTheme, effectiveReverseColorMode) {
        when (activeTheme.id) {
            "no_theme", "system" -> null
            "reverse" if (effectiveReverseColorMode == PdfReverseColorMode.RGB) -> {
                val colorMatrix = floatArrayOf(
                    -1f,  0f,  0f,  0f, 255f,
                    0f, -1f,  0f,  0f, 255f,
                    0f,  0f, -1f,  0f, 255f,
                    0f,  0f,  0f,  1f,   0f
                )
                ColorFilter.colorMatrix(ColorMatrix(colorMatrix))
            }
            // The Okular lightness/luma modes are baked into the page and tile
            // bitmaps off the main thread. Applying the legacy theme matrix on
            // top would erase hue/chroma and effectively transform twice.
            "reverse" -> null
            else -> {
                val bgR = activeTheme.backgroundColor.red * 255f
                val bgG = activeTheme.backgroundColor.green * 255f
                val bgB = activeTheme.backgroundColor.blue * 255f

                val fgR = activeTheme.textColor.red * 255f
                val fgG = activeTheme.textColor.green * 255f
                val fgB = activeTheme.textColor.blue * 255f

                val dr = (bgR - fgR) / 255f
                val dg = (bgG - fgG) / 255f
                val db = (bgB - fgB) / 255f

                val lumR = 0.2126f
                val lumG = 0.7152f
                val lumB = 0.0722f

                val colorMatrix = floatArrayOf(
                    dr * lumR, dr * lumG, dr * lumB, 0f, fgR,
                    dg * lumR, dg * lumG, dg * lumB, 0f, fgG,
                    db * lumR, db * lumG, db * lumB, 0f, fgB,
                    0f, 0f, 0f, 1f, 0f
                )
                ColorFilter.colorMatrix(ColorMatrix(colorMatrix))
            }
        }
    }
    val textureBitmap = remember(activeTheme.textureId) {
        loadReaderTextureBitmap(context, activeTheme.textureId)
    }
    val effectiveTextureAlpha = remember(activeTheme.textureId, activeTextureAlpha) {
        if (activeTheme.textureId == null) 0f else activeTextureAlpha.coerceIn(0f, 1f)
    }
    val textureBlendMode = remember(activeTheme.textureId, activeTheme.isDark, activeTheme.id) {
        if (activeTheme.isDark || activeTheme.id == "reverse") BlendMode.Screen else BlendMode.Multiply
    }
    val stableBitmapState = remember(raster.bitmapState) { StableHolder(raster.bitmapState) }
    val stableTiles = remember(raster.tiles) { StableHolder(raster.tiles) }
    val stableColorFilter = remember(colorFilter) { StableHolder(colorFilter) }
    val stableImageRects = remember(imageScreenRects) { StableHolder(imageScreenRects) }
    // Keep already-rendered tiles drawn during motion (pan/zoom/fling):
    // only new renders pause. Hiding tiles on touch made the sharp
    // region drop to low-res, unlike other readers.
    val shouldDrawHighResTiles = shouldDrawPdfHighResTiles(needsTilingNow)
    LaunchedEffect(shouldDrawHighResTiles, stableTiles.item.size, effectiveScale) {
        if (needsTilingNow || stableTiles.item.isNotEmpty()) {
            pdfZoomDiagnostic(
                "page=$pageIndex tileVisibility draw=$shouldDrawHighResTiles " +
                    "tiles=${stableTiles.item.size} scale=$effectiveScale " +
                    "pause=$shouldPauseHighResTileRendering scrolling=$isScrolling " +
                    "transforming=${motion.isTransforming} pageGesture=${motion.isPaginationPageGestureActive} " +
                    "fling=${motion.paginationPanFlingJob != null} cooldown=${motion.isPageTileRenderIdleCooldownActive}"
            )
        }
        if (stableTiles.item.isNotEmpty() && shouldDrawHighResTiles) {
            PdfVerticalPerfLog.d(
                "tile-display mode=${if (isVerticalScroll) "vertical" else "pagination"} page=$pageIndex " +
                    "visible=$shouldDrawHighResTiles tiles=${stableTiles.item.size} pause=$shouldPauseHighResTileRendering " +
                    "scale=${PdfVerticalPerfLog.f(effectiveScale)}"
            )
        }
    }

    return remember(
        stableBitmapState,
        stableTiles,
        shouldDrawHighResTiles,
        effectiveScale,
        centeringOffsetX,
        centeringOffsetY,
        canvasWidthPx.floatValue,
        canvasHeightPx.floatValue,
        raster.actualBitmapWidthPx,
        raster.actualBitmapHeightPx,
        stableColorFilter,
        isDarkMode,
        excludeImages,
        effectiveReverseColorMode,
        stableImageRects,
        textureBitmap,
        effectiveTextureAlpha,
        textureBlendMode
    ) {
        Timber.tag("PdfDrawPerf").v(
            "STATIC DATA GENERATED: Scale=$effectiveScale, Tiles=${stableTiles.item.size}"
        )
        PageStaticData(
            bitmap = stableBitmapState,
            tiles = stableTiles,
            shouldDrawHighResTiles = shouldDrawHighResTiles,
            effectiveScale = effectiveScale,
            centeringOffsetX = centeringOffsetX,
            centeringOffsetY = centeringOffsetY,
            canvasWidth = canvasWidthPx.floatValue,
            canvasHeight = canvasHeightPx.floatValue,
            targetWidth = raster.actualBitmapWidthPx,
            targetHeight = raster.actualBitmapHeightPx,
            colorFilter = stableColorFilter,
            isDarkMode = isDarkMode,
            excludeImages = excludeImages,
            reverseColorMode = effectiveReverseColorMode,
            imageRects = stableImageRects,
            textureBitmap = StableHolder(textureBitmap),
            textureAlpha = effectiveTextureAlpha,
            textureBlendMode = textureBlendMode
        )
    }
}

@Composable
private fun rememberPdfSelectionData(
    pageIndex: Int,
    showAllTextHighlights: Boolean,
    searchHighlightMode: SearchHighlightMode,
    customHighlightColors: Map<PdfHighlightColor, Color>,
    raster: PdfPageRaster,
    words: PdfPageWordSelection,
    marks: PdfPageMarks,
    isDarkMode: Boolean,
    centeringOffsetX: Float,
    centeringOffsetY: Float,
): PageSelectionData {
    val ttsHighlightColor = Color(0xFFFFECB3).copy(alpha = 0.4f)
    val allTextPageHighlightRects = marks.allTextPageHighlightRects

    val allTextPageHighlightColor = if (isDarkMode) {
        Color(0xFFFFEB3B).copy(alpha = 0.4f)
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0f)
    }

    val scrimColorForTextHighlight = if (isDarkMode) {
        Color.Transparent
    } else {
        Color.Black.copy(alpha = 0.4f)
    }

    val selectionHighlightColor = Color(0x6633B5E5)
    val mergedSelectionRects =
        remember(words.selectedWordScreenRects) { mergeRectsIntoLines(words.selectedWordScreenRects) }
    val mergedTtsHighlightRects =
        remember(raster.highlightedTextScreenRects, centeringOffsetX, centeringOffsetY) {
            mergeRectsIntoLines(raster.highlightedTextScreenRects)
        }
    val mergedAllTextPageHighlightRects =
        remember(allTextPageHighlightRects, centeringOffsetX, centeringOffsetY) {
            mergeRectsIntoLines(allTextPageHighlightRects)
        }

    val linkHighlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
    val pageLinks = marks.pageLinks
    val userHighlightScreenRects = marks.userHighlightScreenRects
    val mergedSearchFocusedRects = marks.searchFocusedRects
    val mergedSearchAllRects = marks.searchAllRects
    return remember(
        pageLinks,
        showAllTextHighlights,
        raster.actualBitmapWidthPx,
        raster.actualBitmapHeightPx,
        mergedAllTextPageHighlightRects,
        mergedTtsHighlightRects,
        mergedSelectionRects,
        centeringOffsetX,
        centeringOffsetY,
        linkHighlightColor,
        scrimColorForTextHighlight,
        allTextPageHighlightColor,
        ttsHighlightColor,
        selectionHighlightColor,
        pageIndex,
        mergedSearchFocusedRects,
        mergedSearchAllRects,
        searchHighlightMode,
        userHighlightScreenRects,
        customHighlightColors
    ) {
        PageSelectionData(
            pageLinks = StableHolder(pageLinks),
            showAllTextHighlights = showAllTextHighlights,
            actualBitmapWidthPx = raster.actualBitmapWidthPx,
            actualBitmapHeightPx = raster.actualBitmapHeightPx,
            mergedAllTextPageHighlightRects = StableHolder(
                mergedAllTextPageHighlightRects
            ),
            mergedTtsHighlightRects = StableHolder(mergedTtsHighlightRects),
            mergedSelectionRects = StableHolder(mergedSelectionRects),
            centeringOffsetX = centeringOffsetX,
            centeringOffsetY = centeringOffsetY,
            linkHighlightColor = linkHighlightColor,
            scrimColorForTextHighlight = scrimColorForTextHighlight,
            allTextPageHighlightColor = allTextPageHighlightColor,
            ttsHighlightColor = ttsHighlightColor,
            selectionHighlightColor = selectionHighlightColor,
            pageIndex = pageIndex,
            mergedSearchFocusedRects = StableHolder(mergedSearchFocusedRects),
            mergedSearchAllRects = StableHolder(mergedSearchAllRects),
            searchHighlightMode = searchHighlightMode,
            userHighlightScreenRects = StableHolder(userHighlightScreenRects),
            customHighlightColors = StableHolder(customHighlightColors)
        )
    }
}

@Composable
private fun PdfLoadingPage(
    modifier: Modifier,
    placeholderRenderBitmap: Bitmap?,
) {
    if (placeholderRenderBitmap != null && !placeholderRenderBitmap.isRecycled) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (!placeholderRenderBitmap.isRecycled) {
                val canvasWidth = size.width
                val canvasHeight = size.height
                val bitmapWidth = placeholderRenderBitmap.width
                val bitmapHeight = placeholderRenderBitmap.height

                if (bitmapWidth <= 0 || bitmapHeight <= 0) return@Canvas

                val canvasAspectRatio = canvasWidth / canvasHeight
                val bitmapAspectRatio =
                    bitmapWidth.toFloat() / bitmapHeight.toFloat()

                val dstWidth: Float
                val dstHeight: Float

                if (bitmapAspectRatio > canvasAspectRatio) {
                    dstWidth = canvasWidth
                    dstHeight = dstWidth / bitmapAspectRatio
                } else {
                    dstHeight = canvasHeight
                    dstWidth = dstHeight * bitmapAspectRatio
                }

                val dstOffset = Offset(
                    x = (canvasWidth - dstWidth) / 2f,
                    y = (canvasHeight - dstHeight) / 2f
                )

                drawImage(
                    image = placeholderRenderBitmap.asImageBitmap(),
                    dstOffset = IntOffset(
                        dstOffset.x.roundToInt(), dstOffset.y.roundToInt()
                    ),
                    dstSize = IntSize(
                        dstWidth.roundToInt(), dstHeight.roundToInt()
                    )
                )
            }
        }
    }
}

@Composable
private fun PdfPageCameraUpdates(
    pageIndex: Int,
    onScaleChanged: (Float) -> Unit,
    isZoomEnabled: Boolean,
    zoomResetViewport: Pair<Dp, Dp>?,
    isVerticalScroll: Boolean,
    zoomResets: PdfZoomResets?,
    isScrollLocked: Boolean,
    lockedState: Triple<Float, Float, Float>?,
    onZoomAndPanChanged: ((Float, Offset) -> Unit)?,
    pdfDocumentItem: ReaderDocument,
    targetPageId: String,
    camera: PdfPageCamera,
) {
    val shouldReportCamera = shouldReportPdfPageCamera(
        isZoomEnabled = isZoomEnabled,
        isVerticalScroll = isVerticalScroll,
        isScrollLocked = isScrollLocked,
        lockedState = lockedState,
        hasAppliedLockedState = camera.hasAppliedLockedPaginationState
    )

    LaunchedEffect(camera, camera.scale, camera.offset, shouldReportCamera) {
        if (shouldReportCamera) {
            onZoomAndPanChanged?.invoke(camera.scale, camera.offset)
        }
    }

    PdfZoomResetEffect(
        if (isZoomEnabled && !isVerticalScroll) zoomResets else null,
        pdfDocumentItem, targetPageId, zoomResetViewport, isScrollLocked,
    ) {
        if (needsPdfZoomReset(camera.scale, 1f, isScrollLocked)) {
            pdfSplitZoomDiag("page.resetZoomTrigger page=$pageIndex from=${camera.scale.diagF()}")
            val startScale = camera.scale
            val startOffset = camera.offset
            Animatable(0f).animateTo(
                1f, animationSpec = tween(durationMillis = 300)
            ) {
                val progress = value
                camera.scale = androidx.compose.ui.util.lerp(
                    startScale, 1f, progress
                )
                camera.offset = androidx.compose.ui.geometry.lerp(
                    startOffset, Offset.Zero, progress
                )
                onScaleChanged(camera.scale)
            }
            if (camera.scale <= 1.05f) {
                camera.scale = 1f
                camera.offset = Offset.Zero
                onScaleChanged(camera.scale)
            }
        }
    }
}

@Composable
private fun pausePdfHighResTiles(
    isScrolling: Boolean,
    isVerticalScroll: Boolean,
    motion: PdfPageMotion,
    stroke: PdfPageStroke,
): Boolean {
    val pageMotionActive =
        isScrolling ||
            motion.isTransforming ||
            motion.isPaginationPageGestureActive ||
            motion.paginationPanFlingJob != null
    LaunchedEffect(motion, isVerticalScroll, pageMotionActive) {
        if (isVerticalScroll) {
            if (motion.isPageTileRenderIdleCooldownActive) {
                motion.isPageTileRenderIdleCooldownActive = false
            }
            return@LaunchedEffect
        }

        if (pageMotionActive) {
            motion.isPageTileRenderIdleCooldownActive = true
        } else if (motion.isPageTileRenderIdleCooldownActive) {
            delay(PDF_TILE_RENDER_IDLE_COOLDOWN_MS)
            motion.isPageTileRenderIdleCooldownActive = false
        }
    }
    return pageMotionActive || motion.isPageTileRenderIdleCooldownActive || stroke.isDrawingStroke
}

@Composable
private fun PdfPageBubbleLifecycle(
    onScaleChanged: (Float) -> Unit,
    isZoomEnabled: Boolean,
    isVerticalScroll: Boolean,
    isScrollLocked: Boolean,
    isActivePage: Boolean,
    isBubbleZoomModeActive: Boolean,
    onDetectBubbles: suspend (Int, Bitmap) -> List<SpeechBubble>,
    pdfDocumentItem: ReaderDocument,
    targetPageId: String,
    raster: PdfPageRaster,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    camera: PdfPageCamera,
    bubbles: PdfPageBubbles,
    canvasWidthPx: MutableFloatState,
    canvasHeightPx: MutableFloatState,
    coroutineScope: CoroutineScope,
) {
    bubbles.BubbleEffects(
        raster = raster,
        camera = camera,
        pdfDocumentItem = pdfDocumentItem,
        isPdfPage = isPdfPage,
        pdfPageIndex = pdfPageIndex,
        isBubbleZoomModeActive = isBubbleZoomModeActive,
        isActivePage = isActivePage,
        isVerticalScroll = isVerticalScroll,
        isZoomEnabled = isZoomEnabled,
        isScrollLocked = isScrollLocked,
        canvasWidthPx = canvasWidthPx,
        canvasHeightPx = canvasHeightPx,
        coroutineScope = coroutineScope,
        onScaleChanged = onScaleChanged,
        onDetectBubbles = onDetectBubbles,
    )

    DisposableEffect(raster) {
        onDispose {
            val currentBitmap = raster.bitmapState
            val cachedBitmap = PdfThumbnailCache.get(targetPageId)
            if (currentBitmap != null && !currentBitmap.isRecycled && currentBitmap !== cachedBitmap) {
                safeRecyclePdfBitmap(currentBitmap)
            }
            safeRecyclePdfBitmap(bubbles.expandedBubbleRender?.bitmap)
        }
    }
}

@Composable
private fun PdfPageMarkEffects(
    pageIndex: Int,
    virtualPage: VirtualPage?,
    showAllTextHighlights: Boolean,
    onHighlightLoading: (Boolean) -> Unit,
    searchQuery: String,
    searchResultToHighlight: SearchResult?,
    isScrolling: Boolean,
    onSearchHighlightCenterCalculated: ((Float) -> Unit)?,
    userHighlights: List<PdfUserHighlight>,
    pdfDocumentItem: ReaderDocument,
    raster: PdfPageRaster,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    camera: PdfPageCamera,
    marks: PdfPageMarks,
    effectiveScale: Float,
) {
    val density = LocalDensity.current
    val linkVerticalPaddingPx = remember(density) { with(density) { 10.dp.toPx().toInt() } }

    marks.HighlightEffects(
        raster = raster,
        pdfDocumentItem = pdfDocumentItem,
        pageIndex = pageIndex,
        virtualPage = virtualPage,
        isPdfPage = isPdfPage,
        pdfPageIndex = pdfPageIndex,
        camera = camera,
        effectiveScale = effectiveScale,
        isScrolling = isScrolling,
        userHighlights = userHighlights,
        showAllTextHighlights = showAllTextHighlights,
        onHighlightLoading = onHighlightLoading,
    )

    marks.LinkAndImageEffect(
        raster = raster,
        pdfDocumentItem = pdfDocumentItem,
        pageIndex = pageIndex,
        virtualPage = virtualPage,
        isPdfPage = isPdfPage,
        pdfPageIndex = pdfPageIndex,
        linkVerticalPaddingPx = linkVerticalPaddingPx,
    )

    marks.SearchEffect(
        raster = raster,
        pdfDocumentItem = pdfDocumentItem,
        pageIndex = pageIndex,
        virtualPage = virtualPage,
        isPdfPage = isPdfPage,
        pdfPageIndex = pdfPageIndex,
        searchQuery = searchQuery,
        searchResultToHighlight = searchResultToHighlight,
        onSearchHighlightCenterCalculated = onSearchHighlightCenterCalculated,
    )
}

@Composable
private fun PdfPageTileLifecycle(
    pageIndex: Int,
    virtualPage: VirtualPage?,
    spreadCameraProvider: (() -> PdfSpreadCameraContext?)?,
    isScrolling: Boolean,
    isVerticalScroll: Boolean,
    visibleScreenRect: () -> IntRect?,
    isVisible: Boolean,
    isActivePage: Boolean,
    isAutoScrollPlaying: Boolean,
    pdfDocumentItem: ReaderDocument,
    raster: PdfPageRaster,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    effectiveScale: Float,
    effectiveOffset: Offset,
    centeringOffsetX: Float,
    centeringOffsetY: Float,
    canvasWidthPx: MutableFloatState,
    canvasHeightPx: MutableFloatState,
    needsTilingNow: Boolean,
    shouldPauseHighResTileRendering: Boolean,
    tileCleanupScope: CoroutineScope,
) {
    LaunchedEffect(raster, isVisible, isVerticalScroll) {
        if (!isVisible && !isVerticalScroll) {
            if (raster.bitmapState != null) {
                Timber.d("Page $pageIndex hidden. Releasing bitmap to save memory.")
                raster.bitmapState = null
            }
        }
    }

    raster.TileEffect(
        pdfDocumentItem = pdfDocumentItem,
        pageIndex = pageIndex,
        virtualPage = virtualPage,
        isPdfPage = isPdfPage,
        pdfPageIndex = pdfPageIndex,
        needsTilingNow = needsTilingNow,
        canvasWidthPx = canvasWidthPx,
        canvasHeightPx = canvasHeightPx,
        centeringOffsetX = centeringOffsetX,
        centeringOffsetY = centeringOffsetY,
        isVerticalScroll = isVerticalScroll,
        isActivePage = isActivePage,
        spreadCameraProvider = spreadCameraProvider,
        visibleScreenRect = visibleScreenRect,
        effectiveScale = effectiveScale,
        effectiveOffset = effectiveOffset,
        isScrolling = isScrolling,
        isAutoScrollPlaying = isAutoScrollPlaying,
        shouldPauseHighResTileRendering = shouldPauseHighResTileRendering,
        coroutineScope = tileCleanupScope,
    )
}

@Composable
private fun Modifier.pdfPageInput(
    pageIndex: Int,
    onScaleChanged: (Float) -> Unit,
    onPreSingleTap: ((Offset) -> Boolean)?,
    onSingleTap: (Offset?) -> Unit,
    selectionDismissal: PdfSelectionDismissal,
    onRichTextTap: ((pageIndex: Int, xInBitmapPx: Float, yInBitmapPx: Float, bitmapWidthPx: Float, bitmapHeightPx: Float) -> Boolean)?,
    onLinkClicked: (String) -> Unit,
    onInternalLinkClicked: (Int) -> Unit,
    onTwoFingerSwipe: (direction: Int) -> Unit,
    isZoomEnabled: Boolean,
    isScrolling: Boolean,
    isVerticalScroll: Boolean,
    visualScaleProvider: () -> Float,
    onDoubleTap: ((Offset) -> Unit)?,
    onDoubleTapDragZoomStart: ((Offset) -> Unit)?,
    onDoubleTapDragZoom: ((Offset, Float) -> Unit)?,
    onDoubleTapDragZoomEnd: (() -> Unit)?,
    doubleTapReaderCoordinates: (() -> LayoutCoordinates?)?,
    isEditMode: Boolean,
    drawingState: PdfDrawingState?,
    onDrawStart: (PdfPoint, Boolean) -> Unit,
    onDraw: (PdfPoint, Boolean) -> Unit,
    onDrawEnd: () -> Unit,
    selectedTool: InkType,
    isScrollLocked: Boolean,
    isBubbleZoomModeActive: Boolean,
    isStylusOnlyMode: Boolean,
    stylusButtonHovering: Boolean,
    isHighlighterSnapEnabled: Boolean,
    onNoteRequested: (String?) -> Unit,
    pdfDocumentItem: ReaderDocument,
    raster: PdfPageRaster,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    camera: PdfPageCamera,
    words: PdfPageWordSelection,
    motion: PdfPageMotion,
    stroke: PdfPageStroke,
    marks: PdfPageMarks,
    bubbles: PdfPageBubbles,
    canvasWidthPx: MutableFloatState,
    canvasHeightPx: MutableFloatState,
    coroutineScope: CoroutineScope,
    centeringOffsetXState: State<Float>,
    centeringOffsetYState: State<Float>,
    contentToScreenCoordinates: (Offset) -> Offset,
    inputScale: Float,
    inputOffset: Offset,
): Modifier {
    val context = LocalContext.current
    val viewConfiguration = LocalViewConfiguration.current
    val density = LocalDensity.current
    val currentVisualScale by rememberUpdatedState(visualScaleProvider)
    val handleTouchPx = remember(density) {
        derivedStateOf { with(density) { 32.dp.toPx() / currentVisualScale() } }
    }
    val bubbleTapSlopPx = with(density) { 18.dp.toPx() }
    val pageLinks = marks.pageLinks
    val userHighlightScreenRects = marks.userHighlightScreenRects
    val screenToContentCoordinates: (Offset) -> Offset = { screenOffset ->
        pdfPageScreenToContentPoint(
            screen = screenOffset,
            canvasWidth = canvasWidthPx.floatValue,
            canvasHeight = canvasHeightPx.floatValue,
            pageCentering = Offset(centeringOffsetXState.value, centeringOffsetYState.value),
            cameraScale = inputScale,
            cameraOffset = inputOffset,
        )
    }
    return this
        .onGloballyPositioned { motion.layoutCoordinates = it }
        .pdfSelectionInput(
            pageIndex = pageIndex,
            isVerticalScroll = isVerticalScroll,
            isEditMode = isEditMode,
            pdfDocumentItem = pdfDocumentItem,
            raster = raster,
            context = context,
            viewConfiguration = viewConfiguration,
            coroutineScope = coroutineScope,
            motion = motion,
            camera = camera,
            isPdfPage = isPdfPage,
            pdfPageIndex = pdfPageIndex,
            handleTouchWidthPxState = handleTouchPx,
            handleTouchHeightPxState = handleTouchPx,
            words = words,
            centeringOffsetXState = centeringOffsetXState,
            centeringOffsetYState = centeringOffsetYState,
            inputScale = inputScale,
            inputOffset = inputOffset,
            screenToContentCoordinates = screenToContentCoordinates,
            contentToScreenCoordinates = contentToScreenCoordinates,
        )
        .pdfTapInput(
            pageIndex = pageIndex,
            onScaleChanged = onScaleChanged,
            selectionDismissal = selectionDismissal,
            onLinkClicked = onLinkClicked,
            onInternalLinkClicked = onInternalLinkClicked,
            isZoomEnabled = isZoomEnabled,
            isVerticalScroll = isVerticalScroll,
            doubleTapReaderCoordinates = doubleTapReaderCoordinates,
            isEditMode = isEditMode,
            selectedTool = selectedTool,
            isScrollLocked = isScrollLocked,
            isStylusOnlyMode = isStylusOnlyMode,
            onNoteRequested = onNoteRequested,
            pdfDocumentItem = pdfDocumentItem,
            raster = raster,
            density = density,
            viewConfiguration = viewConfiguration,
            coroutineScope = coroutineScope,
            motion = motion,
            camera = camera,
            onSingleTap = onSingleTap,
            onRichTextTap = onRichTextTap,
            onPreSingleTap = onPreSingleTap,
            onDoubleTap = onDoubleTap,
            onDoubleTapDragZoomStart = onDoubleTapDragZoomStart,
            onDoubleTapDragZoom = onDoubleTapDragZoom,
            onDoubleTapDragZoomEnd = onDoubleTapDragZoomEnd,
            pdfPageIndex = if (isPdfPage) pdfPageIndex else null,
            centeringOffsetXState = centeringOffsetXState,
            centeringOffsetYState = centeringOffsetYState,
            words = words,
            inputScale = inputScale,
            screenToContentCoordinates = screenToContentCoordinates,
            bubbles = bubbles,
            isBubbleZoomModeActive = isBubbleZoomModeActive,
            bubbleTapSlopPx = bubbleTapSlopPx,
            pageLinks = pageLinks,
            userHighlightScreenRects = userHighlightScreenRects,
            marks = marks,
        )
        .pdfPanInput(
            pageIndex = pageIndex,
            onScaleChanged = onScaleChanged,
            isZoomEnabled = isZoomEnabled,
            isVerticalScroll = isVerticalScroll,
            isEditMode = isEditMode,
            isScrollLocked = isScrollLocked,
            viewConfiguration = viewConfiguration,
            coroutineScope = coroutineScope,
            motion = motion,
            camera = camera,
            onTwoFingerSwipe = onTwoFingerSwipe,
            words = words,
            raster = raster,
        )
        .pdfInkInput(
            pageIndex = pageIndex,
            isVerticalScroll = isVerticalScroll,
            isEditMode = isEditMode,
            drawingState = drawingState,
            onDrawStart = onDrawStart,
            onDraw = onDraw,
            onDrawEnd = onDrawEnd,
            selectedTool = selectedTool,
            isStylusOnlyMode = isStylusOnlyMode,
            stylusButtonHovering = stylusButtonHovering,
            isHighlighterSnapEnabled = isHighlighterSnapEnabled,
            viewConfiguration = viewConfiguration,
            coroutineScope = coroutineScope,
            motion = motion,
            stroke = stroke,
            isScrolling = isScrolling,
            screenToContentCoordinates = screenToContentCoordinates,
            raster = raster,
        )
}
