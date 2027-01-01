package io.github.fpqc.doxa.paginatedreader

import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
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
                    val existingHighlight = highlightUnderSelection
                    if (existingHighlight != null) {
                        Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                            "recolor_request source=native_vertical_highlight_menu colorArgb=$color " +
                                "highlightId=${existingHighlight.id} style=${style.id} " +
                        "textLen=${sel.text.length} text='${highlightDiagSnippet(sel.text)}'"
                        )
                        onHighlightRecolored(existingHighlight.id, color, style)
                        state.active = null
                        return@PaginatedTextSelectionMenu
                    }
                    val placement = sel.toHighlightPlacement(
                        chapterIndex = sel.startPageIndex,
                        chapterTextIndex = chapterHighlightIndexes.forChapter(sel.startPageIndex)
                    )
                    val finalCfi = placement.cfi
                    val locator = placement.locator
                    Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                        "create_request source=native_vertical_highlight_menu colorArgb=$color " +
                            "savedCfi=$finalCfi " +
                            "startPage=${sel.startPageIndex} endPage=${sel.endPageIndex} " +
                            "startBlockIndex=${sel.startBlockIndex} endBlockIndex=${sel.endBlockIndex} " +
                            "localOffsets=${sel.startOffset}..${sel.endOffset} " +
                        "textLen=${sel.text.length} text='${highlightDiagSnippet(sel.text)}'"
                    )
                    Timber.tag(TAG_ANDROID_HIGHLIGHT_RENDER_DIAG).d(
                        "create_request surface=native_vertical action=highlight colorArgb=$color " +
                            "savedCfi=$finalCfi " +
                            "startPage=${sel.startPageIndex} endPage=${sel.endPageIndex} " +
                            "startBlockIndex=${sel.startBlockIndex} endBlockIndex=${sel.endBlockIndex} " +
                            "localOffsets=${sel.startOffset}..${sel.endOffset} " +
                        "locator=${locator} textLen=${sel.text.length} text='${highlightDiagSnippet(sel.text)}'"
                    )
                    onHighlightCreated(finalCfi, sel.text, color.toString(), locator, style)
                    state.active = null
                },
                onNote = { style ->
                    onNoteRequested(null)
                    val placement = sel.toHighlightPlacement(
                        chapterIndex = sel.startPageIndex,
                        chapterTextIndex = chapterHighlightIndexes.forChapter(sel.startPageIndex)
                    )
                    val finalCfi = placement.cfi
                    val locator = placement.locator
                    Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                        "create_request source=native_vertical_note_menu color=${HighlightColor.YELLOW.id} " +
                            "savedCfi=$finalCfi " +
                            "startPage=${sel.startPageIndex} endPage=${sel.endPageIndex} " +
                            "startBlockIndex=${sel.startBlockIndex} endBlockIndex=${sel.endBlockIndex} " +
                            "localOffsets=${sel.startOffset}..${sel.endOffset} " +
                        "textLen=${sel.text.length} text='${highlightDiagSnippet(sel.text)}'"
                    )
                    Timber.tag(TAG_ANDROID_HIGHLIGHT_RENDER_DIAG).d(
                        "create_request surface=native_vertical action=note color=${HighlightColor.YELLOW.id} " +
                            "savedCfi=$finalCfi " +
                            "startPage=${sel.startPageIndex} endPage=${sel.endPageIndex} " +
                            "startBlockIndex=${sel.startBlockIndex} endBlockIndex=${sel.endBlockIndex} " +
                            "localOffsets=${sel.startOffset}..${sel.endOffset} " +
                        "locator=${locator} textLen=${sel.text.length} text='${highlightDiagSnippet(sel.text)}'"
                    )
                    onHighlightCreated(finalCfi, sel.text, (activeHighlightPalette.firstOrNull() ?: HighlightColor.YELLOW.color.toArgb()).toString(), locator, style)
                    state.active = null
                },
                onTts = {
                    val startAbs = sel.startOffset + sel.startBlockCharOffset
                    onStartTtsFromSelection(sel.startBaseCfi, startAbs, sel.startPageIndex)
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

    VerticalSelectionHandles(state, root, listState, sel)
}

@Composable
private fun BoxScope.VerticalSelectionHandles(
    state: PageSelection,
    root: State<LayoutCoordinates?>,
    listState: LazyListState,
    sel: PaginatedSelection
) {
    val blockLayoutMap = state.layouts
    val rootCoords by root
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
                                if (
                                    handleCoords != null &&
                                    rootCoords != null &&
                                    handleCoords!!.isAttached &&
                                    rootCoords!!.isAttached
                                ) {
                                    try {
                                        val pointerWindow = handleCoords!!.localToWindow(position)
                                        downPointerRoot = rootCoords!!.windowToLocal(pointerWindow)
                                        downHandleAnchorRoot = state.active?.let { currentSelection ->
                                            selectionHandleRootPosition(
                                                selection = currentSelection,
                                                isStart = isStart,
                                                blockLayoutMap = blockLayoutMap,
                                                rootCoords = rootCoords
                                            )
                                        } ?: Offset.Unspecified
                                    } catch (_: Exception) {
                                        downPointerRoot = Offset.Unspecified
                                        downHandleAnchorRoot = Offset.Unspecified
                                    }
                                }
                            }) { drag, position ->
                                if (
                                    handleCoords != null &&
                                    rootCoords != null &&
                                    handleCoords!!.isAttached &&
                                    rootCoords!!.isAttached
                                ) {
                                    try {
                                        val pointerWindow = handleCoords!!.localToWindow(position)
                                        val pointerRoot = rootCoords!!.windowToLocal(pointerWindow)
                                        val edgeSize = 64.dp.toPx()
                                        val maxScrollStep = 28.dp.toPx()
                                        val rootHeight = rootCoords!!.size.height.toFloat()
                                        val edgeScrollDelta = when {
                                            pointerRoot.y < edgeSize ->
                                                -(((edgeSize - pointerRoot.y) / edgeSize) * maxScrollStep)
                                                    .coerceIn(2.dp.toPx(), maxScrollStep)
                                            pointerRoot.y > rootHeight - edgeSize ->
                                                (((pointerRoot.y - (rootHeight - edgeSize)) / edgeSize) * maxScrollStep)
                                                    .coerceIn(2.dp.toPx(), maxScrollStep)
                                            else -> 0f
                                        }

                                        val targetRootPos = if (
                                            downPointerRoot.isSpecified &&
                                            downHandleAnchorRoot.isSpecified
                                        ) {
                                            downHandleAnchorRoot + (pointerRoot - downPointerRoot)
                                        } else {
                                            pointerRoot
                                        }

                                        val textHitRootPos = targetRootPos.copy(
                                            y = targetRootPos.y - 2.dp.toPx()
                                        )
                                        val targetWindowPos = rootCoords!!.localToWindow(textHitRootPos)
                                        drag.move(targetRootPos, targetWindowPos, edgeScrollDelta) { target, handle ->
                                            updateSelection(target, handle, true)
                                        }
                                    } catch (_: Exception) {
                                        // Ignore detachment during fast scroll/drag handoff.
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
                    modifier = Modifier
                        .size(36.dp)
                        .graphicsLayer {
                            rotationZ = if (isStart) 30f else -30f
                            transformOrigin = TransformOrigin(0.5f, 0f)
                        },
                    tint = Color(0xFF1976D2)
                )
            }
        }
    }
}
