package io.github.fpqc.doxa.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTapStepTest {
    @Test fun outerEdgesTurnAndInnerEdgesStayInTheCenter() {
        for (rtl in listOf(false, true)) {
            val next = if (rtl) -1 else 1
            // Two 440px pages, 20px gutter, centered in a 1000px viewport.
            assertEquals(-next, pdfTapStep(50f, 50f, 1000f, rtl))
            assertEquals(0, pdfTapStep(430f, 50f, 1000f, rtl))
            assertEquals(0, pdfTapStep(10f, 510f, 1000f, rtl))
            assertEquals(next, pdfTapStep(390f, 510f, 1000f, rtl))
        }
    }

    @Test fun singlePageKeepsItsOriginalQuarterBoundaries() {
        assertEquals(-1, pdfTapStep(249f, 0f, 1000f, false))
        assertEquals(0, pdfTapStep(250f, 0f, 1000f, false))
        assertEquals(0, pdfTapStep(750f, 0f, 1000f, false))
        assertEquals(1, pdfTapStep(751f, 0f, 1000f, false))
    }

    @Test fun inkOwnsBothEdgeTapsAndPagerDragsUntilTheDockIsMinimized() {
        val ink = setOf(InkType.PEN, InkType.PENCIL, InkType.FOUNTAIN_PEN, InkType.ERASER,
            InkType.HIGHLIGHTER, InkType.HIGHLIGHTER_ROUND)
        for (tool in InkType.entries) {
            assertEquals(tool.name, tool in ink, pdfInkOwnsPageGesture(true, tool))
            assertEquals(tool.name, false, pdfInkOwnsPageGesture(false, tool))
        }
    }
}
