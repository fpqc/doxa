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

import android.annotation.SuppressLint
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.ml.SpeechBubble
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.ReaderTheme
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.shared.pdf.PdfPageBounds
import io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode
import io.github.fpqc.doxa.shared.pdf.SHARED_PDF_INK_MIN_SAMPLE_DISTANCE_PX
import io.github.fpqc.doxa.shared.pdf.SharedPdfInkSample
import io.github.fpqc.doxa.shared.pdf.calculatePdfVerticalPageLayoutPx
import io.github.fpqc.doxa.shared.pdf.isSharedPdfTextBoxTapHit
import io.github.fpqc.doxa.shared.pdf.pdfVerticalPageGapDp
import io.github.fpqc.doxa.shared.pdf.sharedPdfInkEventTimeOrigin
import io.github.fpqc.doxa.shared.pdf.sharedPdfInkSamplesForChange
import io.github.fpqc.doxa.shared.pdf.sharedPdfIsEraserOverride
import io.github.fpqc.doxa.shared.sharedPdfStylusBarrelPressed
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import timber.log.Timber

internal const val SCROLL_BOUNDS_TAG = "PdfScrollBounds"

/** A measure/place pass slower than this is worth a log line. */
private const val PDF_SLOW_LAYOUT_THRESHOLD_MS = 2f

/**
 * Largest height a single page item may request. Compose packs both constraint dimensions
 * into 31 bits and treats any value >= 262143 as unrepresentable, so measuring a page
 * taller than this throws "Can't represent a ... in Constraints" from the measure pass.
 * A malformed PDF (e.g. a page whose width/height ratio is ~1/775) can produce such a
 * height, and one bad page must not crash the whole reader.
 */
private const val MAX_PAGE_ITEM_HEIGHT_PX = 262_142

@Stable
class VerticalPdfReaderState {
    var currentPage by mutableIntStateOf(0)
        internal set

    private var authoritativeCurrentPageIndex = 0

    var firstVisiblePage by mutableIntStateOf(0)
        internal set

    var lastVisiblePage by mutableIntStateOf(0)
        internal set

    internal var scrollToPageHandler: (suspend (Int) -> Unit)? = null
    internal var snapToPageHandler: (suspend (Int) -> Unit)? = null
    internal var scrollByHandler: (suspend (Float) -> Unit)? = null
    internal var scrollToTopHandler: (suspend () -> Unit)? = null
    internal var scrollToBottomHandler: (suspend () -> Unit)? = null

    internal fun latestCurrentPage(): Int = authoritativeCurrentPageIndex

    internal fun updateAuthoritativeCurrentPage(pageIndex: Int) {
        if (pageIndex < 0) return
        authoritativeCurrentPageIndex = pageIndex
        if (currentPage != pageIndex) {
            currentPage = pageIndex
        }
    }

    suspend fun scrollToPage(pageIndex: Int) {
        scrollToPageHandler?.invoke(pageIndex)
    }

    suspend fun snapToPage(pageIndex: Int) {
        snapToPageHandler?.invoke(pageIndex)
    }

    suspend fun scrollBy(delta: Float) {
        scrollByHandler?.invoke(delta)
    }

    suspend fun scrollToTop() {
        scrollToTopHandler?.invoke()
    }

    suspend fun scrollToBottom() {
        scrollToBottomHandler?.invoke()
    }
}

@Composable
fun rememberVerticalPdfReaderState(): VerticalPdfReaderState {
    return remember { VerticalPdfReaderState() }
}

internal data class PdfPageLayout(
    val index: Int,
    val yPx: Int,
    val heightPx: Int,
    val widthPx: Int,
    val widthDp: Dp,
    val heightDp: Dp
) {
    val y: Float
        get() = yPx.toFloat()

    val height: Float
        get() = heightPx.toFloat()

    val width: Float
        get() = widthPx.toFloat()
}

internal data class PdfVerticalPagePosition(
    val index: Int,
    val top: Float,
    val height: Float,
)

/**
 * Pages intersecting `[searchTop, searchBottom]`, in document pixels.
 *
 * Pages are laid out top to bottom in index order, so the intersecting set is contiguous and a
 * binary search finds its start. Returned in layout order, which the reader's `Layout` relies on.
 */
internal fun pdfVisibleVerticalPages(
    layoutInfo: List<PdfPageLayout>,
    searchTop: Float,
    searchBottom: Float,
): List<PdfPageLayout> {
    if (layoutInfo.isEmpty() || searchBottom <= searchTop) return emptyList()

    var start = 0
    var end = layoutInfo.size
    while (start < end) {
        val mid = (start + end) / 2
        val page = layoutInfo[mid]
        if (page.y + page.height < searchTop) start = mid + 1 else end = mid
    }
    start = start.coerceIn(layoutInfo.indices)
    // The search can land on the first page *after* the window; step back onto the page that
    // straddles searchTop.
    while (start > 0 && layoutInfo[start - 1].y + layoutInfo[start - 1].height >= searchTop) {
        start--
    }

    val result = ArrayList<PdfPageLayout>()
    for (i in start until layoutInfo.size) {
        val page = layoutInfo[i]
        if (page.y > searchBottom) break
        result.add(page)
    }
    return result
}

internal /**
 * The page occupying the largest share of the viewport.
 *
 * Pages are laid out top to bottom in index order, so the candidates are contiguous: any page fully
 * above the viewport scores zero and any page fully below it scores zero. That makes a bounded scan
 * from the binary-search insertion point sufficient, which matters because this runs while the
 * camera moves. A full `maxByOrNull` over every page was O(pageCount) per frame.
 */
fun mostVisiblePdfVerticalPageIndex(
    pages: List<PdfVerticalPagePosition>,
    panY: Float,
    zoom: Float,
    screenHeight: Float,
): Int? {
    if (pages.isEmpty()) return null
    val safeZoom = zoom.takeIf { it.isFinite() && it > 0f } ?: 1f
    val realViewportTop = -panY / safeZoom
    val realViewportBottom = (-panY + screenHeight) / safeZoom

    // First page whose bottom edge is past the top of the viewport.
    var start = 0
    var end = pages.size
    while (start < end) {
        val mid = (start + end) / 2
        if (pages[mid].top + pages[mid].height < realViewportTop) start = mid + 1 else end = mid
    }

    var bestIndex: Int? = null
    var bestVisible = 0f
    var index = start
    while (index < pages.size) {
        val page = pages[index]
        if (page.top > realViewportBottom) break
        val visible = minOf(page.top + page.height, realViewportBottom) -
            maxOf(page.top, realViewportTop)
        if (visible > bestVisible) {
            bestVisible = visible
            bestIndex = page.index
        }
        index++
    }
    // Nothing intersects the viewport (possible mid-relayout): fall back to the page at the
    // viewport's top edge so the reported page still tracks the camera.
    return bestIndex ?: pages[start.coerceIn(pages.indices)].index
}

private data class DividerLayout(val yPx: Int, val widthPx: Int, val heightPx: Int) {
    val y: Float
        get() = yPx.toFloat()

    val width: Float
        get() = widthPx.toFloat()

    val height: Float
        get() = heightPx.toFloat()
}

/** Page-sized transparent overlay for ink selection (drawn in doc px). */
internal data class PdfSelectionOverlayLayout(val widthPx: Int, val heightPx: Int, val yPx: Int)

@Suppress("UnusedVariable")
@SuppressLint("UnusedBoxWithConstraintsScope", "BinaryOperationInTimber")
@OptIn(FlowPreview::class)
@Composable
internal fun PdfVerticalReader(
    modifier: Modifier = Modifier,
    state: VerticalPdfReaderState,
    pdfDocument: StableHolder<ReaderDocument>,
    documentKey: String,
    activeTheme: ReaderTheme,
    activeTextureAlpha: Float = 0.55f,
    excludeImages: Boolean = false,
    reverseColorMode: PdfReverseColorMode = PdfReverseColorMode.RGB,
    totalPages: Int,
    virtualPages: List<VirtualPage> = emptyList(),
    pageAspectRatios: StableHolder<List<Float>>,
    headerHeight: Dp,
    footerHeight: Dp,
    onZoomChange: (Float) -> Unit,
    /**
     * Whether [onZoomAndPanChanged] has a consumer.
     *
     * The vertical reader owns its camera outright, so the host's camera mirror is only needed by
     * callers that read it back - currently the pagination spread/page camera. Reporting every frame
     * regardless costs two snapshot writes at host scope for values nobody reads.
     */
    reportsCameraToHost: Boolean = false,
    onPageClick: () -> Unit,
    showAllTextHighlights: Boolean,
    onHighlightLoading: (Boolean) -> Unit,
    searchQuery: String,
    searchHighlightMode: SearchHighlightMode,
    searchResultToHighlight: SearchResult?,
    onWordSelectedForAiDefinition: (String) -> Unit,
    onTranslateText: (String) -> Unit,
    onSearchText: (String) -> Unit,
    ttsHighlightData: TtsHighlightData?,
    ttsReadingPage: Int?,
    onLinkClicked: (String) -> Unit,
    onInternalLinkClicked: (Int) -> Unit,
    bookmarks: StableHolder<Set<PdfBookmark>>,
    onBookmarkClick: (Int) -> Unit,
    isEditMode: Boolean = false,
    allAnnotations: () -> Map<Int, List<PdfAnnotation>> = { emptyMap() },
    drawingState: PdfDrawingState,
    onDrawStart: (Int, PdfPoint, Boolean) -> Unit,
    onDraw: (Int, PdfPoint, Boolean) -> Unit,
    onDrawEnd: () -> Unit,
    selectedTool: InkType,
    richTextController: RichTextController? = null,
    textBoxes: List<PdfTextBox> = emptyList(),
    textBoxesByPage: Map<Int, List<PdfTextBox>> = emptyMap(),
    selectedTextBoxId: String? = null,
    onTextBoxChange: (PdfTextBox) -> Unit = {},
    onTextBoxSelect: (String) -> Unit = {},
    onTextBoxMenuAction: (PdfTextBoxMenuAction) -> Unit = {},
    textBoxState: PdfViewerTextBoxSurfaceState,
    /**
     * Currently retired page editor: taps in TEXT mode create a text box at
     * the tap instead of focusing page rich text. Relative 0..1 coords.
     */
    onTextBoxCreateAt: (pageIndex: Int, xRel: Float, yRel: Float) -> Unit = { _, _, _ -> },
    dragClearancePx: Float = 0f,
    reserveDragKeyboard: Boolean = false,
    onTextBoxMoved: (String, Int, Rect) -> Unit = { _, _, _ -> },
    isAutoScrollPlaying: Boolean = false,
    isAutoScrollTempPaused: Boolean = false,
    isScrollLocked: Boolean = false,
    autoScrollSpeed: Float = 1.0f,
    onInteractionListener: () -> Unit = {},
    isStylusOnlyMode: Boolean = false,
    stylusButtonHovering: Boolean = false,
    isHighlighterSnapEnabled: Boolean = false,
    userHighlights: List<PdfUserHighlight> = emptyList(),
    userHighlightsByPage: Map<Int, List<PdfUserHighlight>> = emptyMap(),
    onHighlightAdd: (Int, Pair<Int, Int>, String, PdfHighlightColor, HighlightStyle) -> Unit = { _,_,_,_,_ -> },
    onHighlightUpdate: (String, PdfHighlightColor, HighlightStyle?) -> Unit = { _,_,_ -> },
    onHighlightDelete: (String) -> Unit = {},
    onNoteRequested: (String?) -> Unit = {},
    onTts: (Int, Int) -> Unit = { _, _ -> },
    activeToolThickness: Float = 0f,
    eraserToolThickness: Float = 0f,
    customHighlightColors: Map<PdfHighlightColor, Color> = emptyMap(),
    onPaletteClick: () -> Unit = {},
    lockedState: Triple<Float, Float, Float>? = null,
    onZoomAndPanChanged: ((Float, Offset) -> Unit)? = null,
    zoomResets: PdfZoomResets? = null,
    isBubbleZoomModeActive: Boolean = false,
    showPageGap: Boolean = true,
    showPageNumberOverlay: Boolean = true,
    onDetectBubbles: suspend (Int, Bitmap) -> List<SpeechBubble> = { _, _ -> emptyList() },
    // Ink selection editing (SELECT tool).
    inkSelection: PdfInkSelection = PdfInkSelection(),
    isSelectionTransformActive: Boolean = false,
    activeSelectionRotationDegrees: Float? = null,
    onSelectionTapResult: (pageIndex: Int, annotationId: String?) -> Unit = { _, _ -> },
    onSelectionLassoResult: (pageIndex: Int, annotationIds: Set<String>) -> Unit = { _, _ -> },
    onSelectionTransformStart: (pageIndex: Int) -> Unit = {},
    onSelectionTransformUpdate: (pageIndex: Int, transform: PdfSelectionTransform) -> Unit = { _, _ -> },
    onSelectionTransformEnd: (commit: Boolean) -> Unit = {},
    onSelectionDelete: () -> Unit = {},
    onSelectionDuplicate: () -> Unit = {},
    onSelectionColorLive: (androidx.compose.ui.graphics.Color) -> Unit = {},
    onSelectionStyleReverted: () -> Unit = {},
    onSelectionPaletteChange: (List<androidx.compose.ui.graphics.Color>) -> Unit = {},
    onSelectionThickness: (Float) -> Unit = {},
    onSelectionThicknessFinished: () -> Unit = {},
    onSelectionClear: () -> Unit = {},
    selectionEditColor: androidx.compose.ui.graphics.Color? = null,
    selectionEditThickness: Float = 0.008f,
    selectionThicknessRange: ClosedFloatingPointRange<Float> = 0.001f..0.015f,
    selectionPalette: List<androidx.compose.ui.graphics.Color> = emptyList(),
    // True when the text toolbar sits at the bottom (sticky bottom or
    // floating), so cursor-follow keeps the caret above the bar instead of
    // under it. False when top-anchored.
    textDockCoversBottom: Boolean = false,
) {
    DisposableEffect(state) {
        onDispose {
            state.scrollToPageHandler = null
            state.snapToPageHandler = null
            state.scrollByHandler = null
            state.scrollToTopHandler = null
            state.scrollToBottomHandler = null
        }
    }
    val ink = remember { PdfVerticalInk() }
    // A lasso abandoned by leaving annotation mode (back nav, toolbar
    // toggle) must not linger into the next session.
    LaunchedEffect(isEditMode) {
        if (!isEditMode) ink.selectLassoDocPoints = null
    }
    val isDarkMode = activeTheme.isDark || activeTheme.id == "reverse"
    val effectiveReverseColorMode = if (activeTheme.id == "reverse") {
        reverseColorMode
    } else {
        PdfReverseColorMode.RGB
    }
    val verticalPageBackgroundColor = remember(activeTheme) {
        resolvePdfVerticalPageBackgroundColor(activeTheme)
    }
    val readerRootCoordinates = remember { mutableStateOf<LayoutCoordinates?>(null) }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { readerRootCoordinates.value = it },
        contentAlignment = Alignment.TopStart
    ) {
        val imeInsets = WindowInsets.ime
        val density = LocalDensity.current
        val viewConfiguration = LocalViewConfiguration.current
        val ratios = pageAspectRatios.item
        val bookmarkSet = bookmarks.item
        val effectiveTextBoxesByPage = remember(textBoxes, textBoxesByPage) {
            textBoxesByPage.ifEmpty { textBoxes.groupBy { it.pageIndex } }
        }
        val effectiveUserHighlightsByPage = remember(userHighlights, userHighlightsByPage) {
            userHighlightsByPage.ifEmpty { userHighlights.groupBy { it.pageIndex } }
        }

        val scope = rememberCoroutineScope()

        val dividerHeightDp = pdfVerticalPageGapDp(showPageGap, 8.dp)
        val dividerHeightPx = with(density) { dividerHeightDp.toPx() }
        val dividerHeightPxInt = dividerHeightPx.roundToInt().coerceAtLeast(0)

        val layoutState = remember(ratios, constraints.maxWidth, constraints.maxHeight, density, showPageGap, dividerHeightPxInt) {
            data class LayoutResult(val pages: List<PdfPageLayout>, val totalHeight: Float)

            val verticalLayout = calculatePdfVerticalPageLayoutPx(
                pageAspectRatios = ratios,
                viewportWidthPx = constraints.maxWidth,
                viewportHeightPx = constraints.maxHeight,
                pageGapPx = dividerHeightPxInt,
                maxPageHeightPx = MAX_PAGE_ITEM_HEIGHT_PX
            )

            val pages = verticalLayout.pages.map { page ->
                PdfPageLayout(
                    index = page.pageIndex,
                    yPx = page.topPx,
                    heightPx = page.heightPx,
                    widthPx = page.widthPx,
                    widthDp = with(density) { page.widthPx.toDp() },
                    heightDp = with(density) { page.heightPx.toDp() }
                )
            }

            LayoutResult(pages, verticalLayout.totalHeightPx.toFloat())
        }

        val layoutInfo = layoutState.pages
        val layoutHeight = layoutState.totalHeight
        val screenWidthPx = constraints.maxWidth.toFloat()
        val screenHeightPx = constraints.maxHeight.toFloat()
        val fit = remember(ratios, screenWidthPx, screenHeightPx) {
            pdfVerticalFitZoomScale(
                pageAspectRatios = ratios,
                viewportWidthPx = screenWidthPx,
                viewportHeightPx = screenHeightPx,
            )
        }
        val camera = rememberPdfVerticalCamera(
            screenWidthPx, screenHeightPx, with(density) { headerHeight.toPx() },
            with(density) { footerHeight.toPx() }, layoutHeight, fit,
        )
        val fullPagePositions = remember(layoutInfo) {
            layoutInfo.map { page ->
                PdfVerticalPagePosition(
                    index = page.index,
                    top = page.y,
                    height = page.height,
                )
            }
        }
        val selectionDismissal = remember { PdfSelectionDismissal() }
        val drag = remember { PdfVerticalBoxDrag() }
        val imeBottom = imeInsets.getBottom(density)
        val oneHandZoomDistancePx = with(density) {
            PDF_ONE_HAND_ZOOM_DRAG_DISTANCE_FOR_DOUBLE_DP.dp.toPx()
        }
        val distance = rememberUpdatedState(oneHandZoomDistancePx)
        val locked = rememberUpdatedState(isScrollLocked)
        val changed = rememberUpdatedState(onZoomChange)
        val tapZoom = remember(camera) { PdfVerticalTapZoom(camera, scope, distance, locked, changed) }

        with(camera) {
            LaunchedEffect(constraints, density) {
                Timber.d(
                    "Screen Dims: width=$screenWidth, height=$screenHeight, constraints=$constraints"
                )
            }

            Timber.tag(SCROLL_BOUNDS_TAG)
                .d("Layout Recalculated. Page Count: ${layoutInfo.size}, TotalDocHeight: $totalDocHeight")

            ObserveCamera(
                state, documentKey, reportsCameraToHost, onZoomAndPanChanged, layoutInfo, fullPagePositions,
            )
            RestoreCamera(
                state, onZoomChange, isScrollLocked, lockedState, onZoomAndPanChanged, layoutInfo,
                layoutHeight,
            )
            BindScroll(
                state, pdfDocument, documentKey, onZoomChange, isScrollLocked, zoomResets, layoutInfo,
            )
            KeepDraggedBoxVisible(
                dragClearancePx, reserveDragKeyboard, drag, imeBottom, fullPagePositions,
            )
            AutoScroll(
                isAutoScrollPlaying, isAutoScrollTempPaused, autoScrollSpeed, onInteractionListener,
                fullPagePositions,
            )
            FollowCursor(
                isEditMode, selectedTool, richTextController, isScrollLocked, textDockCoversBottom, density,
                imeBottom, layoutInfo,
            )
            val globalDrawingModifier = globalDrawingModifier(
                isEditMode, allAnnotations, drawingState, onDrawStart, onDraw, onDrawEnd, selectedTool,
                isStylusOnlyMode, stylusButtonHovering, isHighlighterSnapEnabled, inkSelection,
                onSelectionTapResult, onSelectionLassoResult, onSelectionTransformStart,
                onSelectionTransformUpdate, onSelectionTransformEnd, layoutInfo, density, viewConfiguration,
                ink,
            )
            Box(
                modifier = gestureModifier(
                    state, onZoomChange, onPageClick, isEditMode, drawingState, selectedTool, isScrollLocked,
                    isStylusOnlyMode, isHighlighterSnapEnabled, showPageGap, verticalPageBackgroundColor,
                    density, viewConfiguration, scope, layoutInfo, fullPagePositions, selectionDismissal,
                    globalDrawingModifier, tapZoom,
                )
            ) {
                val cachedVisiblePages = remember { mutableStateOf<List<PdfPageLayout>>(emptyList()) }
                val visiblePages by remember(layoutInfo, screenHeight, textBoxes, drag.draggingBoxId) {
                    derivedStateOf {
                        val zoom = cameraZoom
                        val panY = cameraPanY

                        val viewportTop = -panY / zoom
                        val viewportBottom = (-panY + screenHeight) / zoom

                        // Prefetch window. Reads live fling velocity, which lives outside Compose state
                        // precisely so this recomputation does not invalidate on every fling frame: the
                        // window only needs to be right when it actually changes.
                        val window = pdfVerticalScrollPrefetchWindow(
                            viewportHeightPx = screenHeight,
                            flingVelocityYPxPerSec = flingVelocity.y,
                        )
                        val searchTop = viewportTop - window.behindPx
                        val searchBottom = viewportBottom + window.aheadPx

                        val baseVisiblePages = pdfVisibleVerticalPages(
                            layoutInfo = layoutInfo,
                            searchTop = searchTop,
                            searchBottom = searchBottom,
                        )

                        val draggedBox = textBoxes.find { it.id == drag.draggingBoxId }
                        val originPage = if (draggedBox != null) {
                            layoutInfo.find { it.index == draggedBox.pageIndex }
                        } else null

                        val finalPages =
                            if (originPage != null && baseVisiblePages.none { it.index == originPage.index }) {
                                (baseVisiblePages + originPage).sortedBy { it.index }
                            } else {
                                baseVisiblePages
                            }

                        val cached = cachedVisiblePages.value
                        val layoutMatches = cached.size == finalPages.size && cached.indices.all {
                            val cachedPage = cached[it]
                            val newPage = finalPages[it]
                            cachedPage.index == newPage.index &&
                                cachedPage.yPx == newPage.yPx &&
                                cachedPage.heightPx == newPage.heightPx &&
                                cachedPage.widthPx == newPage.widthPx
                        }

                        if (!layoutMatches) {
                            cachedVisiblePages.value = finalPages
                            frameStats.visiblePages(
                                PdfVerticalPerfLog.nowNanos(),
                                finalPages.size,
                            )
                            PdfVerticalPerfLog.d(
                                "visible-pages count=${finalPages.size} ahead=${PdfVerticalPerfLog.f(window.aheadPx)} " +
                                    "behind=${PdfVerticalPerfLog.f(window.behindPx)} " +
                                    "draggingBox=${draggedBox != null} zoom=${PdfVerticalPerfLog.f(zoom)} " +
                                    "panY=${PdfVerticalPerfLog.f(panY)} flingV=${PdfVerticalPerfLog.f(flingVelocity.y)}"
                            )
                            finalPages
                        } else {
                            cached
                        }
                    }
                }

                // Single owner of the authoritative current page.
                //
                // This used to run twice per camera change: once inside commitRenderedCamera and once
                // here. commitRenderedCamera is on the fling frame path, so the duplicate meant an
                // O(pageCount) walk plus a state write per frame for a value that only matters once the
                // camera settles. It now runs only here, and the walk itself is a bounded scan from a
                // binary search rather than a pass over every page.
                LaunchedEffect(visiblePages, fullPagePositions, screenHeight, isResizing) {
                    snapshotFlow {
                        Pair(cameraPanY, cameraZoom)
                    }.collectLatest { (panY, zoom) ->
                        if (!isResizing && visiblePages.isNotEmpty()) {
                            val safeZoom = zoom.takeIf { it.isFinite() && it > 0f } ?: 1f
                            val range = pdfViewportPages(visiblePages, -panY / safeZoom, (screenHeight - panY) / safeZoom)
                            state.firstVisiblePage = range.first
                            state.lastVisiblePage = range.last
                            val mostVisibleIndex = mostVisiblePdfVerticalPageIndex(
                                pages = fullPagePositions,
                                panY = panY,
                                zoom = safeZoom,
                                screenHeight = screenHeight,
                            )
                            if (mostVisibleIndex != null && mostVisibleIndex != state.currentPage) {
                                PdfVerticalPerfLog.d(
                                    "current-page-change from=${state.currentPage} to=$mostVisibleIndex " +
                                        "panY=${PdfVerticalPerfLog.f(panY)} zoom=${PdfVerticalPerfLog.f(zoom)}"
                                )
                            }
                            mostVisibleIndex?.let(state::updateAuthoritativeCurrentPage)
                        }
                    }
                }

                Layout(
                    content = {
                        visiblePages.forEach { page ->
                            key(documentKey, page.index) {
                                val isBookmarked by remember(bookmarkSet, page.index) {
                                    derivedStateOf {
                                        bookmarkSet.any { it.pageIndex == page.index }
                                    }
                                }

                                val visibleScreenRectLambda = remember(page, screenWidth, screenHeight) {
                                    {
                                        val zoom = cameraZoom
                                        val panX = cameraPanX
                                        val panY = cameraPanY

                                        val viewportLeft = -panX / zoom
                                        val viewportTop = -panY / zoom
                                        val viewportRight = (-panX + screenWidth) / zoom
                                        val viewportBottom = (-panY + screenHeight) / zoom

                                        val pageLeft = 0f
                                        val pageRight = page.width
                                        val pageTop = page.y
                                        val pageBottom = page.y + page.height

                                        val visibleLeft = max(viewportLeft, pageLeft)
                                        val visibleTop = max(viewportTop, pageTop)
                                        val visibleRight = min(viewportRight, pageRight)
                                        val visibleBottom = min(viewportBottom, pageBottom)

                                        if (visibleLeft < visibleRight && visibleTop < visibleBottom) {
                                            val localLeft = (visibleLeft - pageLeft).toInt()
                                            val localTop = (visibleTop - pageTop).toInt()
                                            val localRight = (visibleRight - pageLeft).toInt()
                                            val localBottom = (visibleBottom - pageTop).toInt()

                                            val result = androidx.compose.ui.unit.IntRect(
                                                left = localLeft,
                                                top = localTop,
                                                right = localRight,
                                                bottom = localBottom
                                            )
                                            result
                                        } else {
                                            null
                                        }
                                    }
                                }

                                val pageTtsData =
                                    if (ttsReadingPage == page.index) ttsHighlightData else null

                                val searchResultForPage =
                                    if (searchResultToHighlight?.locationInSource == page.index) {
                                        searchResultToHighlight
                                    } else {
                                        null
                                    }

                                val onDrawStartLambda = remember(page.index, onDrawStart) {
                                    { point: PdfPoint, isEraserOverride: Boolean ->
                                        onDrawStart(page.index, point, isEraserOverride)
                                    }
                                }

                                val currentOnDraw by rememberUpdatedState(onDraw)
                                val onDrawLambda = remember(page.index) {
                                    { point: PdfPoint, isEraserOverride: Boolean ->
                                        currentOnDraw(page.index, point, isEraserOverride)
                                    }
                                }

                                val onSingleTapLambda = remember(onPageClick) {
                                    { _: Offset? ->
                                        if (!selectionDismissal.dismiss()) onPageClick()
                                        Unit
                                    }
                                }

                                // TEXT tool tap (no box selected): page rich text is
                                // retired, so a tap inside the editor rect creates
                                // a text box at the tap. bitmap space maps 1:1 to
                                // relative page coords; only the 10%/8% margins
                                // come off. A tap on a text box (full padded frame
                                // plus finger slop, shared isSharedPdfTextBoxTapHit)
                                // selects that box instead — the old raw-bounds skip
                                // let frame-band taps fall through and create a new
                                // box stacked on the tapped one. Out-of-editor taps
                                // fall through to the normal single-tap behavior.
                                val onRichTextTapLambda = remember(
                                    isEditMode,
                                    selectedTool,
                                    selectedTextBoxId,
                                    onTextBoxCreateAt,
                                    onTextBoxSelect,
                                    textBoxes
                                ) {
                                    { tappedIndex: Int, xBitmap: Float, yBitmap: Float, bitmapW: Float, bitmapH: Float ->
                                        if (!isEditMode || selectedTool != InkType.TEXT ||
                                            selectedTextBoxId != null ||
                                            bitmapW <= 0f || bitmapH <= 0f
                                        ) {
                                            false
                                        } else {
                                            val hitBox = textBoxes.firstOrNull { box ->
                                                box.pageIndex == tappedIndex &&
                                                    PdfPageBounds(
                                                        box.relativeBounds.left,
                                                        box.relativeBounds.top,
                                                        box.relativeBounds.right,
                                                        box.relativeBounds.bottom,
                                                    ).isSharedPdfTextBoxTapHit(
                                                        x = xBitmap / bitmapW,
                                                        y = yBitmap / bitmapH,
                                                        pageWidthPx = bitmapW,
                                                        pageHeightPx = bitmapH,
                                                    )
                                            }
                                            if (hitBox != null) {
                                                pdfRichCursorTrace("tap page=$tappedIndex selectBox=${hitBox.id}")
                                                onTextBoxSelect(hitBox.id)
                                                true
                                            } else {
                                                val marginX = bitmapW * 0.1f
                                                val marginY = bitmapH * 0.08f
                                                val editorX = xBitmap - marginX
                                                val editorY = yBitmap - marginY
                                                if (editorX < 0f || editorY < 0f ||
                                                    editorX > bitmapW - marginX * 2f ||
                                                    editorY > bitmapH - marginY * 2f
                                                ) {
                                                    pdfRichCursorTrace("tap page=$tappedIndex outsideEditor skip")
                                                    false
                                                } else {
                                                    pdfRichCursorTrace(
                                                        "tap page=$tappedIndex bitmap=(${xBitmap.roundToInt()},${yBitmap.roundToInt()}) " +
                                                            "editor=(${editorX.roundToInt()},${editorY.roundToInt()})"
                                                    )
                                                    onTextBoxCreateAt(
                                                        tappedIndex,
                                                        (xBitmap / bitmapW).coerceIn(0f, 1f),
                                                        (yBitmap / bitmapH).coerceIn(0f, 1f)
                                                    )
                                                    true
                                                }
                                            }
                                        }
                                    }
                                }

                                val onTranslateTextLambda = remember(onTranslateText) {
                                    { text: String -> onTranslateText(text) }
                                }

                                val onSearchTextLambda = remember(onSearchText) {
                                    { text: String -> onSearchText(text) }
                                }

                                val onTtsHighlightCenter: (Float) -> Unit =
                                    remember(page.index, ttsReadingPage, fullPagePositions) {
                                        { highlightCenterY ->
                                            if (page.index == ttsReadingPage && !isInteracting) {
                                                val currentZ = cameraZoom
                                                val absoluteHighlightY = page.y + highlightCenterY
                                                val targetPanY =
                                                    (screenHeight / 2) - (absoluteHighlightY * currentZ)
                                                val zoomedDocHeight = totalDocHeight * currentZ
                                                val minPanY =
                                                    (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(
                                                        headerHeightPx
                                                    )

                                                val clampedPanY = targetPanY.coerceIn(
                                                    minPanY, headerHeightPx
                                                )

                                                scope.launch {
                                                    panYAnimatable.animateTo(
                                                        clampedPanY, animationSpec = tween(500)
                                                    )
                                                    commitRenderedCamera(cameraZoom, cameraPanX, clampedPanY)
                                                }
                                            }
                                        }
                                    }

                                val onSearchHighlightCenter: (Float) -> Unit =
                                    remember(page.index, searchResultToHighlight, fullPagePositions) {
                                        { highlightCenterY ->
                                            if (searchResultToHighlight?.locationInSource == page.index && !isInteracting) {
                                                val currentZ = cameraZoom
                                                val absoluteHighlightY = page.y + highlightCenterY

                                                val targetPanY =
                                                    (screenHeight / 2) - (absoluteHighlightY * currentZ)

                                                val zoomedDocHeight = totalDocHeight * currentZ
                                                val minPanY =
                                                    (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(
                                                        headerHeightPx
                                                    )

                                                val clampedPanY = targetPanY.coerceIn(
                                                    minPanY, headerHeightPx
                                                )

                                                scope.launch {
                                                    panYAnimatable.animateTo(
                                                        clampedPanY, animationSpec = tween(500)
                                                    )
                                                    commitRenderedCamera(cameraZoom, cameraPanX, clampedPanY)
                                                }
                                            }
                                        }
                                    }

                                val pageAnnotationsProvider = remember(page.index, allAnnotations) {
                                    { allAnnotations()[page.index] ?: emptyList() }
                                }
                                val virtualPage =
                                    if (virtualPages.isNotEmpty()) virtualPages.getOrNull(page.index)
                                    else VirtualPage.PdfPage(page.index)

                                Box(modifier = Modifier
                                    .layoutId(page)
                                ) {
                                    PdfPageComposable(
                                        pdfDocument = pdfDocument,
                                        documentKey = documentKey,
                                        pageIndex = page.index,
                                        virtualPage = virtualPage,
                                        totalPages = totalPages,
                                        activeTheme = activeTheme,
                                        activeTextureAlpha = activeTextureAlpha,
                                        excludeImages = excludeImages,
                                        reverseColorMode = effectiveReverseColorMode,
                                        externalScale = highResScale,
                                        onScaleChanged = {},
                                        showAllTextHighlights = showAllTextHighlights,
                                        onHighlightLoading = onHighlightLoading,
                                        searchQuery = searchQuery,
                                        searchHighlightMode = searchHighlightMode,
                                        searchResultToHighlight = searchResultForPage,
                                        onSingleTap = onSingleTapLambda,
                                        onRichTextTap = onRichTextTapLambda,
                                        onWordSelectedForAiDefinition = onWordSelectedForAiDefinition,
                                        onTranslateText = onTranslateTextLambda,
                                        onSearchText = onSearchTextLambda,
                                        ttsHighlightData = pageTtsData,
                                        onLinkClicked = onLinkClicked,
                                        onInternalLinkClicked = onInternalLinkClicked,
                                        isBookmarked = isBookmarked,
                                        onBookmarkClick = { onBookmarkClick(page.index) },
                                        isZoomEnabled = false,
                                        isScrolling = isDragging ||
                                            isFlinging ||
                                            isScrollPreparing ||
                                            isTileRenderIdleCooldownActive,
                                        isVerticalScroll = true,
                                        showPageNumberOverlay = showPageNumberOverlay,
                                        isScrollLocked = isScrollLocked,
                                        visualScaleProvider = currentScaleProvider,
                                        doubleTapReaderCoordinates = { readerRootCoordinates.value },
                                        onDoubleTap = tapZoom.onDoubleTapToZoom,
                                        onDoubleTapDragZoomStart = tapZoom.onDoubleTapDragZoomStart,
                                        onDoubleTapDragZoom = tapZoom.onDoubleTapDragZoom,
                                        onDoubleTapDragZoomEnd = tapZoom.onDoubleTapDragZoomEnd,
                                        selectionDismissal = selectionDismissal,
                                        onTtsHighlightCenterCalculated = onTtsHighlightCenter,
                                        onSearchHighlightCenterCalculated = onSearchHighlightCenter,
                                        isEditMode = isEditMode,
                                        pageAnnotations = pageAnnotationsProvider,
                                        drawingState = drawingState,
                                        onDrawStart = onDrawStartLambda,
                                        onDraw = onDrawLambda,
                                        onDrawEnd = onDrawEnd,
                                        visibleScreenRect = visibleScreenRectLambda,
                                        selectedTool = selectedTool,
                                        richTextController = richTextController,
                                        isStylusOnlyMode = isStylusOnlyMode,
                                        stylusButtonHovering = stylusButtonHovering,
                                        isAutoScrollPlaying = isAutoScrollPlaying,
                                        textBoxes = effectiveTextBoxesByPage[page.index].orEmpty(),
                                        selectedTextBoxId = selectedTextBoxId,
                                        onTextBoxChange = onTextBoxChange,
                                        onTextBoxSelect = onTextBoxSelect,
                                        onTextBoxMenuAction = onTextBoxMenuAction,
                                        textBoxState = textBoxState,
                                        userHighlights = effectiveUserHighlightsByPage[page.index].orEmpty(),
                                        onHighlightAdd = onHighlightAdd,
                                        onHighlightUpdate = onHighlightUpdate,
                                        onHighlightDelete = onHighlightDelete,
                                        onNoteRequested = onNoteRequested,
                                        onTts = onTts,
                                        activeToolThickness = activeToolThickness,
                                        eraserToolThickness = eraserToolThickness,
                                        customHighlightColors = customHighlightColors,
                                        onPaletteClick = onPaletteClick,
                                        onTextBoxDragStart = { box, localTopLeft, touchOffset ->
                                            val currentZoom = cameraZoom
                                            val panX = cameraPanX
                                            val panY = cameraPanY
                                            val pageScreenY = page.y * currentZoom + panY

                                            val boxScreenX = panX + (localTopLeft.x * currentZoom)
                                            val boxScreenY = pageScreenY + (localTopLeft.y * currentZoom)

                                            drag.draggingBoxSize = Size(
                                                box.relativeBounds.width * page.width,
                                                box.relativeBounds.height * page.height
                                            )
                                            drag.draggingBoxPageHeight = page.height

                                            drag.draggingBoxOffset = Offset(boxScreenX, boxScreenY)
                                            drag.draggingBoxTouchDelta = touchOffset * currentZoom
                                            drag.draggingBoxId = box.id
                                        },
                                        onTextBoxDrag = { dragDelta ->
                                            val currentZoom = cameraZoom
                                            val scaledDelta = dragDelta * currentZoom
                                            Timber.tag("PdfTextBoxDebug").v("VerticalReader onTextBoxDrag dragDelta=$dragDelta zoom=$currentZoom scaledDelta=$scaledDelta")
                                            drag.draggingBoxOffset += scaledDelta
                                        },
                                        onTextBoxDragEnd = {
                                            scope.launch {
                                                val boxCenterY =
                                                    drag.draggingBoxOffset.y + drag.draggingBoxSize.height / 2f
                                                val currentZoom = cameraZoom
                                                val panY = cameraPanY
                                                val docY = (boxCenterY - panY) / currentZoom

                                                val targetPage = layoutInfo.minByOrNull {
                                                    val pageCenter = it.y + (it.height / 2f)
                                                    abs(docY - pageCenter)
                                                }

                                                if (targetPage != null && drag.draggingBoxId != null) {
                                                    val panX = cameraPanX
                                                    val pageScreenY = targetPage.y * currentZoom + panY

                                                    val paddingPx = with(density) { 12.dp.toPx() }
                                                    val padRelW =
                                                        if (targetPage.width > 0) paddingPx / (targetPage.width * currentZoom) else 0f
                                                    val padRelH =
                                                        if (targetPage.height > 0) paddingPx / (targetPage.height * currentZoom) else 0f

                                                    val finalBoxX = drag.draggingBoxOffset.x - panX
                                                    val finalBoxY = drag.draggingBoxOffset.y - pageScreenY

                                                    val rawRelX =
                                                        (finalBoxX / currentZoom) / targetPage.width
                                                    val rawRelY =
                                                        (finalBoxY / currentZoom) / targetPage.height
                                                    val relW =
                                                        drag.draggingBoxSize.width / targetPage.width
                                                    val relH =
                                                        drag.draggingBoxSize.height / targetPage.height

                                                    val clampedW = relW.coerceAtMost(1f)
                                                    val clampedH = relH.coerceAtMost(1f)

                                                    val maxRelX =
                                                        (1f - clampedW - padRelW).coerceAtLeast(padRelW)
                                                    val maxRelY =
                                                        (1f - clampedH - padRelH).coerceAtLeast(padRelH)

                                                    val finalRelX = rawRelX.coerceIn(padRelW, maxRelX)
                                                    val finalRelY = rawRelY.coerceIn(padRelH, maxRelY)

                                                    val targetScreenX =
                                                        panX + (finalRelX * targetPage.width * currentZoom)
                                                    val targetScreenY =
                                                        pageScreenY + (finalRelY * targetPage.height * currentZoom)
                                                    val targetOffset = Offset(targetScreenX, targetScreenY)

                                                    val startOffset = drag.draggingBoxOffset
                                                    Animatable(0f).animateTo(1f) {
                                                        drag.draggingBoxOffset =
                                                            lerp(startOffset, targetOffset, value)
                                                    }

                                                    val newBounds = Rect(
                                                        finalRelX,
                                                        finalRelY,
                                                        finalRelX + clampedW,
                                                        finalRelY + clampedH
                                                    )
                                                    onTextBoxMoved(
                                                        drag.draggingBoxId!!,
                                                        targetPage.index,
                                                        newBounds
                                                    )
                                                }
                                                drag.draggingBoxId = null
                                            }
                                        },
                                        draggingBoxId = drag.draggingBoxId,
                                        isBubbleZoomModeActive = isBubbleZoomModeActive,
                                        onDetectBubbles = onDetectBubbles
                                    )
                                }

                                if (page.index < totalPages - 1 && dividerHeightPxInt > 0) {
                                    val dividerYPx = page.yPx + page.heightPx
                                    Box(
                                        modifier = Modifier
                                            .layoutId(
                                                DividerLayout(
                                                    yPx = dividerYPx,
                                                    widthPx = page.widthPx,
                                                    heightPx = dividerHeightPxInt
                                                )
                                            )
                                            .background(
                                                MaterialTheme.colorScheme.surfaceVariant
                                            ))
                                }
                            }
                            // Ink selection overlay: page-sized transparent layer inside
                            // the zoom/pan transform so doc px == local px. Sized to a
                            // single page (never the full document: an 800-page doc is
                            // ~1.2M px tall and cannot be represented in Constraints).
                            // Hidden whenever annotation mode is off (back nav, toolbar
                            // toggle, minimized dock) so stale selection state can
                            // never leave orphan UI on screen.
                            if (isEditMode && selectedTool == InkType.SELECT) {
                                val selectionPageIndex = inkSelection.pageIndex
                                val lassoPageIndex = ink.selectLassoDocPoints?.firstOrNull()?.let { docPoint ->
                                    layoutInfo.firstOrNull { page ->
                                        docPoint.y >= page.y && docPoint.y <= (page.y + page.height)
                                    }?.index
                                }
                                val overlayPageIndex = selectionPageIndex ?: lassoPageIndex
                                val overlayPage =
                                    layoutInfo.firstOrNull { it.index == overlayPageIndex }
                                if (overlayPage != null && overlayPage.widthPx > 0 && overlayPage.heightPx > 0) {
                                    key(documentKey, "ink_selection_overlay", overlayPage.index) {
                                        Box(
                                            modifier = Modifier.layoutId(
                                                PdfSelectionOverlayLayout(
                                                    widthPx = overlayPage.widthPx,
                                                    heightPx = overlayPage.heightPx,
                                                    yPx = overlayPage.yPx,
                                                )
                                            )
                                        ) {
                                            val overlaySelected =
                                                if (selectionPageIndex == null) {
                                                    emptyList()
                                                } else {
                                                    (allAnnotations()[selectionPageIndex] ?: emptyList())
                                                        .filter { it.id in inkSelection.selectedIds }
                                                }
                                            PdfInkSelectionCanvas(
                                                selectedAnnotations = overlaySelected,
                                                selectionPage = PdfSelectionPageLayout(
                                                    index = overlayPage.index,
                                                    topDoc = overlayPage.y,
                                                    widthDoc = overlayPage.width,
                                                    heightDoc = overlayPage.height,
                                                ),
                                                pageWidthDoc = overlayPage.widthPx,
                                                pageHeightDoc = overlayPage.heightPx,
                                                lassoDocPoints = ink.selectLassoDocPoints ?: emptyList(),
                                                cameraZoom = cameraZoom,
                                                activeRotationDegrees = activeSelectionRotationDegrees,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        // The camera lives here rather than on each page: one transform for the whole
                        // document means a scroll is a single matrix update instead of N page recomposes.
                        // `graphicsLayer` reads the camera in its block, so these are deferred reads that
                        // invalidate only the layer, not this Layout's composition.
                        .graphicsLayer {
                            val z = cameraZoom

                            scaleX = z
                            scaleY = z
                            translationX = cameraPanX
                            translationY = cameraPanY
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                        // No onGloballyPositioned here: the empty callback still cost a position read on
                        // every measure pass, and this node's size never drives behaviour.
                ) { measurables, constraints ->
                    // Measure/place only. The measure policy used to open with two System.nanoTime()
                    // calls and an eagerly-built log string on every pass, and then read camera state
                    // from inside the policy - which makes the whole page set remeasure whenever the
                    // camera moves. The camera reads are gone and the log line is now built only on the
                    // slow branch.
                    val layoutStartNanos = System.nanoTime()
                    val measureResult = layout(constraints.maxWidth, constraints.maxHeight) {
                        measurables.forEach { measurable ->
                            when (val id = measurable.layoutId) {
                                is PdfPageLayout -> {
                                    val placeable = measurable.measure(
                                        Constraints.fixed(
                                            id.widthPx, id.heightPx
                                        )
                                    )
                                    placeable.place(0, id.yPx)
                                }

                                is DividerLayout -> {
                                    val placeable = measurable.measure(
                                        Constraints.fixed(
                                            id.widthPx, id.heightPx
                                        )
                                    )
                                    placeable.place(0, id.yPx)
                                }

                                is PdfSelectionOverlayLayout -> {
                                    // Single-page sized: always representable, unlike a
                                    // full-document layer on very long documents.
                                    val placeable = measurable.measure(
                                        Constraints.fixed(
                                            id.widthPx.coerceAtLeast(1),
                                            id.heightPx.coerceAtLeast(1)
                                        )
                                    )
                                    placeable.place(0, id.yPx)
                                }
                            }
                        }
                    }
                    // Reads no Compose state: reading the camera here would re-invalidate this
                    // Layout on every frame. Only the slow branch pays for a log line.
                    val layoutTimeMs = (System.nanoTime() - layoutStartNanos) / 1_000_000f
                    if (layoutTimeMs > PDF_SLOW_LAYOUT_THRESHOLD_MS) {
                        val itemCount = measurables.size
                        PdfVerticalPerfLog.d(
                            "compose-layout-slow duration=${PdfVerticalPerfLog.f(layoutTimeMs)}ms items=$itemCount"
                        )
                    }
                    measureResult
                }
            }

            VerticalScrollbar(
                this, state, totalPages, headerHeight, footerHeight, fullPagePositions, isDarkMode, density,
                scope,
            )
            VerticalEditingOverlay(
                this, isEditMode, allAnnotations, selectedTool, textBoxes, activeToolThickness,
                eraserToolThickness, inkSelection, isSelectionTransformActive, onSelectionDelete,
                onSelectionDuplicate, onSelectionColorLive, onSelectionStyleReverted,
                onSelectionPaletteChange, onSelectionThickness, onSelectionThicknessFinished,
                selectionEditColor, selectionEditThickness, selectionThicknessRange, selectionPalette, ink,
                drag, isDarkMode, density, layoutInfo,
            )
        }
    }
}

@Composable
private fun PdfVerticalCamera.globalDrawingModifier(
    isEditMode: Boolean,
    allAnnotations: () -> Map<Int, List<PdfAnnotation>>,
    drawingState: PdfDrawingState,
    onDrawStart: (Int, PdfPoint, Boolean) -> Unit,
    onDraw: (Int, PdfPoint, Boolean) -> Unit,
    onDrawEnd: () -> Unit,
    selectedTool: InkType,
    isStylusOnlyMode: Boolean,
    stylusButtonHovering: Boolean,
    isHighlighterSnapEnabled: Boolean,
    inkSelection: PdfInkSelection,
    onSelectionTapResult: (pageIndex: Int, annotationId: String?) -> Unit,
    onSelectionLassoResult: (pageIndex: Int, annotationIds: Set<String>) -> Unit,
    onSelectionTransformStart: (pageIndex: Int) -> Unit,
    onSelectionTransformUpdate: (pageIndex: Int, transform: PdfSelectionTransform) -> Unit,
    onSelectionTransformEnd: (commit: Boolean) -> Unit,
    layoutInfo: List<PdfPageLayout>,
    density: Density,
    viewConfiguration: ViewConfiguration,
    ink: PdfVerticalInk,
): Modifier {
    return Modifier.pointerInput(
        isEditMode,
        layoutInfo,
        selectedTool,
        isStylusOnlyMode,
        isHighlighterSnapEnabled,
        inkSelection,
    ) {
        if (!isEditMode) return@pointerInput
        if (selectedTool == InkType.TEXT) return@pointerInput

        if (selectedTool == InkType.SELECT) {
            detectPdfInkSelectionGestures(
                layoutInfo = layoutInfo,
                cameraProvider = { PdfSelectionCamera(cameraZoom, cameraPanX, cameraPanY) },
                touchSlopPx = viewConfiguration.touchSlop,
                handleSlopPx = with(density) { 20.dp.toPx() },
                isStylusOnlyMode = isStylusOnlyMode,
                selection = inkSelection,
                annotationsProvider = { pageIndex ->
                    allAnnotations()[pageIndex] ?: emptyList()
                },
                pageAspectProvider = { pageIndex ->
                    layoutInfo.firstOrNull { it.index == pageIndex }
                        ?.let { page -> if (page.height > 0f) page.width / page.height else 1f }
                        ?: 1f
                },
                onTapResult = { pageIndex, annotationId ->
                    onSelectionTapResult(pageIndex, annotationId)
                },
                onLassoResult = { pageIndex, annotationIds ->
                    onSelectionLassoResult(pageIndex, annotationIds)
                },
                onLassoProgress = { docPoints ->
                    ink.selectLassoDocPoints = docPoints
                },
                onTransformStart = { pageIndex ->
                    onSelectionTransformStart(pageIndex)
                },
                onTransformUpdate = { pageIndex, transform ->
                    onSelectionTransformUpdate(pageIndex, transform)
                },
                onTransformEnd = { commit ->
                    onSelectionTransformEnd(commit)
                },
            )
            return@pointerInput
        }

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)

            if (isStylusOnlyMode && down.type == PointerType.Touch) {
                return@awaitEachGesture
            }

            val buttons = currentEvent.buttons
            Timber.tag("StylusDebug").d(
                "VerticalReader | Type: ${down.type} | isPrimary: ${buttons.isPrimaryPressed} | isSecondary: ${buttons.isSecondaryPressed} | isTertiary: ${buttons.isTertiaryPressed} | buttonsString: $buttons"
            )

            var isEraserOverride = sharedPdfIsEraserOverride(
                pointerType = down.type,
                stylusButtonPressed = buttons.isSecondaryPressed ||
                    buttons.isPrimaryPressed ||
                    stylusButtonHovering
            )
            ink.isStylusEraserOverride = isEraserOverride

            // Batch replay: one change can carry many coalesced samples and
            // only the last of them is in `position`. `lastEmittedPosition`
            // is where the stroke last had geometry so the expansion can
            // drop the duplicate the following batch repeats.
            var lastEmittedPosition: Offset? = down.position
            val eventTimeOrigin = sharedPdfInkEventTimeOrigin(
                epochMillis = System.currentTimeMillis(),
                uptimeMillis = down.uptimeMillis
            )

            fun getPageAndPoint(
                screenOffset: Offset,
                eventTimeMillis: Long
            ): Pair<Int, PdfPoint>? {
                val zoom = cameraZoom
                val panX = cameraPanX
                val panY = cameraPanY

                val docX = (screenOffset.x - panX) / zoom
                val docY = (screenOffset.y - panY) / zoom

                val pageLayout = layoutInfo.firstOrNull { page ->
                    docY >= page.y && docY <= (page.y + page.height)
                } ?: return null

                val localY = docY - pageLayout.y

                val normX = (docX / pageLayout.width).coerceIn(0f, 1f)
                val normY = (localY / pageLayout.height).coerceIn(0f, 1f)

                return pageLayout.index to PdfPoint(normX, normY, eventTimeMillis)
            }

            var isCanceled = false

            try {
                if (selectedTool == InkType.ERASER || isEraserOverride) {
                    ink.globalEraserPosition = down.position
                }

                val startData = getPageAndPoint(
                    down.position,
                    eventTimeOrigin + down.uptimeMillis
                )
                if (startData != null) {
                    val (pageIndex, point) = startData
                    onDrawStart(pageIndex, point, isEraserOverride)
                    down.consume()
                }

                var lastPageIndex = startData?.first

                do {
                    val event = awaitPointerEvent()

                    if (event.changes.size > 1) {
                        isCanceled = true
                        drawingState.onDrawCancel()
                        break
                    }

                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null || (!change.pressed && change.isConsumed)) break
                    // Lift can carry the last coalesced samples, even for a
                    // stroke with no separate move event.

                    // The barrel
                    // button is re-read every event, so pressing it
                    // mid-stroke switches to the eraser instead of waiting
                    // for the next stroke.
                    if (!isEraserOverride && down.type == PointerType.Stylus &&
                        sharedPdfStylusBarrelPressed(event)
                    ) {
                        isEraserOverride = true
                        ink.isStylusEraserOverride = true
                    }

                    val samples = sharedPdfInkSamplesForChange(
                        historical = change.historical.map {
                            SharedPdfInkSample(it.position, it.uptimeMillis)
                        },
                        current = SharedPdfInkSample(change.position, change.uptimeMillis),
                        lastEmittedPosition = lastEmittedPosition,
                        minDistancePx = SHARED_PDF_INK_MIN_SAMPLE_DISTANCE_PX
                    )
                    if (samples.isEmpty() && change.pressed) continue

                    for (sample in samples) {
                        if (selectedTool == InkType.ERASER || isEraserOverride) {
                            ink.globalEraserPosition = sample.position
                        }

                        val dragData = getPageAndPoint(
                            sample.position,
                            eventTimeOrigin + sample.eventTimeMillis
                        )
                        if (dragData != null) {
                            val (pageIndex, point) = dragData

                            if (pageIndex != lastPageIndex && selectedTool != InkType.ERASER && !isEraserOverride) {
                                onDrawEnd()
                                onDrawStart(pageIndex, point, isEraserOverride)
                            } else {
                                onDraw(pageIndex, point, isEraserOverride)
                            }
                            lastPageIndex = pageIndex
                        }
                        lastEmittedPosition = sample.position
                    }
                    change.consume()
                    if (!change.pressed) break
                } while (true)
            } finally {
                if (!isCanceled) {
                    onDrawEnd()
                }
                ink.globalEraserPosition = null
                ink.isStylusEraserOverride = false
            }
        }
    }
}
