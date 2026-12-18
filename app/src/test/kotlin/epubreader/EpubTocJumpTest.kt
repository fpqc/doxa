package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.epub.EpubTocEntry
import io.github.fpqc.doxa.epub.SourceDocument
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.epub.SourceToc
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.data.LayoutSources
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubTocJumpTest {
    private val parent = EpubTocEntry("Heading", "a", "one", 0)
    private val child = EpubTocEntry("Child", "a", "two", 1)
    private val missing = EpubTocEntry("Broken", "missing", null, 1)
    private val book = EpubBook("test", "test", "", "en", null,
        chapters = listOf(EpubChapter("id", "a", "Title", "", "", "")),
        tableOfContents = listOf(parent, child, missing))

    @Test fun onlyUnresolvedDocumentsUseAnotherRow() {
        assertNull(book.tocJump(-1))
        assertNull(book.tocJump(3))
        assertEquals(parent, book.tocJump(2)?.row)
        assertEquals(child, book.copy(tableOfContents = listOf(missing, child)).tocJump(0)?.row)
        assertNull(book.copy(tableOfContents = listOf(missing)).tocJump(0))
    }

    @Test fun headingsOnOnePageRetainDistinctSourceAndScrollTargets() = runTest {
        val sources = mockk<LayoutSources>()
        val pages = mockk<BookPaginator>()
        every { pages.layoutSources } returns sources
        val toc = SourceToc.resolve(listOf(SourceDocument(0, "a", "Title")), book.tableOfContents, emptyList()) {
            sequenceOf("one" to 10, "two" to 30)
        }
        coEvery { sources.toc() } returns toc
        for ((index, offset) in listOf(10, 30).withIndex()) {
            val jump = requireNotNull(book.tocJump(index))
            val point = SourcePoint(0, offset)
            val exact = Locator(0, 1, offset)
            coEvery { sources.resolve(point, nearest = true) } returns exact
            coEvery { pages.findStablePageForLocator(exact) } returns 4
            val anchor = jump.anchor(pages)
            assertEquals(point, anchor.marker)
            for (mode in RenderMode.entries) {
                assertEquals(EpubTocJump.Landing(4, exact), jump.landing(pages, mode, anchor))
            }
        }
    }

    @Test fun verticalPrefersAnInlineAnchorWhilePagedUsesThePageStart() = runTest {
        val jump = requireNotNull(book.tocJump(1))
        val pages = mockk<BookPaginator>()
        every { pages.layoutSources } returns null
        val anchor = jump.anchor(pages)
        val inline = Locator(0, 5, 3)
        val top = Locator(0, 2, 0)
        coEvery { pages.findStableLocatorForAnchor(0, "two") } returns inline
        coEvery { pages.findStablePageForLocator(inline) } returns 2
        coEvery { pages.findStablePageForAnchor(0, "two") } returns 2
        every { pages.getLocatorForPage(2) } returns top
        assertEquals(EpubTocJump.Landing(2, inline), jump.landing(pages, RenderMode.VERTICAL_SCROLL, anchor))
        assertEquals(EpubTocJump.Landing(2, top), jump.landing(pages, RenderMode.PAGINATED, anchor))
    }

    @Test fun missingAnchorFallsBackToItsDocumentOrFailsWithoutAPage() = runTest {
        val pages = mockk<BookPaginator>()
        val jump = requireNotNull(book.tocJump(1))
        val anchor = EpubTocJump.Anchor(null, null)
        coEvery { pages.findStableLocatorForAnchor(0, "two") } returns null
        coEvery { pages.findStablePageForAnchor(0, "two") } returns null
        every { pages.getLocatorForPage(1) } returns null
        for (mode in RenderMode.entries) {
            coEvery { pages.findStableChapterStartPage(0) } returns 1
            assertEquals(EpubTocJump.Landing(1, null), jump.landing(pages, mode, anchor))
            coEvery { pages.findStableChapterStartPage(0) } returns null
            assertNull(jump.landing(pages, mode, anchor))
        }
    }

    @Test(expected = CancellationException::class)
    fun cancellationDoesNotStartFallbackNavigation() = runTest {
        val pages = mockk<BookPaginator>()
        val sources = mockk<LayoutSources>()
        every { pages.layoutSources } returns sources
        coEvery { sources.toc() } throws CancellationException()
        requireNotNull(book.tocJump(1)).anchor(pages)
    }
}
