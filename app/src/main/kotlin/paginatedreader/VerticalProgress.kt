package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import io.github.fpqc.doxa.epub.EpubBook
import kotlin.math.abs

// The live viewport prefers its measured anchor. Durable saves can still prefer visible text.
internal fun NativeVerticalLocation.viewportAnchor(): Locator? = locator ?: locatorForPersistence()

@Composable
internal fun TrackVerticalProgress(
    book: EpubBook,
    paginator: BookPaginator,
    listState: LazyListState,
    blockLayoutMap: ReactiveBlockMap,
    scrollIndex: NativeVerticalScrollIndex,
    rootWindowBounds: Rect,
    totalPageCount: Int,
    initialScrollComplete: () -> Boolean,
    onLocationChanged: (NativeVerticalLocation) -> Unit
) {
    val publish by rememberUpdatedState(onLocationChanged)
    val progress = remember(paginator) { VerticalProgress() }
    LaunchedEffect(paginator, listState, blockLayoutMap, scrollIndex, rootWindowBounds, totalPageCount) {
        snapshotFlow {
            listState.sampleViewport(scrollIndex.items, totalPageCount, blockLayoutMap.tick, initialScrollComplete())
        }.collect { sample ->
            if (!sample.initialScrollComplete) return@collect
            val total = sample.totalPageCount
            if (total <= 0) return@collect
            blockLayoutMap.pruneDetached()
            val locator = resolveNativeVerticalFlowVisibleLocator(
                rootWindowBounds = rootWindowBounds,
                blockLayoutMap = blockLayoutMap
            ) ?: scrollIndex.items.getOrNull(sample.firstVisiblePageIndex)
                ?.let(::nativeVerticalNavigationTargetForItem)
            val visibleTextRanges = resolveNativeVerticalVisibleTextRanges(
                rootWindowBounds = rootWindowBounds,
                blockLayoutMap = blockLayoutMap
            )
            val progressPercent = when {
                sample.isAtEnd -> 100f
                sample.isAtStart -> 0f
                else -> scrollIndex.progressPercent(sample) ?: estimateNativeVerticalProgressPercent(
                    book = book,
                    locator = locator
                ) ?: 0f
            }
            val compatPage = nativeVerticalCompatPageForProgress(progressPercent, total)
            paginator.onUserScrolledTo(compatPage)
            val visibleChapterIndex = locator?.chapterIndex
                ?: scrollIndex.items.getOrNull(sample.firstVisiblePageIndex)?.chapterIndex
            val chapterPageInfo = visibleChapterIndex?.let { chapterIndex ->
                scrollIndex.chapterPageInfo(sample, paginator.chapterPageCounts[chapterIndex])
            }

            progress.next(sample, progressPercent, compatPage, locator, chapterPageInfo, visibleTextRanges)?.let(publish)
        }
    }
}

private fun LazyListState.sampleViewport(
    flowItems: List<NativeVerticalFlowItem>,
    totalPageCount: Int,
    layoutTick: Int,
    initialScrollComplete: Boolean
): NativeVerticalViewportSample {
    val layout = layoutInfo
    val visibleItems = layout.visibleItemsInfo
    val firstVisibleItemSize = visibleItems
        .firstOrNull { it.index == firstVisibleItemIndex }
        ?.size
        ?: 0
    val lastVisibleItem = visibleItems.lastOrNull()
    // The last screen can still grow as short chapter placeholders load.
    // Don't stop auto-scroll or report 100% until that viewport has settled.
    val isAtEnd = flowItems.isNotEmpty() && layout.totalItemsCount == flowItems.size &&
        lastVisibleItem?.index == flowItems.lastIndex &&
        lastVisibleItem.offset + lastVisibleItem.size <= layout.viewportEndOffset &&
        visibleItems.all { isSettledVerticalItem(flowItems.getOrNull(it.index), it.key) }
    return NativeVerticalViewportSample(
        firstVisiblePageIndex = firstVisibleItemIndex,
        firstVisiblePageScrollOffset = firstVisibleItemScrollOffset,
        firstVisibleItemSize = firstVisibleItemSize,
        isAtStart = firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0,
        isAtEnd = isAtEnd,
        totalPageCount = totalPageCount,
        layoutTick = layoutTick,
        initialScrollComplete = initialScrollComplete
    )
}

// Compare with the last published position, so small moves accumulate. Keep one
// reference across chapter backfill and bounds changes, reset it on reflow.
internal class VerticalProgress {
    private var previous: NativeVerticalLocation? = null

    fun next(
        sample: NativeVerticalViewportSample,
        progressPercent: Float,
        compatPage: Int,
        locator: Locator?,
        chapterPageInfo: NativeVerticalChapterPageInfo?,
        visibleTextRanges: List<NativeVerticalVisibleTextRange>
    ): NativeVerticalLocation? {
        val last = previous
        if (last != null && last.compatPageIndex == compatPage &&
            last.compatTotalPages == sample.totalPageCount &&
            last.isAtEnd == sample.isAtEnd &&
            abs(progressPercent - last.progressPercent) < 0.05f &&
            last.locator == locator && last.chapterPageInfo == chapterPageInfo &&
            last.visibleTextRanges == visibleTextRanges
        ) return null

        return NativeVerticalLocation(
            locator = locator,
            chapterIndex = locator?.chapterIndex,
            progressPercent = progressPercent,
            compatPageIndex = compatPage,
            compatTotalPages = sample.totalPageCount,
            firstVisibleItemIndex = sample.firstVisiblePageIndex,
            firstVisibleItemScrollOffset = sample.firstVisiblePageScrollOffset,
            firstVisibleItemSize = sample.firstVisibleItemSize,
            isAtStart = sample.isAtStart,
            isAtEnd = sample.isAtEnd,
            visibleTextRanges = visibleTextRanges,
            chapterPageInfo = chapterPageInfo
        ).also { previous = it }
    }
}
