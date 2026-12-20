package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.pdf.data.VirtualPage
import org.junit.Assert.assertEquals
import org.junit.Test
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.epubreader.SourceLanding
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.data.IndexedSource
import io.github.fpqc.doxa.paginatedreader.data.LayoutSources
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest

class PdfTextPositionTest {
    @Test fun switchingUsesTheResolvedMarkerAndReturningFollowsTheNewHead() = runTest {
        val layout = mockk<LayoutSources>()
        val source = mockk<IndexedSource>()
        val text = "— Page 1 —\nabc\n— Page 2 —\ndef\n— Page 3 —\nghi"
        val target = SourcePoint(0, text.indexOf("— Page 2"))
        val pageTwo = Locator(0, 2, 0)
        val pageThree = Locator(0, 5, 1)
        every { source.logical.text } returns text
        coEvery { layout.source(0) } returns source
        coEvery { layout.resolve(target, nearest = true) } returns pageTwo
        coEvery { layout.capture(pageThree) } returns SourcePoint(0, text.lastIndex)
        val landing = SourceLanding(null, pdfPage = 1)
        landing.attach(layout, null, freshPager = true)
        val head = Locator(0, 0, 0)
        val destination = requireNotNull(landing.destination(layout, head))
        assertEquals(pageTwo, destination.locator)
        check(destination.complete(head))
        assertEquals(1, originalPdfPage(landing.capture(head)))
        landing.observe(pageThree)
        assertEquals(2, originalPdfPage(landing.capture(pageThree)))
    }

    @Test fun markersAreWholeParagraphsInUtf16Coordinates() {
        val text = "— Page 1 —\nText — Page 5 — quoted 📚\n— Page 2 —\n— Page 3 —\nend"
        assertEquals(listOf(0 to 0, 1 to text.indexOf("— Page 2"), 2 to text.indexOf("— Page 3")),
            pdfPageMarkers(text).toList())
    }

    @Test fun blankPagesDoNotShiftPhysicalPageNumbers() {
        val blank = VirtualPage.BlankPage("blank", 10, 10)
        val layout = listOf(VirtualPage.PdfPage(0), blank, VirtualPage.PdfPage(1), blank)
        assertEquals(1, textPageForDisplay(layout, 1))
        assertEquals(1, textPageForDisplay(layout, 2))
        assertEquals(1, textPageForDisplay(layout, 3))
        assertEquals(2, displayPageForText(layout, 1, 0))
        assertEquals(3, displayPageForText(layout, null, 3))
        assertEquals(3, displayPageForText(layout, 9, 3))
        assertEquals(6, displayPageForText(null, 6, 1))
    }
}
