package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.ConcurrentHashMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubPositionCaptureTest {
    private val progress = EpubBookProgress(List(2) { EpubChapter("$it", "file", "", "", "", "", plainTextLength = 100) })
    private val location = Locator(1, 2, 30)
    private val pages = mockk<BookPaginator>()

    private fun measured() {
        every { pages.chapterStartPageIndices } returns ConcurrentHashMap(mapOf(1 to 5))
        every { pages.getCharactersScrolledInChapter(1, 2) } returns 20L
    }

    @Test fun autosaveAndExitUseTheFirstPageOfTheSpreadButHonorTheLastSpread() {
        measured()
        every { pages.getLocatorForPage(7) } returns location
        every { pages.findChapterIndexForPage(7) } returns 1
        assertEquals(ReadingPosition(location, 60f), progress.pagedPosition(pages, 7, false))
        assertEquals(ReadingPosition(location, 100f), progress.pagedPosition(pages, 7, true, fallback = Locator(0, 0, 0)))
    }

    @Test fun reflowNeverReadsTheTransientFirstPage() {
        assertNull(progress.pagedPosition(pages, 0, false, restoring = true))
        assertEquals(ReadingPosition(location, null), progress.pagedPosition(pages, 0, false, true, location))
        assertEquals(ReadingPosition(location, null), progress.pagedPosition(null, 0, false, fallback = location))
    }

    @Test fun partialPageMetadataRetainsTheLocatorForExactExitOnly() {
        every { pages.getLocatorForPage(7) } returns location
        every { pages.findChapterIndexForPage(7) } returns null
        assertEquals(ReadingPosition(location, null), progress.pagedPosition(pages, 7, false))
        every { pages.getLocatorForPage(7) } returns null
        assertNull(progress.pagedPosition(pages, 7, false))
    }

    @Test fun verticalPrefersLiveProgressEvenAtZero() {
        assertNull(progress.verticalPosition(pages, null, 5f, 7, 8, 75f))
        assertEquals(ReadingPosition(location, 0f), progress.verticalPosition(pages, location, 0f, 7, 8, 75f))
        assertEquals(ReadingPosition(location, null), progress.verticalPosition(null, location, null, 7, 8, 75f))
        assertEquals(ReadingPosition(location, 75f), EpubBookProgress(emptyList()).verticalPosition(pages, location, null, 7, 8, 75f))
    }

    @Test fun verticalFallbackIncludesTheTextOffsetAndHonorsTheEnd() {
        measured()
        assertEquals(ReadingPosition(location, 65f), progress.verticalPosition(pages, location, null, 7, 9, 0f))
        assertEquals(ReadingPosition(location, 100f), progress.verticalPosition(pages, location, null, 7, 8, 0f))
    }
}
