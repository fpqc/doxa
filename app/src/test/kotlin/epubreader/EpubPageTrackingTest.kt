package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.pager.PagerState
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubPageTrackingTest {
    private val page = Locator(0, 0, 2)
    private val exact = Locator(0, 1, 5)
    private val epub = mockk<EpubBook>()
    private val converter = mockk<LocatorConverter>()
    private val navigation = EpubReaderNavigationState()
    private val session = EpubLayoutSession(SourceLanding(null), null)
    private val progress = EpubBookProgress(listOf(EpubChapter("1", "file", "", "", "", "", plainTextLength = 100)))
    private val saved = mutableListOf<Pair<Locator, Float>>()
    private val position = EpubBookPosition(null, null, progress) { point, _, percent, _ ->
        saved.add(point to percent)
    }
    private val book = mockk<BookPaginator> {
        every { layoutSources } returns null
        every { getLocatorForPage(0) } returns page
        every { findChapterIndexForPage(0) } returns 0
        every { chapterStartPageIndices } returns java.util.concurrent.ConcurrentHashMap(mapOf(0 to 0))
        every { getCharactersScrolledInChapter(0, 0) } returns 2L
    }
    private val pager = mockk<PagerState> {
        every { currentPage } returns 0
        every { pageCount } returns 1
    }
    private val viewport = mockk<EpubViewport> {
        every { layout } returns session
        every { paginatedPagerState } returns pager
        every { currentRenderMode } returns RenderMode.PAGINATED
        every { currentSpreadFirstBookPage() } returns 0
        every { spreadToBookPage(0) } returns 0
    }
    private val pages = EpubPageTracking(viewport, position, navigation, epub, converter)

    @Test fun switchingTabsDuringReconfigurationFlushesOnceButExitResolvesTheAnchor() = runTest {
        session.attach(book, null, paged = true)
        position.locator.value = exact
        navigation.isPaginatedReconfigurationRestoring = true
        val anchor = Locator(0, 2, 9)
        navigation.paginatedReconfigurationAnchor = anchor
        coEvery { converter.getTextOffset(epub, anchor) } returns 55
        pages.capture("tab")
        pages.flush("dispose")
        assertEquals(listOf(exact to 5f), saved)
        pages.saveForExit(PageWait.RESTORING)
        assertEquals(anchor to 55f, saved.last())
    }

    @Test fun replacingTheLayoutNeverSavesTheInitialSpread() = runTest {
        session.attach(book, null, paged = true)
        position.locator.value = exact
        session.leave(exact, enteringPager = true)
        session.attach(book, exact, paged = true)
        pages.capture("tab")
        assertTrue(saved.isEmpty())
        assertEquals(exact, position.locator.value)
    }

    @Test fun finalSpreadIsCompleteOnlyAfterCounting() = runTest {
        session.attach(book, null, paged = true)
        every { book.preparingPageCounts } returns true
        pages.capture("tab")
        pages.saveForExit(PageWait.COUNTING)
        every { book.preparingPageCounts } returns false
        pages.capture("tab")
        pages.saveForExit(PageWait.NONE)
        assertEquals(listOf(page to 2f, page to 2f, page to 100f, page to 100f), saved)
    }

    @Test fun verticalTabResolvesOffsetButExitUsesViewportPercent() = runTest {
        session.attach(book, null, paged = false)
        every { viewport.currentRenderMode } returns RenderMode.VERTICAL_SCROLL
        every { viewport.currentNativeVerticalLocator() } returns exact
        every { viewport.nativeVerticalPercent } returns 35f
        every { viewport.nativeVerticalCurrentPage } returns 0
        every { viewport.nativeVerticalTotalPages } returns 1
        coEvery { converter.getTextOffset(epub, exact) } returns 30
        every { viewport.nativeVerticalProgress } returns 0f
        pages.capture("before landing")
        assertTrue(saved.isEmpty())
        assertTrue(requireNotNull(session.landing.destination(null, exact)).complete(exact))
        pages.capture("tab")
        pages.saveForExit(PageWait.NONE)
        assertEquals(listOf(exact to 30f, exact to 35f), saved)
    }
}
