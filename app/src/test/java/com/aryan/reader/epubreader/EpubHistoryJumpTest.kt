package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.BookPaginator
import com.aryan.reader.paginatedreader.Locator
import com.aryan.reader.shared.ReaderLocator
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubHistoryJumpTest {
    private val location = Locator(2, 4, 9)

    private fun jump(cfi: String, page: Int? = null, paginator: BookPaginator? = null) =
        EpubHistoryJump(ReaderLocator(chapterIndex = 2, pageIndex = page, cfi = cfi), 4, paginator) { _, _ -> location }

    @Test
    fun webTargetsRetainPixelsFragmentAndOccurrence() {
        assertEquals(HistoryAnchor.Scroll(879), jump("android-scroll:879").anchor)
        assertEquals(HistoryAnchor.Scroll(0), jump("android-scroll:?").anchor)
        assertEquals(HistoryAnchor.Fragment("part:1"), jump("android-fragment:part:1").anchor)
        assertEquals(HistoryAnchor.Search(3, 7), jump("android-search:3:7").anchor)
        assertEquals(HistoryAnchor.Search(0, 0), jump("android-search:bad").anchor)
        assertEquals(HistoryAnchor.Chapter, jump("android-page:56").anchor)
    }

    @Test
    fun stableTextPositionWinsOverStalePage() = runTest {
        val paginator = mockk<BookPaginator>()
        coEvery { paginator.findStablePageForLocator(location) } returns 8
        for (cfi in listOf("android-locator:2:4:9", "/4/2")) {
            val jump = jump(cfi, 5, paginator)
            val landing = EpubHistoryJump.Landing(8, location)
            assertEquals(landing, jump.paginated(10))
            assertEquals(landing, jump.nativeVertical(10))
        }
    }

    @Test
    fun paginatedFallbackDependsOnTheAnchorKind() = runTest {
        val paginator = mockk<BookPaginator>()
        coEvery { paginator.findStablePageForLocator(location) } returns null
        coEvery { paginator.findStableChapterStartPage(2) } returns 3
        assertNull(jump("android-locator:bad", 10, paginator).paginated(10))
        assertNull(jump("android-locator:2:4:9", null, paginator).paginated(10))
        assertEquals(EpubHistoryJump.Landing(5, null), jump("/4/2", 5, paginator).paginated(10))
        assertEquals(EpubHistoryJump.Landing(3, Locator(2, 0, 0), true), jump("/4/2", 10, paginator).paginated(10))
    }

    @Test
    fun nativeCanScrollBeforePagingAndRetainsSearchBlock() = runTest {
        val jump = jump("android-search:3:7", 14)
        assertEquals(EpubHistoryJump.Landing(14, Locator(2, 60, 0)), jump.nativeVertical(0))
        assertEquals(EpubHistoryJump.Landing(null, Locator(2, 60, 0)), jump.nativeVertical(10))
        assertNull(jump.paginated(0))
    }

    @Test
    fun nativeResolvesFragmentAndKeepsItEvenWithOnlyAChapterPage() = runTest {
        val paginator = mockk<BookPaginator>()
        coEvery { paginator.findStableLocatorForAnchor(2, "part") } returns location
        coEvery { paginator.findStablePageForLocator(location) } returns null
        coEvery { paginator.findStableChapterStartPage(2) } returns 6
        assertEquals(EpubHistoryJump.Landing(6, location), jump("android-fragment:part", null, paginator).nativeVertical(9))
    }

    @Test
    fun cancelledLookupNeverFallsThroughToTheDirectPage() = runTest {
        val entry = ReaderLocator(chapterIndex = 12, pageIndex = 7, cfi = "/4/2")
        var chapterRead: Int? = null
        val jump = EpubHistoryJump(entry, 4, mockk<BookPaginator>()) { chapter, _ ->
            chapterRead = chapter
            awaitCancellation()
        }
        val job = launch {
            jump.paginated(10)
            error("Cancelled lookup produced a destination")
        }
        testScheduler.runCurrent()
        assertEquals(4, chapterRead)
        job.cancelAndJoin()
    }
}
