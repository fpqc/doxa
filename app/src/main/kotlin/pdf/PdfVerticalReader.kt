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

import kotlinx.coroutines.CoroutineScope
import androidx.compose.runtime.structuralEqualityPolicy
import android.graphics.Bitmap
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
import io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode
import io.github.fpqc.doxa.shared.pdf.SHARED_PDF_INK_MIN_SAMPLE_DISTANCE_PX
import io.github.fpqc.doxa.shared.pdf.SharedPdfInkSample
import io.github.fpqc.doxa.shared.pdf.sharedPdfInkEventTimeOrigin
import io.github.fpqc.doxa.shared.pdf.sharedPdfInkSamplesForChange
import io.github.fpqc.doxa.shared.pdf.sharedPdfIsEraserOverride
import io.github.fpqc.doxa.shared.sharedPdfStylusBarrelPressed
import kotlinx.coroutines.flow.collectLatest
import timber.log.Timber

internal const val SCROLL_BOUNDS_TAG = "PdfScrollBounds"

/** A measure/place pass slower than this is worth a log line. */
private const val PDF_SLOW_LAYOUT_THRESHOLD_MS = 2f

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

internal data class DividerLayout(val yPx: Int, val widthPx: Int, val heightPx: Int) {
    val y: Float
        get() = yPx.toFloat()

    val width: Float
        get() = widthPx.toFloat()

    val height: Float
        get() = heightPx.toFloat()
}

/** Page-sized transparent overlay for ink selection (drawn in doc px). */
internal data class PdfSelectionOverlayLayout(val widthPx: Int, val heightPx: Int, val yPx: Int)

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
    selectionEditColor: androidx.compose.ui.graphics.Color? = null,
    selectionEditThickness: Float = 0.008f,
    selectionThicknessRange: ClosedFloatingPointRange<Float> = 0.001f..0.015f,
    selectionPalette: List<androidx.compose.ui.graphics.Color> = emptyList(),
    textDockCoversBottom: Boolean = false,
) {
    DisposeScrollHandlers(state)
    val ink = rememberVerticalInk(documentKey, isEditMode, selectedTool)
    val isDarkMode = activeTheme.isDark || activeTheme.id == "reverse"
    val effectiveReverseColorMode = if (activeTheme.id == "reverse") reverseColorMode else PdfReverseColorMode.RGB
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
        val density = LocalDensity.current
        val viewConfiguration = LocalViewConfiguration.current
        val effectiveTextBoxesByPage = remember(textBoxes, textBoxesByPage) {
            textBoxesByPage.ifEmpty { textBoxes.groupBy { it.pageIndex } }
        }
        val effectiveUserHighlightsByPage = remember(userHighlights, userHighlightsByPage) {
            userHighlightsByPage.ifEmpty { userHighlights.groupBy { it.pageIndex } }
        }

        val scope = rememberCoroutineScope()

        val pageInk = PdfPageInk(
            isEditMode, drawingState, selectedTool, activeToolThickness, eraserToolThickness,
            isStylusOnlyMode, stylusButtonHovering, isHighlighterSnapEnabled,
        )
        val actions = PdfPageActions(
            onWordSelectedForAiDefinition, onTranslateText, onSearchText, onLinkClicked,
            onInternalLinkClicked, onHighlightAdd, onHighlightUpdate, onHighlightDelete,
            onNoteRequested, onTts, customHighlightColors, onPaletteClick,
        )
        val boxes = PdfPageBoxes(
            selectedTextBoxId, onTextBoxChange, onTextBoxSelect, onTextBoxMenuAction, textBoxState,
        )
        val layout = rememberPdfVerticalLayout(pageAspectRatios.item, constraints, density, showPageGap)
        val layoutInfo = layout.pages
        val fullPagePositions = layout.positions
        val camera = rememberPdfVerticalCamera(
            constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(),
            with(density) { headerHeight.toPx() }, with(density) { footerHeight.toPx() },
            layout.totalHeight, layout.fit,
        )
        val selectionDismissal = remember(documentKey) { PdfSelectionDismissal() }
        val drag = remember(documentKey) { PdfVerticalBoxDrag() }
        DisposableEffect(drag) { onDispose { drag.cancel() } }
        val imeBottom = WindowInsets.ime.getBottom(density)
        val tapZoom = camera.rememberTapZoom(scope, density, isScrollLocked, onZoomChange)
        with(camera) {
            ObserveCamera(
                state, documentKey, reportsCameraToHost, onZoomAndPanChanged, layoutInfo, fullPagePositions,
            )
            RestoreCamera(
                state, onZoomChange, isScrollLocked, lockedState, onZoomAndPanChanged, layoutInfo,
                layout.totalHeight,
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
                val visiblePages = rememberVisiblePages(state, textBoxes, layoutInfo, fullPagePositions, drag)
                VerticalPagesLayout {
                    visiblePages.forEach { page ->
                        key(documentKey, page.index) {
                            VerticalSheet(
                                page, layout, pageInk, actions, boxes, selectionDismissal, drag,
                                tapZoom, readerRootCoordinates, scope, density, pdfDocument,
                                documentKey, activeTheme, activeTextureAlpha, excludeImages,
                                effectiveReverseColorMode, totalPages, virtualPages, onPageClick,
                                showAllTextHighlights, onHighlightLoading, searchQuery,
                                searchHighlightMode, searchResultToHighlight, ttsHighlightData,
                                ttsReadingPage, onBookmarkClick, allAnnotations, onDrawStart, onDraw,
                                onDrawEnd, richTextController, effectiveTextBoxesByPage,
                                onTextBoxCreateAt, onTextBoxMoved, isAutoScrollPlaying,
                                isScrollLocked, effectiveUserHighlightsByPage,
                                isBubbleZoomModeActive, showPageNumberOverlay, onDetectBubbles,
                                bookmarks.item,
                            )
                        }
                    }
                    VerticalInkSelection(
                        documentKey, isEditMode, allAnnotations, selectedTool, inkSelection,
                        activeSelectionRotationDegrees, layoutInfo, ink,
                    )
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
private fun rememberVerticalInk(documentKey: String, isEditMode: Boolean, selectedTool: InkType): PdfVerticalInk {
    val ink = remember(documentKey) { PdfVerticalInk() }
    // A lasso abandoned by leaving annotation mode (back nav, toolbar
    // toggle) must not linger into the next session.
    LaunchedEffect(ink, isEditMode, selectedTool) {
        if (!isEditMode || selectedTool != InkType.SELECT) ink.selectLassoDocPoints = null
    }
    return ink
}

@Composable
private fun PdfVerticalCamera.rememberTapZoom(
    scope: CoroutineScope,
    density: Density,
    isScrollLocked: Boolean,
    onZoomChange: (Float) -> Unit,
): PdfVerticalTapZoom {
    val oneHandZoomDistancePx = with(density) {
        PDF_ONE_HAND_ZOOM_DRAG_DISTANCE_FOR_DOUBLE_DP.dp.toPx()
    }
    val distance = rememberUpdatedState(oneHandZoomDistancePx)
    val locked = rememberUpdatedState(isScrollLocked)
    val changed = rememberUpdatedState(onZoomChange)
    return remember(this, scope) { PdfVerticalTapZoom(this, scope, distance, locked, changed) }
}

@Composable
private fun DisposeScrollHandlers(state: VerticalPdfReaderState) {
    DisposableEffect(state) {
        onDispose {
            state.scrollToPageHandler = null
            state.snapToPageHandler = null
            state.scrollByHandler = null
            state.scrollToTopHandler = null
            state.scrollToBottomHandler = null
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

@Composable
private fun PdfVerticalCamera.rememberVisiblePages(
    state: VerticalPdfReaderState,
    textBoxes: List<PdfTextBox>,
    layoutInfo: List<PdfPageLayout>,
    fullPagePositions: List<PdfVerticalPagePosition>,
    drag: PdfVerticalBoxDrag,
): List<PdfPageLayout> {
    val visiblePages by remember(this, layoutInfo, screenHeight, textBoxes, drag) {
        derivedStateOf(structuralEqualityPolicy()) {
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

            val draggedBox = drag.draggingBoxId?.let { id -> textBoxes.find { it.id == id } }
            val originPage = if (draggedBox != null) {
                layoutInfo.find { it.index == draggedBox.pageIndex }
            } else null

            val finalPages =
                if (originPage != null && baseVisiblePages.none { it.index == originPage.index }) {
                    (baseVisiblePages + originPage).sortedBy { it.index }
                } else {
                    baseVisiblePages
                }

            finalPages
        }
    }

    LaunchedEffect(visiblePages) {
        frameStats.visiblePages(PdfVerticalPerfLog.nowNanos(), visiblePages.size)
        PdfVerticalPerfLog.d("visible-pages count=${visiblePages.size}")
    }
    // Single owner of the authoritative current page.
    //
    // This used to run twice per camera change: once inside commitRenderedCamera and once
    // here. commitRenderedCamera is on the fling frame path, so the duplicate meant an
    // O(pageCount) walk plus a state write per frame for a value that only matters once the
    // camera settles. It now runs only here, and the walk itself is a bounded scan from a
    // binary search rather than a pass over every page.
    LaunchedEffect(this, state, visiblePages, fullPagePositions, screenHeight, isResizing) {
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
    return visiblePages
}

@Composable
private fun PdfVerticalCamera.VerticalInkSelection(
    documentKey: String,
    isEditMode: Boolean,
    allAnnotations: () -> Map<Int, List<PdfAnnotation>>,
    selectedTool: InkType,
    inkSelection: PdfInkSelection,
    activeSelectionRotationDegrees: Float?,
    layoutInfo: List<PdfPageLayout>,
    ink: PdfVerticalInk,
) {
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

@Composable
private fun PdfVerticalCamera.VerticalPagesLayout(content: @Composable () -> Unit) {
    Layout(
        content = content,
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
