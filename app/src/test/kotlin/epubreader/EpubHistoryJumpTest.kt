package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.reader.ReaderJumpHistory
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

    @Test fun rotationKeepsTheVisitedTextAndNeverReusesAnOldPageOffset() = runTest {
        val portrait = Any()
        val landscape = Any()
        val marker = EpubOverviewReturn(OverviewPagePosition(2, 15))
        val origin = EpubOverviewOrigin(marker, portrait, location)
        val book = mockk<BookPaginator>()
        assertEquals(false, origin.needsResolution(portrait))
        assertEquals(true, origin.needsResolution(landscape))
        assertNull(origin.resolve(null))
        coEvery { book.findStablePageForLocator(location) } returns 2052
        assertEquals(2052, origin.resolve(book))
        assertEquals(marker, origin.marker)
        val unanchored = EpubOverviewOrigin(marker, portrait, null)
        assertEquals(true, unanchored.needsResolution(landscape))
        assertNull(unanchored.resolve(book))
    }

    @Test fun markerUsesItsOwnThumbnailAndStaysDismissedAcrossLaterTurns() {
        val origin = location.toEpubJumpLocator(6)
        val target = Locator(3, 1, 0).toEpubJumpLocator(50)
        val history = ReaderJumpHistory().record(origin, target, 4)
        val visit = EpubReturnVisit()
        val first = EpubOverviewReturn(OverviewPagePosition(2, 0))
        val second = EpubOverviewReturn(OverviewPagePosition(3, 0))
        visit.landed(history, origin, first)
        assertEquals(origin, visit.marker(history, 100))
        assertEquals(first, visit.preview(origin))
        assertNull(visit.preview(target))
        visit.dismiss()
        assertNull(visit.marker(history, 100))
        assertEquals(origin, history.backLocator)
        val back = history.stepBack()
        visit.landed(back, target, second)
        assertEquals(target, visit.marker(back, 100))
        assertEquals(second, visit.preview(target))
        assertEquals(first, visit.preview(origin))
        assertNull(visit.marker(history, 100))
    }

    @Test fun sliderPreservesVerticalTextOffsetAndRespectsNewerOverviewReturns() = runTest {
        val origin = location.toEpubJumpLocator(pageIndex = 6)
        val target = Locator(3, 1, 0).toEpubJumpLocator(pageIndex = 50)
        val history = ReaderJumpHistory().record(origin, target, 4)
        assertNull(history.sliderReturn(preferOverview = true, pageCount = 100))
        assertNull(history.sliderReturn(preferOverview = false, pageCount = 6))
        val marker = history.sliderReturn(preferOverview = false, pageCount = 100)!!
        val jump = EpubHistoryJump(marker, 3, null) { _, _ -> error("Expected native anchor") }
        assertEquals(EpubHistoryJump.Landing(6, location), jump.nativeVertical(100))
        assertEquals(target, history.stepBack().sliderReturn(false, 100))
    }

    private fun jump(cfi: String, page: Int? = null, paginator: BookPaginator? = null) =
        EpubHistoryJump(ReaderLocator(chapterIndex = 2, pageIndex = page, cfi = cfi), 4, paginator) { _, _ -> location }

    @Test
    fun fragmentAndChapterTargetsRemainDistinct() {
        assertEquals(HistoryAnchor.Fragment("part:1"), jump("android-fragment:part:1").anchor)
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
        coEvery { paginator.findStableSpineStartPage(2) } returns 3
        assertNull(jump("android-locator:bad", 10, paginator).paginated(10))
        assertNull(jump("android-locator:2:4:9", null, paginator).paginated(10))
        assertEquals(EpubHistoryJump.Landing(5, null), jump("/4/2", 5, paginator).paginated(10))
        assertEquals(EpubHistoryJump.Landing(3, Locator(2, 0, 0), true), jump("/4/2", 10, paginator).paginated(10))
    }

    @Test
    fun nativeCanScrollBeforePagingAndRetainsTheBlock() = runTest {
        val jump = jump("android-locator:2:60:0", 14)
        assertEquals(EpubHistoryJump.Landing(14, Locator(2, 60, 0)), jump.nativeVertical(0))
        assertEquals(EpubHistoryJump.Landing(null, Locator(2, 60, 0)), jump.nativeVertical(10))
        assertNull(jump.paginated(0))
    }

    @Test
    fun nativeResolvesFragmentAndKeepsItEvenWithOnlyAChapterPage() = runTest {
        val paginator = mockk<BookPaginator>()
        coEvery { paginator.findStableLocatorForAnchor(2, "part") } returns location
        coEvery { paginator.findStablePageForLocator(location) } returns null
        coEvery { paginator.findStableSpineStartPage(2) } returns 6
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

    @Test
    fun libraryReturnRestoresStoredTextBeforeDecodingHistoryInBothModes() = runTest {
        val paginator = mockk<BookPaginator>()
        coEvery { paginator.findStablePageForLocator(location) } returns 8
        for (cfi in listOf(null, "/4/2")) {
            val origin = ReaderLocator(chapterIndex = 2, blockIndex = 4, charOffset = 8, cfi = cfi)
            val entry = origin.librarySearchOrigin {
                assertEquals(Locator(2, 4, 8), it)
                location
            }
            val jump = EpubHistoryJump(entry, 4, paginator) { _, _ -> error("coarse CFI") }
            val expected = EpubHistoryJump.Landing(8, location)
            assertEquals(expected, jump.paginated(10))
            assertEquals(expected, jump.nativeVertical(10))
        }
    }

    @Test
    fun libraryReturnPreservesPartialAndInvalidOriginsForNormalFallback() = runTest {
        val partial = ReaderLocator(chapterIndex = 2, blockIndex = 4, cfi = "/4/2")
        for (origin in listOf(partial, partial.copy(charOffset = -1), ReaderLocator(chapterIndex = 2))) {
            assertEquals(origin, origin.librarySearchOrigin { error("no complete position") })
        }
    }
}
