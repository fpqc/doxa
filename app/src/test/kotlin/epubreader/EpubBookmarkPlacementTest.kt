package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.text.AnnotatedString
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.BookmarkPageStarts
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.paginatedreader.Page
import io.github.fpqc.doxa.paginatedreader.ParagraphBlock
import io.github.fpqc.doxa.paginatedreader.ReadingSpreads
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubBookmarkPlacementTest {
    private val converter = mockk<LocatorConverter>()
    private val chapter = mockk<EpubChapter> { every { title } returns "One" }
    private val epub = EpubBook("test", "Book", "", "en", null, chapters = listOf(chapter))
    private val counts = ConcurrentHashMap(mapOf(0 to 10))
    private val pages = mockk<BookPaginator> {
        every { totalPageCount } returns 10
        every { chapterStartPageIndices } returns ConcurrentHashMap(mapOf(0 to 0))
        every { chapterPageCounts } returns counts
        every { findChapterIndexForPage(any()) } returns 0
        every { getPageContent(any()) } answers {
            Page(listOf(ParagraphBlock(AnnotatedString("Page " + firstArg<Int>()), blockIndex = 1, cfi = "block")))
        }
    }
    private val viewport = mockk<EpubViewport> {
        every { paginator } returns pages
        every { isTwoPageSpread } returns true
    }

    private fun create(scope: CoroutineScope): EpubBookmarkPlacement {
        val session = AnnotationSession(AnnotationRecords(), AnnotationWrites(scope)) { _, _ -> }
        val starts = BookmarkPageStarts().apply { publish(intArrayOf(0)) }
        return EpubBookmarkPlacement(EpubBookmarkIndex(session, starts, ReadingSpreads()), epub, converter, mockk())
    }

    @Test fun verticalTapFreezesLocatorAndMetadataBeforeDispatch() = runTest {
        val placement = create(this)
        val tapped = Locator(0, 1, 4)
        val cfi = CompletableDeferred<String>()
        every { viewport.currentNativeVerticalLocator() } returns tapped
        every { viewport.verticalBookmarkPage() } returns 3
        coEvery { converter.getCfiFromLocator(epub, tapped) } coAnswers { cfi.await() }
        placement.toggleVertical(viewport, null, this)
        every { viewport.currentNativeVerticalLocator() } returns Locator(0, 1, 50)
        every { viewport.verticalBookmarkPage() } returns 9
        counts[0] = 12
        testScheduler.runCurrent()
        assertTrue(placement.index.bookmarks.isEmpty())
        cfi.complete("resolved")
        testScheduler.advanceUntilIdle()
        val mark = placement.index.bookmarks.single()
        assertEquals(tapped, mark.locator.toAndroidLocatorOrNull())
        assertEquals("Page 3", mark.snippet)
        assertEquals(4, mark.pageInChapter)
        assertEquals(10, mark.totalPagesInChapter)
        placement.toggleVertical(viewport, mark, this)
        assertTrue(placement.index.bookmarks.isEmpty())
    }

    @Test fun spreadTapTargetsTheLeadingPageAndRemovesTheSameMark() = runTest {
        val placement = create(this)
        placement.toggleSpread(viewport, 2)
        assertEquals("Page 4", placement.index.bookmarks.single().snippet)
        placement.toggleSpread(viewport, 2)
        assertTrue(placement.index.bookmarks.isEmpty())
    }
}
