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
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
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
    val spreadFallbackBookPage = spreadVisibleBookPages.firstOrNull() ?: 0
    val spreadPageSuffixes = spreadVisibleBookPages.map { "_$it" }
    fun spreadBlockPage(key: String): Int =
        parseSelectionBlockKey(key)?.pageIndex ?: spreadFallbackBookPage

    val currentPageEntries = blockLayoutMap.entries.filter { (key, layout) ->
        layout.second.isAttached && spreadPageSuffixes.any { suffix -> key.endsWith(suffix) }
    }
    val visibleSelectedEntries = currentPageEntries.filter { (key, layout) ->
        isBlockSelectedOnPage(layout.third, spreadBlockPage(key), sel)
    }
    val visibleSelectedBlocks = visibleSelectedEntries.map { it.value }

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
        val menuAnchorRect = run {
            var minLeft = Float.MAX_VALUE
            var minTop = Float.MAX_VALUE
            var maxRight = Float.MIN_VALUE
            var maxBottom = Float.MIN_VALUE

            visibleSelectedEntries.forEach { (entryKey, triple) ->
                val (textLayout, coords, block) = triple
                val entryPage = spreadBlockPage(entryKey)

                val currentBlockAbs = getTextBlockCharOffset(block)
                val isStartBlockPart =
                    entryPage == sel.startPageIndex &&
                        block.blockIndex == sel.startBlockIndex &&
                        currentBlockAbs == sel.startBlockCharOffset
                val isEndBlockPart =
                    entryPage == sel.endPageIndex &&
                        block.blockIndex == sel.endBlockIndex &&
                        currentBlockAbs == sel.endBlockCharOffset

                val blockStartOffset = if (isStartBlockPart) sel.startOffset else 0
                val blockEndOffset = if (isEndBlockPart) sel.endOffset else textLayout.layoutInput.text.length

                val textLen = textLayout.layoutInput.text.length
                val maxIdx = maxOf(0, textLen - 1)

                val safeStart = blockStartOffset.coerceIn(0, textLen)
                val safeEnd = blockEndOffset.coerceIn(safeStart, textLen)

                if (safeStart < safeEnd) {
                    try {
                        val startBox = textLayout.getBoundingBox(safeStart.coerceIn(0, maxIdx))
                        val endBox = textLayout.getBoundingBox((safeEnd - 1).coerceIn(0, maxIdx))

                        val topWin =
                            coords.localToWindow(Offset(0f, startBox.top)).y
                        val bottomWin =
                            coords.localToWindow(Offset(0f, endBox.bottom)).y
                        val leftWin1 =
                            coords.localToWindow(Offset(startBox.left, 0f)).x
                        val rightWin1 =
                            coords.localToWindow(Offset(startBox.right, 0f)).x
                        val leftWin2 =
                            coords.localToWindow(Offset(endBox.left, 0f)).x
                        val rightWin2 =
                            coords.localToWindow(Offset(endBox.right, 0f)).x

                        minTop = minOf(minTop, topWin)
                        maxBottom = maxOf(maxBottom, bottomWin)
                        minLeft = minOf(minLeft, leftWin1, leftWin2)
                        maxRight = maxOf(maxRight, rightWin1, rightWin2)
                    } catch (e: Exception) {
                        Timber.e(e, "Error calculating exact selection bounds")
                    }
                }
            }

            val handleSizePx = with(density) { 36.dp.toPx() }
            if (minTop != Float.MAX_VALUE && maxBottom != Float.MIN_VALUE) {
                Rect(minLeft, minTop, maxRight, maxBottom + handleSizePx)
            } else {
                Rect(
                    sel.rect.left,
                    sel.rect.top,
                    sel.rect.right,
                    sel.rect.bottom + handleSizePx
                )
            }
        }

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

    val updateSelection: (Offset, SelectionHandle) -> SelectionHandle =
        { windowPos, currentDragHandle ->
            var activeDragHandle = currentDragHandle

            val attachedEntries =
                blockLayoutMap.entries.filter { (key, layout) ->
                    layout.second.isAttached && spreadPageSuffixes.any { suffix -> key.endsWith(suffix) }
                }.sortedBy { it.value.second.positionInWindow().y }
            val attachedBlocks = attachedEntries.map { it.value }

            if (attachedBlocks.isNotEmpty()) {
                val targetEntry = attachedEntries.minByOrNull {
                    val coords = it.value.second
                    val rect = Rect(coords.positionInWindow(), coords.size.toSize())
                    val dx =
                        maxOf(rect.left - windowPos.x, 0f, windowPos.x - rect.right)
                    val dy =
                        maxOf(rect.top - windowPos.y, 0f, windowPos.y - rect.bottom)
                    dx * dx + dy * dy
                } ?: attachedEntries.last()
                val targetTriple = targetEntry.value
                val targetBlockPage = spreadBlockPage(targetEntry.key)

                val (textLayout, coords, block) = targetTriple
                val localPos = coords.windowToLocal(windowPos)
                val offset = textLayout.getOffsetForPosition(localPos)
                    .coerceIn(0, textLayout.layoutInput.text.length)

                val isStartHandle = activeDragHandle == SelectionHandle.START
                var newStartIdx =
                    if (isStartHandle) block.blockIndex else sel.startBlockIndex
                var newEndIdx =
                    if (isStartHandle) sel.endBlockIndex else block.blockIndex
                var newStartOffset = if (isStartHandle) offset else sel.startOffset
                var newEndOffset = if (isStartHandle) sel.endOffset else offset
                var newStartCfi = if (isStartHandle) block.cfi!! else sel.startBaseCfi
                var newEndCfi = if (isStartHandle) sel.endBaseCfi else block.cfi!!
                var newStartPageIdx = if (isStartHandle) targetBlockPage else sel.startPageIndex
                var newEndPageIdx = if (isStartHandle) sel.endPageIndex else targetBlockPage

                val currentBlockAbs = getTextBlockCharOffset(block)
                var newStartBlockAbs = if (isStartHandle) currentBlockAbs else sel.startBlockCharOffset
                var newEndBlockAbs = if (!isStartHandle) currentBlockAbs else sel.endBlockCharOffset

                val isReversed = when {
                    newStartPageIdx != newEndPageIdx -> newStartPageIdx > newEndPageIdx
                    else -> {
                        val blockCompare = compareBlockPositionsOnPage(
                            newStartIdx,
                            newStartBlockAbs,
                            newEndIdx,
                            newEndBlockAbs
                        )
                        if (blockCompare != 0) blockCompare > 0 else newStartOffset > newEndOffset
                    }
                }

                if (isReversed) {
                    newStartPageIdx = newEndPageIdx.also { newEndPageIdx = newStartPageIdx }
                    newStartIdx = newEndIdx.also { newEndIdx = newStartIdx }
                    newStartOffset = newEndOffset.also { newEndOffset = newStartOffset }
                    newStartCfi = newEndCfi.also { newEndCfi = newStartCfi }
                    newStartBlockAbs = newEndBlockAbs.also { newEndBlockAbs = newStartBlockAbs }
                    activeDragHandle = if (activeDragHandle == SelectionHandle.START) SelectionHandle.END else SelectionHandle.START
                }

                if (
                    newStartPageIdx != sel.startPageIndex ||
                    newEndPageIdx != sel.endPageIndex ||
                    newStartIdx != sel.startBlockIndex ||
                    newEndIdx != sel.endBlockIndex ||
                    newStartOffset != sel.startOffset ||
                    newEndOffset != sel.endOffset
                ) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)

                    val relevantBlocks = attachedEntries
                        .filter { (key, layout) ->
                            isBlockSelectedOnPage(
                                block = layout.third,
                                pageIndex = spreadBlockPage(key),
                                selection = PaginatedSelection(
                                    startBlockIndex = newStartIdx,
                                    endBlockIndex = newEndIdx,
                                    startBaseCfi = newStartCfi,
                                    endBaseCfi = newEndCfi,
                                    startOffset = newStartOffset,
                                    endOffset = newEndOffset,
                                    text = sel.text,
                                    rect = sel.rect,
                                    startPageIndex = newStartPageIdx,
                                    endPageIndex = newEndPageIdx,
                                    startBlockCharOffset = newStartBlockAbs,
                                    endBlockCharOffset = newEndBlockAbs,
                                    textPerBlock = sel.textPerBlock
                                )
                            )
                        }
                        .sortedWith(compareBy({ it.value.third.blockIndex }, { getTextBlockCharOffset(it.value.third) }))

                    val newTextPerBlock = sel.textPerBlock.toMutableMap()
                    newTextPerBlock.keys.removeAll { keyStr ->
                        val keyPage = parseSelectionBlockKey(keyStr)?.pageIndex
                        keyPage != null && keyPage in spreadVisibleBookPages
                    }

                    for ((relevantKey, b) in relevantBlocks) {
                        val relevantPage = spreadBlockPage(relevantKey)
                        val txt = b.third.content.text
                        val bAbs = getTextBlockCharOffset(b.third)
                        val isStartBlockPart = b.third.blockIndex == newStartIdx && bAbs == newStartBlockAbs && relevantPage == newStartPageIdx
                        val isEndBlockPart = b.third.blockIndex == newEndIdx && bAbs == newEndBlockAbs && relevantPage == newEndPageIdx

                        val s = if (isStartBlockPart) newStartOffset else 0
                        val e = if (isEndBlockPart) newEndOffset else txt.length

                        val safeS = s.coerceIn(0, txt.length)
                        val safeE = e.coerceIn(safeS, txt.length)

                        if (safeS < safeE) {
                            newTextPerBlock[
                                buildSelectionBlockKey(
                                    pageIndex = relevantPage,
                                    blockIndex = b.third.blockIndex,
                                    blockCharOffset = bAbs
                                )
                            ] = txt.substring(safeS, safeE)
                        } else {
                            newTextPerBlock.remove(
                                buildSelectionBlockKey(
                                    pageIndex = relevantPage,
                                    blockIndex = b.third.blockIndex,
                                    blockCharOffset = bAbs
                                )
                            )
                        }
                    }

                    val newText = newTextPerBlock.entries
                        .sortedWith { first, second ->
                            compareSelectionBlockKeys(first.key, second.key)
                        }
                        .joinToString(" ") { it.value }

                    val sLayout = blockLayoutMap["${newStartCfi}_$newStartPageIdx"]?.takeIf {
                        val abs = getTextBlockCharOffset(it.third)
                        abs == newStartBlockAbs
                    }

                    val eLayout = blockLayoutMap["${newEndCfi}_$newEndPageIdx"]
                    var newRect = sel.rect

                    if (sLayout != null && eLayout != null && sLayout.second.isAttached && eLayout.second.isAttached) {
                        val sMaxIdx = maxOf(0, sLayout.first.layoutInput.text.length - 1)
                        val eMaxIdx = maxOf(0, eLayout.first.layoutInput.text.length - 1)

                        val sRectLocal = sLayout.first.getBoundingBox(
                            newStartOffset.coerceIn(0, sMaxIdx)
                        )
                        val sRectWin = Rect(
                            sLayout.second.localToWindow(sRectLocal.topLeft),
                            sLayout.second.localToWindow(sRectLocal.bottomRight)
                        )
                        val eRectLocal = eLayout.first.getBoundingBox(
                            (newEndOffset - 1).coerceIn(0, eMaxIdx)
                        )
                        val eRectWin = Rect(
                            eLayout.second.localToWindow(eRectLocal.topLeft),
                            eLayout.second.localToWindow(eRectLocal.bottomRight)
                        )
                        newRect = Rect(
                            minOf(sRectWin.left, eRectWin.left),
                            sRectWin.top,
                            maxOf(sRectWin.right, eRectWin.right),
                            eRectWin.bottom
                        )
                    } else {
                        var minLeft = Float.MAX_VALUE
                        var minTop = Float.MAX_VALUE
                        var maxRight = Float.MIN_VALUE
                        var maxBottom = Float.MIN_VALUE
                        relevantBlocks.forEach { (_, b) ->
                            if (b.second.isAttached) {
                                val r = Rect(
                                    b.second.positionInWindow(),
                                    b.second.size.toSize()
                                )
                                minLeft = minOf(minLeft, r.left)
                                minTop = minOf(minTop, r.top)
                                maxRight = maxOf(maxRight, r.right)
                                maxBottom = maxOf(maxBottom, r.bottom)
                            }
                        }
                        if (minLeft != Float.MAX_VALUE) {
                            newRect = Rect(minLeft, minTop, maxRight, maxBottom)
                        }
                    }

                    state.active = PaginatedSelection(
                        startBlockIndex = newStartIdx,
                        endBlockIndex = newEndIdx,
                        startBaseCfi = newStartCfi,
                        endBaseCfi = newEndCfi,
                        startOffset = newStartOffset,
                        endOffset = newEndOffset,
                        text = newText,
                        rect = newRect,
                        startPageIndex = newStartPageIdx,
                        endPageIndex = newEndPageIdx,
                        startBlockCharOffset = newStartBlockAbs,
                        endBlockCharOffset = newEndBlockAbs,
                        textPerBlock = newTextPerBlock
                    )
                }
            }
            activeDragHandle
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
                        val selCfi = if (isStart) sel.startBaseCfi else sel.endBaseCfi
                        val selOffset = if (isStart) sel.startOffset else sel.endOffset
                        val targetBlockAbs = if (isStart) sel.startBlockCharOffset else sel.endBlockCharOffset
                        val layoutInfo = blockLayoutMap["${selCfi}_$handlePageIndex"]?.takeIf {
                            val blockAbs = getTextBlockCharOffset(it.third)
                            blockAbs == targetBlockAbs
                        }

                        if (layoutInfo != null && layoutInfo.second.isAttached && rootCoords != null && rootCoords!!.isAttached) {
                            val textLayout = layoutInfo.first
                            val coords = layoutInfo.second
                            val maxIdx = maxOf(0, textLayout.layoutInput.text.length - 1)
                            val safeOffset = selOffset.coerceIn(0, textLayout.layoutInput.text.length)
                            val safeOffsetForLine = safeOffset.coerceIn(0, maxIdx)

                            val line = textLayout.getLineForOffset(safeOffsetForLine)
                            val x = textLayout.getHorizontalPosition(safeOffset, usePrimaryDirection = true)
                            val y = textLayout.getLineBottom(line)

                            try {
                                val windowPos = coords.localToWindow(Offset(x, y))
                                rootCoords!!.windowToLocal(windowPos)
                            } catch (e: Exception) {
                                Offset.Unspecified
                            }
                        } else {
                            Offset.Unspecified
                        }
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
