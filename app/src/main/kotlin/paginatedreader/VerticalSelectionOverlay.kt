package io.github.fpqc.doxa.paginatedreader

import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.copyPlainTextToClipboard
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epubreader.HighlightColor
import io.github.fpqc.doxa.epubreader.PaginatedTextSelectionMenu
import io.github.fpqc.doxa.epubreader.UserHighlight
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import kotlin.math.abs
import kotlinx.coroutines.isActive
import timber.log.Timber

// Vertical page indices are source chapters. Keep the text range across a
// same-book reflow, but never hand a new layout old coordinates or drag events.
@Composable
internal fun rememberVerticalSelection(bookId: String?, book: EpubBook, paginator: BookPaginator): PageSelection {
    var previous by remember(bookId, book) { mutableStateOf<PageSelection?>(null) }
    val current = remember(bookId, book, paginator) {
        Snapshot.withoutReadObservation { previous.reflowVerticalSelection() }
    }
    SideEffect { previous = current }
    return current
}

internal fun PageSelection?.reflowVerticalSelection() = PageSelection().also {
    it.active = this?.active?.copy(rect = Rect.Zero)
}

@Composable
internal fun BoxScope.VerticalSelectionOverlay(
    state: PageSelection,
    root: State<LayoutCoordinates?>,
    listState: LazyListState,
    onWordSelectedForAiDefinition: (String) -> Unit,
    onTranslate: (String) -> Unit,
    onSearch: (String) -> Unit,
    onStartTtsFromSelection: (String, Int, Int?) -> Unit,
    onNoteRequested: (UserHighlight?) -> Unit,
    onHighlightCreated: (String, String, String, SharedReaderLocator, HighlightStyle) -> Unit,
    onHighlightRecolored: (highlightId: String, colorArgb: Int, style: HighlightStyle) -> Unit,
    activeHighlightPalette: List<Int>,
    onOpenPaletteManager: () -> Unit,
    chapterHighlightIndexes: ChapterHighlightIndexes,
) {
    val sel = state.active ?: return
    val blockLayoutMap = state.layouts
    val rootCoords by root
    val context = LocalContext.current
    val density = LocalDensity.current
    @Suppress("UNUSED_VARIABLE") val selectionLayoutTick = blockLayoutMap.tick
    val selectedBlocks = visibleSelectedBlocks(blockLayoutMap, sel)

    LaunchedEffect(sel) {
        listOf(true, false).forEach { isStart ->
            val page = if (isStart) sel.startPageIndex else sel.endPageIndex
            val cfi = if (isStart) sel.startBaseCfi else sel.endBaseCfi
            val blockAbs = if (isStart) sel.startBlockCharOffset else sel.endBlockCharOffset
            val layout = findSelectionLayout(blockLayoutMap, cfi, page, blockAbs)
            Timber.tag(TAG_READER_INTERACTION_DIAG).d(
                "selection_handle surface=native_vertical edge=${if (isStart) "start" else "end"} " +
                    "page=$page currentVisiblePages=${selectedBlocks.size} cfiHash=${cfi.hashCode()} " +
                    "blockAbs=$blockAbs layoutFound=${layout != null} attached=${layout?.second?.isAttached} " +
                    "rootAttached=${rootCoords?.isAttached} locale=${context.resources.configuration.locales[0]} " +
                    "layoutDirection=${context.resources.configuration.layoutDirection}"
            )
        }
    }

    if (!state.drags.dragging && selectedBlocks.isNotEmpty()) {
        val handleSizePx = with(density) { 36.dp.toPx() }
        val menuAnchorRect = selectionWindowBounds(sel, selectedBlocks, handleSizePx)
        SelectionActions(state, sel, menuAnchorRect,
            onWordSelectedForAiDefinition, onTranslate, onSearch, onNoteRequested,
            onHighlightCreated, onHighlightRecolored, activeHighlightPalette, onOpenPaletteManager,
            chapterHighlightIndexes,
            { it }, { cfi, offset -> onStartTtsFromSelection(cfi, offset, sel.startPageIndex) })
    }
    VerticalSelectionHandles(state, root, listState, sel)
}

@Composable
internal fun SelectionActions(
    state: PageSelection,
    sel: PaginatedSelection,
    menuAnchorRect: androidx.compose.ui.geometry.Rect,
    onWordSelectedForAiDefinition: (String) -> Unit,
    onTranslate: (String) -> Unit,
    onSearch: (String) -> Unit,
    onNoteRequested: (UserHighlight?) -> Unit,
    onHighlightCreated: (String, String, String, SharedReaderLocator, HighlightStyle) -> Unit,
    onHighlightRecolored: (highlightId: String, colorArgb: Int, style: HighlightStyle) -> Unit,
    activeHighlightPalette: List<Int>,
    onOpenPaletteManager: () -> Unit,
    chapterHighlightIndexes: ChapterHighlightIndexes,
    chapterForPage: (Int) -> Int?,
    startSpeech: (String, Int) -> Unit,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    fun create(color: Int, style: HighlightStyle) {
        val chapter = chapterForPage(sel.startPageIndex)
        val placement = sel.toHighlightPlacement(chapter, chapterHighlightIndexes.forChapter(chapter))
        onHighlightCreated(placement.cfi, sel.text, color.toString(), placement.locator, style)
        state.active = null
    }
    val highlightUnderSelection = state.coveredHighlight(sel)
    Popup(
        popupPositionProvider = remember(menuAnchorRect, density) {
            SmartPopupPositionProvider(menuAnchorRect, density)
        },
        onDismissRequest = { state.active = null },
        properties = PopupProperties(dismissOnClickOutside = false)
    ) {
        PaginatedTextSelectionMenu(
            onCopy = {
                copySelection(context, sel.text)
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
                if (highlightUnderSelection == null) create(color, style)
                else {
                    onHighlightRecolored(highlightUnderSelection.id, color, style)
                    state.active = null
                }
            },
            onNote = { style ->
                onNoteRequested(null)
                create(activeHighlightPalette.firstOrNull() ?: HighlightColor.YELLOW.color.toArgb(), style)
            },
            onTts = {
                startSpeech(sel.startBaseCfi, sel.startOffset + sel.startBlockCharOffset)
                state.active = null
            },
            onDelete = null,
            activeHighlightPalette = activeHighlightPalette,
            onOpenPaletteManager = onOpenPaletteManager,
            selectedColorArgb = highlightUnderSelection?.effectiveArgb,
            selectedStyle = highlightUnderSelection?.style
        )
    }
}

@Composable
private fun BoxScope.VerticalSelectionHandles(
    state: PageSelection,
    root: State<LayoutCoordinates?>,
    listState: LazyListState,
    sel: PaginatedSelection
) {
    val blockLayoutMap = state.layouts
    val handleDrags = state.drags
    val hapticFeedback = LocalHapticFeedback.current
    val updateSelection: (Offset, SelectionHandle, Boolean) -> SelectionHandle =
        updateSelection@ { windowPos, currentDragHandle, withHaptic ->
            val currentSelection = state.active ?: return@updateSelection currentDragHandle
            val attachedBlocks = attachedSelectionBlocks(blockLayoutMap)
            val updated = updatedSelectionForHandleDrag(
                selection = currentSelection,
                windowPos = windowPos,
                currentDragHandle = currentDragHandle,
                attachedBlocks = attachedBlocks,
                blockLayoutMap = blockLayoutMap
            )
            if (updated != null) {
                if (withHaptic) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                state.active = updated.first
                updated.second
            } else {
                currentDragHandle
            }
        }


    val activeDrag = handleDrags.current
    LaunchedEffect(activeDrag, listState) {
        val drag = activeDrag ?: return@LaunchedEffect
        while (handleDrags.current === drag && isActive) {
            val delta = drag.scrollDelta
            if (abs(delta) > 0.5f) {
                listState.scrollBy(delta)
                withFrameNanos { }
                handleDrags.afterScroll(drag) { target, handle ->
                    updateSelection(target, handle, false)
                }
            } else {
                withFrameNanos { }
            }
        }
    }

    Box(
        modifier = Modifier.matchParentSize(),
        contentAlignment = ReaderSelectionHandleOverlayAlignment
    ) {
        listOf(SelectionHandle.START, SelectionHandle.END).forEach { handleType ->
            VerticalHandle(state, root, listState, sel, handleType, updateSelection)
        }
    }
}

@Composable
private fun VerticalHandle(
    state: PageSelection,
    root: State<LayoutCoordinates?>,
    listState: LazyListState,
    sel: PaginatedSelection,
    handleType: SelectionHandle,
    updateSelection: (Offset, SelectionHandle, Boolean) -> SelectionHandle,
) {
    val blockLayoutMap = state.layouts
    val rootCoords by root
    val handleDrags = state.drags
    val isStart = handleType == SelectionHandle.START
    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(
        modifier = Modifier
            .zIndex(8f)
            .graphicsLayer {
                @Suppress("UNUSED_VARIABLE") val tick = blockLayoutMap.tick
                val pos = selectionHandleRootPosition(
                    selection = sel,
                    isStart = isStart,
                    blockLayoutMap = blockLayoutMap,
                    rootCoords = rootCoords
                )
                val activeHandle = handleDrags.current?.handle
                val shouldShowHandle = activeHandle == null || activeHandle == handleType

                if (pos.isSpecified && shouldShowHandle) {
                    translationX = pos.x - 18.dp.toPx()
                    translationY = pos.y
                    alpha = 1f
                } else {
                    alpha = 0f
                }
            }
            .size(36.dp)
            .onGloballyPositioned { handleCoords = it }
            .pointerInput(handleType, listState, state) {
                awaitEachGesture {
                    var downPointerRoot = Offset.Unspecified
                    var downHandleAnchorRoot = Offset.Unspecified
                    trackSelectionHandle(handleDrags, handleType, exclusive = true, onDown = { position ->
                        val coords = rootCoords
                        downPointerRoot = pointerInRoot(handleCoords, coords, position)
                        downHandleAnchorRoot = state.active?.let {
                            selectionHandleRootPosition(it, isStart, blockLayoutMap, coords)
                        } ?: Offset.Unspecified
                    }) { drag, position ->
                        val coords = rootCoords ?: return@trackSelectionHandle
                        val pointerRoot = pointerInRoot(handleCoords, coords, position)
                        if (!pointerRoot.isSpecified) return@trackSelectionHandle
                        val edgeScrollDelta = edgeScroll(pointerRoot.y, coords.size.height.toFloat())
                        val target = if (downPointerRoot.isSpecified && downHandleAnchorRoot.isSpecified) {
                            downHandleAnchorRoot + (pointerRoot - downPointerRoot)
                        } else pointerRoot
                        val window = try {
                            coords.localToWindow(target.copy(y = target.y - 2.dp.toPx()))
                        } catch (_: IllegalStateException) {
                            return@trackSelectionHandle
                        }
                        drag.move(target, window, edgeScrollDelta) { hit, handle ->
                            updateSelection(hit, handle, true)
                        }
                    }
                }
            },
        contentAlignment = Alignment.TopCenter
    ) { SelectionDrop(isStart) }
}

private fun pointerInRoot(handle: LayoutCoordinates?, root: LayoutCoordinates?, position: Offset): Offset {
    if (handle?.isAttached != true || root?.isAttached != true) return Offset.Unspecified
    return try {
        root.windowToLocal(handle.localToWindow(position))
    } catch (_: IllegalStateException) {
        Offset.Unspecified
    }
}

private fun androidx.compose.ui.unit.Density.edgeScroll(y: Float, height: Float): Float {
    val edge = 64.dp.toPx()
    val step = 28.dp.toPx()
    return when {
        y < edge -> -((edge - y) / edge * step).coerceIn(2.dp.toPx(), step)
        y > height - edge -> ((y - (height - edge)) / edge * step).coerceIn(2.dp.toPx(), step)
        else -> 0f
    }
}

private fun copySelection(context: android.content.Context, text: String) {
    val copied = copyPlainTextToClipboard(
        context = context,
        label = context.getString(R.string.clip_label_copied_text),
        text = text
    )
    if (!copied) {
        Toast.makeText(context, context.getString(R.string.error_copy_to_clipboard), Toast.LENGTH_SHORT).show()
    }
}
