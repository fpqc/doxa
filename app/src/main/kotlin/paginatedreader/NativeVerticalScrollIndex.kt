package io.github.fpqc.doxa.paginatedreader

import kotlin.math.roundToInt

/**
 * One immutable flow snapshot. Loading a placeholder replaces the snapshot, but scrolling,
 * layout ticks and newly available page counts can all reuse its weights. The Android flow
 * emits each spine item as one contiguous run, including its leading zero-weight gap.
 */
internal class NativeVerticalScrollIndex private constructor(
    val items: List<NativeVerticalFlowItem>,
    private val source: List<NativeVerticalFlowChapter>?,
) {
    constructor(items: List<NativeVerticalFlowItem>) : this(items, null)

    companion object {
        fun fromChapters(chapters: List<NativeVerticalFlowChapter>) =
            NativeVerticalScrollIndex(buildNativeVerticalFlowItems(chapters), chapters)
    }

    // A locator can arrive after a chapter load but before LazyColumn adopts the new index.
    // Never resolve the new blocks against the previous placeholder positions.
    fun itemsFor(chapters: List<NativeVerticalFlowChapter>): List<NativeVerticalFlowItem> =
        if (source === chapters) items else buildNativeVerticalFlowItems(chapters)


    private val prefix = LongArray(items.size + 1)
    private val chapterStart = IntArray(items.size)
    private val chapterEnd = IntArray(items.size)

    init {
        var start = 0
        var chapter = -1
        items.forEachIndexed { index, item ->
            if (item.chapterIndex != chapter) {
                chapterEnd.fill(index, start, index)
                start = index
                chapter = item.chapterIndex
            }
            chapterStart[index] = start
            prefix[index + 1] = prefix[index] + item.locationWeight.coerceAtLeast(0)
        }
        chapterEnd.fill(items.size, start)
    }

    // Subtract the chapter prefix before converting to Float so short chapters late in a
    // large book retain their local precision. Keep the reader's original rounding order.
    private fun position(sample: NativeVerticalViewportSample, index: Int, start: Int): Float {
        val fraction = if (sample.firstVisibleItemSize > 0) {
            (sample.firstVisiblePageScrollOffset.toFloat() / sample.firstVisibleItemSize).coerceIn(0f, 1f)
        } else 0f
        return (prefix[index] - prefix[start]) + (prefix[index + 1] - prefix[index]) * fraction
    }

    fun progressPercent(sample: NativeVerticalViewportSample): Float? {
        val total = prefix.last()
        if (total == 0L) return null
        val index = sample.firstVisiblePageIndex.coerceIn(0, chapterStart.lastIndex)
        return (position(sample, index, 0).toDouble() / total * 100.0).toFloat().coerceIn(0f, 100f)
    }

    fun chapterPageInfo(sample: NativeVerticalViewportSample, chapterPageCount: Int?): NativeVerticalChapterPageInfo? {
        val pages = chapterPageCount?.takeIf { it > 0 } ?: return null
        if (chapterStart.isEmpty()) return NativeVerticalChapterPageInfo(1, pages)
        val index = sample.firstVisiblePageIndex.coerceIn(0, chapterStart.lastIndex)
        val start = chapterStart[index]
        val weight = prefix[chapterEnd[index]] - prefix[start]
        if (weight == 0L) return NativeVerticalChapterPageInfo(1, pages)
        val progress = (position(sample, index, start) / weight).coerceIn(0f, 1f)
        return NativeVerticalChapterPageInfo((progress * (pages - 1)).roundToInt() + 1, pages)
    }

    fun itemIndexForProgress(progressPercent: Float): Int? {
        if (chapterStart.isEmpty()) return null
        val fraction = progressPercent.coerceIn(0f, 100f) / 100f
        val total = prefix.last()
        if (total == 0L) return (fraction * chapterStart.lastIndex).roundToInt()
        // Lower bound preserves the preceding weighted item at exact boundaries. Never
        // land on leading chapter gaps, even at zero percent.
        val target = (total * fraction).coerceAtLeast(1f)
        var low = 0
        var high = chapterStart.lastIndex
        while (low < high) {
            val mid = low + (high - low) / 2
            if (prefix[mid + 1] < target) low = mid + 1 else high = mid
        }
        return low
    }
}
