package io.github.fpqc.doxa.pdf

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfSpreadDropTest {
    @Test fun crossingGutterChoosesDestinationSheetInMixedSizeSpread() {
        val pages = pdfSpreadSheets(listOf(2, 3), 1000f, 400f, 20f, false) { if (it == 2) .5f else 1f }
        assertEquals(Rect(190f, 0f, 390f, 400f), pages[2])
        assertEquals(2, pages.pdfDropPage(399f))
        assertEquals(3, pages.pdfDropPage(401f))
        assertEquals(Rect(.25f, .5f, .5f, .75f),
            pages.getValue(3).pdfTextBoxDrop(Offset(510f, 200f), Size(.25f, .25f), 14f))
    }

    @Test fun displayOrderAndHostMirroringAreIndependent() {
        fun first(rtl: Boolean) = pdfSpreadSheets(listOf(3, 2), 800f, 400f, 0f, rtl) { 1f }.pdfDropPage(50f)
        assertEquals(3, first(false))
        assertEquals(2, first(true))
    }

    @Test fun standaloneCoverAndLargeBoxStayCenteredEvenWithPadding() {
        val page = pdfSpreadSheets(listOf(0), 800f, 400f, 20f, true) { .5f }.getValue(0)
        assertEquals(Rect(300f, 0f, 500f, 400f), page)
        assertEquals(Rect(0f, .25f, 1f, .75f), page.pdfTextBoxDrop(Offset(310f, 100f), Size(1f, .5f), 14f))
    }
}
