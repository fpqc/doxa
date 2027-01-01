package io.github.fpqc.doxa.paginatedreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VerticalProgressTest {
    private val sample = NativeVerticalViewportSample(
        firstVisiblePageIndex = 4,
        firstVisiblePageScrollOffset = 250,
        firstVisibleItemSize = 1000,
        isAtStart = false,
        isAtEnd = false,
        totalPageCount = 50,
        layoutTick = 1,
        initialScrollComplete = true
    )
    private val progress = VerticalProgress()
    private val point = Locator(chapterIndex = 2, blockIndex = 10, charOffset = 100)
    private val range = NativeVerticalVisibleTextRange(2, 10, 380, 520)

    @Test fun smallMovesAccumulateFromPublishedSampleAndReflowStartsFresh() {
        fun report(offset: Int, percent: Float, owner: VerticalProgress = progress) =
            owner.next(sample.copy(firstVisiblePageScrollOffset = offset, layoutTick = offset),
                percent, 20, point, null, emptyList())

        assertNotNull(report(250, 40f))
        assertNull(report(251, 40.02f))
        assertNull(report(252, 40.04f))
        assertEquals(253, report(253, 40.06f)?.firstVisibleItemScrollOffset)
        assertNull(report(253, 40.06f))
        assertNotNull(report(253, 40.06f, VerticalProgress()))
    }

    @Test fun samePercentCanStillChangePageChapterTextOrEnd() {
        val info = NativeVerticalChapterPageInfo(3, 7)
        val ranges = listOf(range)
        assertNotNull(progress.next(sample, 99.99f, 48, null, null, emptyList()))
        assertNotNull(progress.next(sample, 99.99f, 49, null, null, emptyList()))
        assertNotNull(progress.next(sample, 99.99f, 49, point, null, emptyList()))
        assertNotNull(progress.next(sample, 99.99f, 49, point, info, emptyList()))
        assertNotNull(progress.next(sample, 99.99f, 49, point, info, ranges))
        val tail = sample.copy(isAtEnd = true)
        assertNotNull(progress.next(tail, 100f, 49, point, info, ranges))
        assertNull(progress.next(tail, 100f, 49, point, info, ranges))
        assertEquals(51, progress.next(tail.copy(totalPageCount = 51), 100f, 49, point, info, ranges)?.compatTotalPages)
    }

    @Test fun viewportPrefersMeasuredPointWhileDurableWritesPreferVisibleText() {
        val location = checkNotNull(progress.next(sample, 40f, 20, point, null, listOf(range)))
        assertEquals(point, location.viewportAnchor())
        assertEquals(point.copy(charOffset = 380), location.locatorForPersistence())
        assertEquals(location.locatorForPersistence(), location.copy(locator = null).viewportAnchor())
        assertNull(location.copy(locator = null, visibleTextRanges = emptyList()).viewportAnchor())
    }
}
