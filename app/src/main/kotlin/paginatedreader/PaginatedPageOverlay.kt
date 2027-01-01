package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.State
import android.widget.Toast
import io.github.fpqc.doxa.copyPlainTextToClipboard
import androidx.compose.ui.unit.isSpecified
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.epubreader.HighlightColor
import io.github.fpqc.doxa.epubreader.PaginatedTextSelectionMenu
import io.github.fpqc.doxa.epubreader.UserHighlight
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import timber.log.Timber
import kotlin.math.abs

/** The page publishes block-local ranges. The menu must never apply them to another page. */
internal class PageSelection {
    var active by mutableStateOf<PaginatedSelection?>(null)
    val layouts = ReactiveBlockMap()
    val drags = SelectionHandleDrags()
    private var published by mutableStateOf<Pair<Int, PaginatedPageHighlights>?>(null)

    // Layout keys end with the book page. The numeric page_block_offset keys
    // belong only to saved text fragments, never to the attached layout map.
    fun spreadBlocks(pages: List<Int>) = attachedSelectionBlocks(layouts) { it in pages }

    fun dragInSpread(pages: List<Int>, windowPos: Offset, handle: SelectionHandle): SelectionHandle? {
        val current = active ?: return null
        val (next, nextHandle) = updatedSelectionForHandleDrag(
            current, windowPos, handle, spreadBlocks(pages), layouts
        ) ?: return null
        active = next
        return nextHandle
    }

    fun publish(page: Int, highlights: PaginatedPageHighlights) {
        if (active?.startPageIndex == page) published = page to highlights
    }

    fun coveredHighlight(selection: PaginatedSelection): UserHighlight? {
        if (selection.startPageIndex != selection.endPageIndex ||
            selection.startBlockIndex != selection.endBlockIndex ||
            selection.startBlockCharOffset != selection.endBlockCharOffset
        ) return null
        val (page, highlights) = published ?: return null
        if (page != selection.startPageIndex) return null
        return highlights.highlightCovering(selection.startBlockIndex, selection.startOffset, selection.endOffset)
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun BoxScope.PaginatedPageOverlay(
    state: PageSelection,
    root: State<LayoutCoordinates?>,
    spreads: ReadingSpreads,
    pagerState: PagerState,
    isTwoPageSpread: Boolean,
    totalBookPageCount: Int,
    onGetChapterIndex: (Int) -> Int?,
    onWordSelectedForAiDefinition: (String) -> Unit,
    onTranslate: (String) -> Unit,
    onSearch: (String) -> Unit,
    onStartTtsFromSelection: (String, Int) -> Unit,
    onNoteRequested: (UserHighlight?) -> Unit,
    chapterHighlightIndexes: ChapterHighlightIndexes,
    onHighlightCreated: (String, String, String, SharedReaderLocator, HighlightStyle) -> Unit,
    onHighlightRecolored: (highlightId: String, colorArgb: Int, style: HighlightStyle) -> Unit,
    activeHighlightPalette: List<Int>,
    onOpenPaletteManager: () -> Unit,
) {
    val sel = state.active ?: return
    val blockLayoutMap = state.layouts
    val handleDrags = state.drags
    val rootCoords by root
    val density = LocalDensity.current
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    // Spread-aware selection overlays: in two-page split view the
    // pager speaks spreads while selection state speaks book
    // pages, so every overlay below considers all visible book
    // pages (identical to the single current page when off).
    val spreadVisibleBookPages = spreads.visibleBookPages(
        pagerState.currentPage,
        totalBookPageCount,
        isTwoPageSpread
    )
    val visibleSelectedBlocks = state.spreadBlocks(spreadVisibleBookPages).filter {
        isBlockSelectedOnPage(it.block, it.pageIndex, sel)
    }

    LaunchedEffect(sel, pagerState.currentPage, isTwoPageSpread) {
        listOf(true, false).forEach { isStart ->
            val page = if (isStart) sel.startPageIndex else sel.endPageIndex
            val cfi = if (isStart) sel.startBaseCfi else sel.endBaseCfi
            val blockAbs = if (isStart) sel.startBlockCharOffset else sel.endBlockCharOffset
            val legacyLayout = blockLayoutMap[legacyTextBlockLayoutKey(cfi, page)]
            val exactLayout = findSelectionLayout(blockLayoutMap, cfi, page, blockAbs)
            Timber.tag(TAG_READER_INTERACTION_DIAG).d(
                "selection_handle surface=paginated edge=${if (isStart) "start" else "end"} " +
                    "page=$page currentPage=${pagerState.currentPage} cfiHash=${cfi.hashCode()} blockAbs=$blockAbs " +
                    "legacyFound=${legacyLayout != null} legacyBlockAbs=${legacyLayout?.third?.let(::getTextBlockCharOffset)} " +
                    "exactFound=${exactLayout != null} attached=${exactLayout?.second?.isAttached} " +
                    "rootAttached=${rootCoords?.isAttached} visibleSelectedBlocks=${visibleSelectedBlocks.size} " +
                    "locale=${context.resources.configuration.locales[0]} " +
                    "layoutDirection=${context.resources.configuration.layoutDirection}"
            )
        }
    }

    if (!handleDrags.dragging && visibleSelectedBlocks.isNotEmpty()) {
        val menuAnchorRect = selectionWindowBounds(
            sel, visibleSelectedBlocks, extraBottomPaddingPx = with(density) { 36.dp.toPx() }
        )

        val highlightUnderSelection = state.coveredHighlight(sel)
        Popup(
            popupPositionProvider = remember(
                menuAnchorRect,
                density
            ) { SmartPopupPositionProvider(menuAnchorRect, density) },
            onDismissRequest = { state.active = null },
            properties = PopupProperties(
                dismissOnClickOutside = false
            )
        ) {
            PaginatedTextSelectionMenu(
                onCopy = {
                    val copied = copyPlainTextToClipboard(
                        context = context,
                        label = context.getString(R.string.clip_label_copied_text),
                        text = sel.text
                    )
                    if (!copied) {
                        Toast.makeText(context, context.getString(R.string.error_copy_to_clipboard), Toast.LENGTH_SHORT).show()
                    }
                    state.active = null
                },
                onSelectAll = null,
                onDictionary = {
                    onWordSelectedForAiDefinition(sel.text)
                    state.active = null
                },
                onTranslate = {
                    onTranslate(sel.text)
                    state.active = null
                },
                onSearch = {
                    onSearch(sel.text)
                    state.active = null
                },
                onHighlight = { color, style ->
                    val existing = highlightUnderSelection
                    if (existing != null) {
                        Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                            "recolor_request source=highlight_menu colorArgb=$color " +
                                "highlightId=${existing.id} style=${style.id} " +
                                "textLen=${sel.text.length} text='${highlightDiagSnippet(sel.text)}'"
                        )
                        onHighlightRecolored(existing.id, color, style)
                        state.active = null
                        return@PaginatedTextSelectionMenu
                    }
                    val chapterIndex = onGetChapterIndex(sel.startPageIndex)
                    val placement = sel.toHighlightPlacement(
                        chapterIndex = chapterIndex,
                        chapterTextIndex = chapterHighlightIndexes.forChapter(chapterIndex)
                    )
                    val finalCfi = placement.cfi
                    val locator = placement.locator
                    Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                        "create_request source=highlight_menu colorArgb=$color " +
                            "savedCfi=$finalCfi " +
                            "startPage=${sel.startPageIndex} endPage=${sel.endPageIndex} " +
                            "startBlockIndex=${sel.startBlockIndex} endBlockIndex=${sel.endBlockIndex} " +
                            "startBaseCfi=${sel.startBaseCfi} endBaseCfi=${sel.endBaseCfi} " +
                            "localOffsets=${sel.startOffset}..${sel.endOffset} " +
                        "textLen=${sel.text.length} text='${highlightDiagSnippet(sel.text)}'"
                    )
                    Timber.tag(TAG_ANDROID_HIGHLIGHT_RENDER_DIAG).d(
                        "create_request surface=paginated action=highlight colorArgb=$color " +
                            "savedCfi=$finalCfi " +
                            "startPage=${sel.startPageIndex} endPage=${sel.endPageIndex} " +
                            "startBlockIndex=${sel.startBlockIndex} endBlockIndex=${sel.endBlockIndex} " +
                            "startBaseCfi=${sel.startBaseCfi} endBaseCfi=${sel.endBaseCfi} " +
                            "localOffsets=${sel.startOffset}..${sel.endOffset} " +
                        "locator=${locator} textLen=${sel.text.length} text='${highlightDiagSnippet(sel.text)}'"
                    )
                    onHighlightCreated(finalCfi, sel.text, color.toString(), locator, style)
                    state.active = null
                },
                onNote = { style ->
                    onNoteRequested(null)
                    val chapterIndex = onGetChapterIndex(sel.startPageIndex)
                    val placement = sel.toHighlightPlacement(
                        chapterIndex = chapterIndex,
                        chapterTextIndex = chapterHighlightIndexes.forChapter(chapterIndex)
                    )
                    val finalCfi = placement.cfi
                    val locator = placement.locator
                    Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                        "create_request source=note_menu color=${HighlightColor.YELLOW.id} " +
                            "savedCfi=$finalCfi " +
                            "startPage=${sel.startPageIndex} endPage=${sel.endPageIndex} " +
                            "startBlockIndex=${sel.startBlockIndex} endBlockIndex=${sel.endBlockIndex} " +
                            "startBaseCfi=${sel.startBaseCfi} endBaseCfi=${sel.endBaseCfi} " +
                            "localOffsets=${sel.startOffset}..${sel.endOffset} " +
                        "textLen=${sel.text.length} text='${highlightDiagSnippet(sel.text)}'"
                    )
                    Timber.tag(TAG_ANDROID_HIGHLIGHT_RENDER_DIAG).d(
                        "create_request surface=paginated action=note color=${HighlightColor.YELLOW.id} " +
                            "savedCfi=$finalCfi " +
                            "startPage=${sel.startPageIndex} endPage=${sel.endPageIndex} " +
                            "startBlockIndex=${sel.startBlockIndex} endBlockIndex=${sel.endBlockIndex} " +
                            "startBaseCfi=${sel.startBaseCfi} endBaseCfi=${sel.endBaseCfi} " +
                            "localOffsets=${sel.startOffset}..${sel.endOffset} " +
                        "locator=${locator} textLen=${sel.text.length} text='${highlightDiagSnippet(sel.text)}'"
                    )
                    onHighlightCreated(finalCfi, sel.text, (activeHighlightPalette.firstOrNull() ?: HighlightColor.YELLOW.color.toArgb()).toString(), locator, style)
                    state.active = null
                },
                onTts = {
                    val startAbs = sel.startOffset + sel.startBlockCharOffset
                    onStartTtsFromSelection(sel.startBaseCfi, startAbs)
                    state.active = null
                },
                onDelete = null,
                activeHighlightPalette = activeHighlightPalette,
                selectedColorArgb = highlightUnderSelection?.effectiveArgb,
                selectedStyle = highlightUnderSelection?.style,
                onOpenPaletteManager = onOpenPaletteManager)
        }
    }

    val updateSelection: (Offset, SelectionHandle) -> SelectionHandle = { windowPos, handle ->
        val moved = state.dragInSpread(spreadVisibleBookPages, windowPos, handle)
        if (moved != null) hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        moved ?: handle
    }

    val latestUpdateSelection by rememberUpdatedState(updateSelection)

    Box(
        modifier = Modifier.matchParentSize(),
        contentAlignment = ReaderSelectionHandleOverlayAlignment
    ) {
        listOf(SelectionHandle.START, SelectionHandle.END).forEach { handleType ->
        val isStart = handleType == SelectionHandle.START
        var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

        Box(
            modifier = Modifier
                .graphicsLayer {
                    @Suppress("UNUSED_VARIABLE") val animOffset = pagerState.currentPageOffsetFraction
                    @Suppress("UNUSED_VARIABLE") val currPage = pagerState.currentPage
                    @Suppress("UNUSED_VARIABLE") val isScrolling = pagerState.isScrollInProgress
                    @Suppress("UNUSED_VARIABLE") val tick = blockLayoutMap.tick

                    val handlePageIndex = if (isStart) sel.startPageIndex else sel.endPageIndex
                    val pos = if (handlePageIndex in spreadVisibleBookPages) {
                        selectionHandleRootPosition(sel, isStart, blockLayoutMap, rootCoords)
                    } else {
                        Offset.Unspecified
                    }

                    if (pos.isSpecified) {
                        translationX = pos.x - 18.dp.toPx()
                        translationY = pos.y
                        alpha = 1f
                    } else {
                        alpha = 0f
                    }
                }
                .size(36.dp)
                .onGloballyPositioned { handleCoords = it }
                .pointerInput(handleType) {
                    awaitEachGesture {
                        trackSelectionHandle(handleDrags, handleType) { drag, position ->
                            if (handleCoords != null && rootCoords != null && handleCoords!!.isAttached && rootCoords!!.isAttached) {
                                try {
                                    val pointerWindow = handleCoords!!.localToWindow(position)
                                    val pointerRoot = rootCoords!!.windowToLocal(pointerWindow)
                                    val targetRootY = pointerRoot.y - 36.dp.toPx()
                                    val targetRootPos = Offset(pointerRoot.x, targetRootY)

                                    val targetWindowPos = rootCoords!!.localToWindow(targetRootPos)
                                    drag.move(targetRootPos, targetWindowPos, 0f, latestUpdateSelection)
                                } catch (e: Exception) {
                                    // Ignore detachment crashes during fast scrolls
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.TopCenter
        ) {
            Icon(
                painter = painterResource(R.drawable.teardrop),
                contentDescription = if (isStart) "Start handle" else "End handle",
                modifier = Modifier.size(36.dp).graphicsLayer {
                    rotationZ = if (isStart) 30f else -30f
                    transformOrigin = TransformOrigin(0.5f, 0f)
                },
                tint = Color(0xFF1976D2)
            )
        }
        }
    }
}
