package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class VerticalChaptersTest {
    private val paginator = mockk<BookPaginator>()
    private val placeholders = List(3) {
        NativeVerticalFlowChapter(it, "Chapter $it", emptyList(), isLoaded = false, estimatedLocationWeight = 4242)
    }
    private val flow = VerticalChapters(
        paginator,
        mockk<LazyListState> { every { firstVisibleItemIndex } returns 0 },
        placeholders,
        mutableStateOf(null),
        mutableStateOf(NativeVerticalScrollIndex(emptyList()))
    )

    @Test fun repeatedLocatorsReuseTheDisplayedIndexButNeverAReplacedPlaceholder() {
        val displayed = NativeVerticalScrollIndex.fromChapters(placeholders)
        assertSame(displayed.items, displayed.itemsFor(placeholders))

        val loaded = placeholders.map { it.copy(isLoaded = true) }
        assertEquals(NativeVerticalFlowItemKind.EMPTY_CHAPTER, displayed.itemsFor(loaded).first().kind)
        assertEquals(NativeVerticalFlowItemKind.UNLOADED_CHAPTER, displayed.items.first().kind)
        val replacement = NativeVerticalScrollIndex.fromChapters(loaded)
        assertSame(replacement.items, replacement.itemsFor(loaded))
    }

    @Test fun warmupResumesWhenScrollingStopsWithoutAdvancingTheClock() = runTest {
        val scrolling = mutableStateOf(true)
        val list = mockk<LazyListState> {
            every { firstVisibleItemIndex } returns 0
            every { isScrollInProgress } answers { scrolling.value }
            every { layoutInfo.visibleItemsInfo } returns emptyList()
        }
        val chapters = VerticalChapters(
            paginator, list, placeholders, mutableStateOf(placeholders),
            mutableStateOf(NativeVerticalScrollIndex.fromChapters(placeholders))
        )
        coEvery { paginator.getFlowBlocksForSpineItem(any()) } returns emptyList()
        chapters.didInitialScroll = true
        backgroundScope.launch { chapters.warmUp() }
        testScheduler.runCurrent()
        coVerify(exactly = 1) { paginator.getFlowBlocksForSpineItem(0) }
        coVerify(exactly = 0) { paginator.getFlowBlocksForSpineItem(1) }
        scrolling.value = false
        Snapshot.sendApplyNotifications()
        testScheduler.runCurrent()
        coVerify(exactly = 1) { paginator.getFlowBlocksForSpineItem(1) }
        // Idle prefetch still leaves a breather after each neighbour.
        coVerify(exactly = 0) { paginator.getFlowBlocksForSpineItem(2) }
    }

    @Test fun openingKeepsAnEarlierLocatorLoadAndStartsAtTheRequestedChapter() = runTest {
        coEvery { paginator.getFlowBlocksForSpineItem(any()) } returns emptyList()
        flow.ensurePlaceholders()
        assertTrue(flow.loadChapter(1, "locator"))
        flow.open(Locator(2, 0, 0), 0)
        assertFalse(flow.isFlowLoading)
        assertEquals(listOf(false, true, true), flow.chapters!!.map { it.isLoaded })
        assertEquals(4242, flow.chapters!![2].estimatedLocationWeight)
        assertTrue(flow.loadChapter(1, "visible"))
        coVerify(exactly = 1) { paginator.getFlowBlocksForSpineItem(1) }
        coVerify(exactly = 0) { paginator.getFlowBlocksForSpineItem(0) }
    }

    @Test fun retryableOpeningKeepsPlaceholderAndUsesPageFallback() = runTest {
        every { paginator.findChapterIndexForPage(52) } returns 1
        coEvery { paginator.getFlowBlocksForSpineItem(1) } returns null andThen emptyList()
        flow.open(null, 52)
        assertFalse(flow.isFlowLoading)
        assertEquals(placeholders, flow.chapters)
        assertTrue(flow.loadChapter(1, "placeholder_visible"))
        assertTrue(flow.chapters!![1].isLoaded)
        assertFalse(flow.loadChapter(3, "out_of_range"))
    }
}
