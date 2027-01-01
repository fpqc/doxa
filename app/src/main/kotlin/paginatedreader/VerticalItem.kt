package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.imageLoader
import io.github.fpqc.doxa.epubreader.UserHighlight
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import kotlinx.coroutines.flow.first

@Composable
internal fun VerticalItem(
    item: NativeVerticalFlowItem, flow: VerticalChapters, renderedFlowChapters: List<NativeVerticalFlowChapter>,
    navigation: VerticalNavigation, selectionState: PageSelection, taps: EbookTaps, link: PaginatedLinkRequest,
    searchStartChapter: Int?, searchJump: NativeSearchJump?, chapterBoundaryGap: Dp, horizontalPadding: Dp,
    isDarkTheme: Boolean, effectiveBg: Color, effectiveText: Color, textStyle: TextStyle,
    imageSizeMultiplier: Float, hideImages: Boolean, searchMark: EpubSearchMark?,
    ttsHighlightInfo: SharedPlaybackFragment?, speechSource: Int?, chapterHighlightIndexes: ChapterHighlightIndexes,
    userHighlights: List<UserHighlight>, onSyncToChunk: ((String, Int, Int) -> Unit)?,
    onNoteRequested: (UserHighlight?) -> Unit, onFootnoteRequested: (String) -> Unit,
    onInternalLinkNavigated: (Int, Locator?) -> Unit, onExternalLink: (String) -> Unit,
) {
    val placement = navigation.placement
    val chapterIndex = item.chapterIndex
    val block = item.block
    if (block == null) {
        // Keep the key but emit no spacer or demand load for intermediate
        // unloaded chapters. A drag or a completed jump restores normal layout.
        if (searchStartChapter != null && searchJump?.skipsPlaceholder(
                searchStartChapter, chapterIndex, renderedFlowChapters[chapterIndex].isLoaded
            ) == true
        ) return
        if (item.kind == NativeVerticalFlowItemKind.UNLOADED_CHAPTER) {
            LaunchedEffect(flow, chapterIndex, item.kind) {
                flow.loadChapter(chapterIndex, reason = "placeholder_visible")
            }
        }
        val spacerHeight = when (item.kind) {
            NativeVerticalFlowItemKind.CHAPTER_GAP -> chapterBoundaryGap
            NativeVerticalFlowItemKind.UNLOADED_CHAPTER -> 72.dp
            else -> 24.dp
        }
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(spacerHeight)
                .then(placement.track(item.key))
        )
        return
    }
    val blockLayoutMap = selectionState.layouts
    val density = LocalDensity.current
    val imageLoader = LocalContext.current.imageLoader
    val rsvp = io.github.fpqc.doxa.epubreader.LocalRsvpPages.current
    val syncTarget by rememberUpdatedState(onSyncToChunk)
    val searchHighlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
    val ttsHighlightColor = if (rsvp != null) SharedPlaybackFragment.wordColor
        else MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
    val onGeneralTapCallback: (Offset) -> Unit = { offset ->
        selectionState.active = null
        taps.tap(offset)
    }
    val onLinkClickCallback: (String) -> Unit = { href ->
        if (href.isReaderExternalHref()) {
            onExternalLink(href.readerExternalHrefForDisplay())
        } else navigation.openLink(link, chapterIndex, href, onFootnoteRequested, onInternalLinkNavigated)
    }
    val displayBlock = remember(block, isDarkTheme, effectiveBg, effectiveText) {
        Page(listOf(block)).applyReaderThemeForDisplay(
            isDarkTheme = isDarkTheme,
            themeBackgroundColor = effectiveBg,
            themeTextColor = effectiveText
        ).content.first()
    }
    // A single flow item can contain a styled caption, list and several text leaves.
    val itemTextBlocks = remember(block) { listOf(block).extractTextBlocks() }
    val chapterTextIndex = chapterHighlightIndexes.forChapter(chapterIndex)
    val pageUserHighlights = resolvePaginatedPageHighlights(
        scope = PaginatedPageScope(
            chapterIndex = chapterIndex,
            textBlocks = itemTextBlocks
        ),
        highlights = userHighlights,
        chapterTextIndex = chapterTextIndex
    )
    val selectionStartsHere = selectionState.active?.startPageIndex == chapterIndex &&
        itemTextBlocks.any { it.blockIndex == selectionState.active?.startBlockIndex }
    LaunchedEffect(selectionState, pageUserHighlights, selectionStartsHere) {
        if (selectionStartsHere) {
            selectionState.publish(chapterIndex, pageUserHighlights)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .background(effectiveBg)
            .then(placement.track(item.key))
            .pointerInput(chapterIndex, item.blockOrdinal) {
                detectTapGestures(onTap = onGeneralTapCallback)
            }
    ) {
        NativeVerticalContentBlock(
            block = displayBlock,
            pageIndex = chapterIndex,
            textStyle = textStyle,
            imageSizeMultiplier = imageSizeMultiplier,
            hideImages = hideImages,
            searchMark = searchMark?.inChapter(chapterIndex),
            searchHighlightColor = searchHighlightColor,
            ttsHighlightInfo = if (rsvp != null) rsvp.highlight(chapterIndex, itemTextBlocks)
                else ttsHighlightInfo.takeIf { speechMatchesChapter(speechSource, chapterIndex) },
            ttsHighlightColor = ttsHighlightColor,
            onLinkClickCallback = onLinkClickCallback,
            onGeneralTapCallback = onGeneralTapCallback,
            pageHighlights = pageUserHighlights,
            activeSelection = selectionState.active,
            onSelectionChange = { selection ->
                val seek = syncTarget
                if (selection != null && rsvp != null) {
                    selectionState.active = null
                    rsvp.select(selection, chapterIndex)
                } else if (selection != null && seek != null) {
                    selectionState.active = null
                    seek(selection.startBaseCfi, selection.startBlockCharOffset + selection.startOffset, chapterIndex)
                } else selectionState.active = selection
            },
            onHighlightClick = { highlight, _ ->
                onNoteRequested(highlight)
                selectionState.active = null
            },
            isDarkTheme = isDarkTheme,
            themeBackgroundColor = effectiveBg,
            themeTextColor = effectiveText,
            blockLayoutMap = blockLayoutMap,
            density = density,
            imageLoader = imageLoader,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
