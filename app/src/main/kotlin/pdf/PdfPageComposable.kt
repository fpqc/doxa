package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.ReaderTheme
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.ml.SpeechBubble
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import timber.log.Timber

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
    val ink = PdfPageInk(
        isEditMode, drawingState, selectedTool, activeToolThickness, eraserToolThickness, isStylusOnlyMode,
        stylusButtonHovering, isHighlighterSnapEnabled,
    )
    val actions = PdfPageActions(
        onWordSelectedForAiDefinition, onTranslateText, onSearchText, onLinkClicked, onInternalLinkClicked,
        onHighlightAdd, onHighlightUpdate, onHighlightDelete, onNoteRequested, onTts, customHighlightColors,
        onPaletteClick,
    )
    val boxes = PdfPageBoxes(
        selectedTextBoxId, onTextBoxChange, onTextBoxSelect, onTextBoxMenuAction, textBoxState,
    )
    val pdfDocumentItem = pdfDocument.item
    val targetPageId = remember(documentKey, virtualPage, pageIndex) {
        pdfRenderPageId(documentKey, pageIndex, virtualPage)
    }
    val raster = remember(targetPageId, pdfDocumentItem) { PdfPageRaster(targetPageId) }
    val density = LocalDensity.current
    // Retire taps, flings and animation callbacks with the source page. Tile recycling
    // runs in the render batch’s finally block, even on page replacement.
    val coroutineScope = raster.rememberInputScope()
    val slotCoordinates = remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    val motion = remember(raster) { PdfPageMotion(slotCoordinates) }

    // True while an ink stroke is being drawn. High-res tile rendering freezes
    // for the duration: zoomed pages render up to PDF_MAX_VISIBLE_TILE_COUNT
    // tiles per page through one serialized pdfium mutex, and that churn made
    // strokes lag (worst in 2-page spread mode where both pages tile).
    val stroke = remember(raster) { PdfPageStroke() }
    val camera = remember(raster) {
        PdfPageCamera(initialPdfPageCamera(isZoomEnabled, isVerticalScroll, isScrollLocked, lockedState))
    }
    val shouldPauseHighResTileRendering = pausePdfHighResTiles(
        isScrolling, isVerticalScroll, motion, stroke,
    )
    PdfPageCameraUpdates(
        pageIndex, onScaleChanged, isZoomEnabled, zoomResetViewport, isVerticalScroll, zoomResets,
        isScrollLocked, lockedState, onZoomAndPanChanged, pdfDocumentItem, targetPageId, camera,
    )

    val effectiveScale = if (isZoomEnabled && !isVerticalScroll) camera.scale else externalScale

    val isPdfPage = virtualPage == null || virtualPage is VirtualPage.PdfPage
    val pdfPageIndex = (virtualPage as? VirtualPage.PdfPage)?.pdfIndex ?: pageIndex

    val words = remember(raster) { PdfPageWordSelection() }

    val needsTilingNow = shouldRenderPdfHighResTiles(
        effectiveScale, raster.actualBitmapWidthPx, raster.actualBitmapHeightPx, isVerticalScroll, isActivePage,
    )
    val canvasWidthPx = remember { mutableFloatStateOf(0f) }
    val canvasHeightPx = remember { mutableFloatStateOf(0f) }
    val localCamera = camera.takeIf { isZoomEnabled && !isVerticalScroll }
    val geometry = remember(raster, localCamera) {
        PdfPageGeometry(canvasWidthPx, canvasHeightPx, raster, localCamera)
    }

    val bubbles = remember(raster) { PdfPageBubbles() }
    PdfPageBubbleLifecycle(
        onScaleChanged, isZoomEnabled, isVerticalScroll, isScrollLocked, isActivePage,
        isBubbleZoomModeActive, onDetectBubbles, pdfDocumentItem, targetPageId, raster, isPdfPage,
        pdfPageIndex, camera, bubbles, canvasWidthPx, canvasHeightPx, coroutineScope,
    )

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

    PdfPageTileLifecycle(
        pageIndex, virtualPage, spreadCameraProvider, isScrolling, isVerticalScroll,
        visibleScreenRect, isVisible, isActivePage, isAutoScrollPlaying, pdfDocumentItem, raster,
        isPdfPage, pdfPageIndex, effectiveScale, geometry.inputOffset,
        geometry.centeringOffsetXState.value, geometry.centeringOffsetYState.value,
        canvasWidthPx, canvasHeightPx, needsTilingNow,
        shouldPauseHighResTileRendering,
    )

    BoxWithConstraints(
        modifier = modifier.pdfPageInput(
            pageIndex, onScaleChanged, onPreSingleTap, onSingleTap, selectionDismissal, onRichTextTap,
            actions.onLinkClicked, actions.onInternalLinkClicked, onTwoFingerSwipe, isZoomEnabled, isScrolling,
            isVerticalScroll, visualScaleProvider, onDoubleTap,
            doubleTapReaderCoordinates, ink.isEditMode,
            ink.drawingState, onDrawStart, onDraw, onDrawEnd, ink.selectedTool, isScrollLocked,
            isBubbleZoomModeActive, ink.isStylusOnlyMode, ink.stylusButtonHovering, ink.isHighlighterSnapEnabled,
            actions.onNoteRequested, pdfDocumentItem, raster, isPdfPage, pdfPageIndex, camera, words, motion,
            stroke, marks, bubbles, canvasWidthPx, canvasHeightPx, coroutineScope,
            geometry,
        ),
        contentAlignment = Alignment.Center
    ) {
        PdfPageCameraEffects(
            pageIndex, onScaleChanged, externalScale, isZoomEnabled, zoomResetViewport, isVerticalScroll,
            ink.isEditMode, ink.selectedTool, richTextController, isScrollLocked, lockedState, density, camera,
            raster,
        )
        PdfPageSpeechEffect(
            pageIndex, virtualPage, ttsHighlightData, lazyListState, isVerticalScroll,
            onTtsHighlightCenterCalculated, pdfDocumentItem, camera, isPdfPage, pdfPageIndex, raster,
        )
        PdfPageContent(
            pageIndex, totalPages, virtualPage, externalScale, showAllTextHighlights, searchHighlightMode,
            isBookmarked, onBookmarkClick, placeholderBitmap, isScrolling, isVerticalScroll,
            showPageNumberOverlay, visualScaleProvider, activeTheme, activeTextureAlpha, excludeImages,
            reverseColorMode, pageAnnotations, richTextController, textBoxes, onTextBoxDragStart,
            onTextBoxDrag, onTextBoxDragEnd, onTextBoxDragCancel, onDragPageTurn, draggingBoxId, isVisible,
            isActivePage, isBubbleZoomModeActive, geometry, raster, camera, marks, words, motion, bubbles,
            ink, actions, boxes, coroutineScope, targetPageId, pdfDocumentItem, isPdfPage, pdfPageIndex,
            effectiveScale, needsTilingNow, shouldPauseHighResTileRendering,
        )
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
    geometry: PdfPageGeometry,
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
            centeringOffsetXState = geometry.centeringOffsetXState,
            centeringOffsetYState = geometry.centeringOffsetYState,
            inputScale = geometry.inputScale,
            inputOffset = geometry.inputOffset,
            screenToContentCoordinates = geometry::screenToContent,
            contentToScreenCoordinates = geometry::contentToScreen,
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
            pdfPageIndex = if (isPdfPage) pdfPageIndex else null,
            centeringOffsetXState = geometry.centeringOffsetXState,
            centeringOffsetYState = geometry.centeringOffsetYState,
            words = words,
            inputScale = geometry.inputScale,
            screenToContentCoordinates = geometry::screenToContent,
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
            screenToContentCoordinates = geometry::screenToContent,
            raster = raster,
        )
}
