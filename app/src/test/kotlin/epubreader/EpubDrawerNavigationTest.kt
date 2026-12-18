package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.epub.EpubTocEntry
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubDrawerNavigationTest {
    private val chapters = List(4) { EpubChapter("id$it", "repeat", "File $it", "", "", "", isInToc = it % 2 == 1) }
    private val image = EpubReaderImageReference("id", 9, "plate.png", "../plate.png", null, 3, "File", "inset", 2, null, null)

    @Test fun hiddenDocumentsDoNotRenumberRepeatedPaths() {
        val contents = DrawerContents(emptyList(), chapters)
        assertEquals(listOf("File 1", "File 3"), contents.rows.map { it.label })
        assertEquals(1, contents.fallbackChapter(0))
        assertEquals(3, contents.fallbackChapter(1))
        assertEquals(1, contents.active(3, null))
        assertNull(contents.active(2, null))
        assertNull(contents.fallbackChapter(2))
    }

    @Test fun publisherRowsKeepTheirOrderAndPreferTheExactFragment() {
        val rows = listOf(EpubTocEntry("Two", "repeat", "b", 1), EpubTocEntry("One", "repeat", "a", 0))
        val contents = DrawerContents(rows, chapters)
        assertEquals(rows, contents.rows)
        assertNull(contents.fallbackChapter(1))
        assertEquals(1, contents.active(3, "a"))
        assertEquals(0, contents.active(3, "missing"))
    }

    @Test fun imageIdentityIncludesBothElementAndOrdinal() = runTest {
        val book = mockk<BookPaginator>()
        val locator = Locator(3, 9, 0)
        coEvery { book.findStablePageForImageSource(3, "plate.png", "inset", 2) } returns (17 to locator)
        for (mode in RenderMode.entries) {
            assertEquals(DrawerLanding(17, locator, false), book.drawerImage(image, mode))
        }
    }

    @Test fun missingImageAndDocumentUseDifferentVerticalRequests() = runTest {
        val book = mockk<BookPaginator>()
        val start = Locator(3, 0, 0)
        val text = Locator(3, 4, 0)
        coEvery { book.findStablePageForImageSource(3, "plate.png", "inset", 2) } returns null
        coEvery { book.findStableChapterStartPage(3) } returns 15
        every { book.getLocatorForPage(15) } returns text
        assertEquals(DrawerLanding(15, null, true), book.drawerImage(image, RenderMode.VERTICAL_SCROLL))
        assertEquals(DrawerLanding(15, text, true), book.drawerChapter(3, RenderMode.VERTICAL_SCROLL))
        assertEquals(DrawerLanding(15, start, true), book.drawerImage(image, RenderMode.PAGINATED))
        assertEquals(DrawerLanding(15, start, true), book.drawerChapter(3, RenderMode.PAGINATED))
        coEvery { book.findStableChapterStartPage(3) } returns null
        assertNull(book.drawerChapter(3, RenderMode.PAGINATED))
        assertNull(book.drawerImage(image, RenderMode.VERTICAL_SCROLL))
    }
}
