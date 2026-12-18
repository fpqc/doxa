package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.NativeVerticalVisibleTextRange
import org.junit.Assert.*
import org.junit.Test
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.pdf.PdfPageLayout
import io.github.fpqc.doxa.pdf.pdfViewportPages

class SpeechReturnTest {
    @Test fun evenPartialVisibilityHidesReturnUntilTheChunkLeaves() {
        val ranges = listOf(NativeVerticalVisibleTextRange(1, 2, 10, 30))
        assertFalse(speechOutsideViewport(ranges, 1, 2, 5, 6))
        assertFalse(speechOutsideViewport(ranges, 1, 2, 29, 9))
        assertTrue(speechOutsideViewport(ranges, 1, 2, 5, 5))
        assertTrue(speechOutsideViewport(ranges, 1, 2, 30, 4))
        assertTrue(speechOutsideViewport(ranges, 0, 2, 15, 2))
        assertTrue(speechOutsideViewport(emptyList(), 1, 2, 10, 12))
    }

    @Test fun pdfPrefetchDoesNotCountAsVisible() {
        val pages = List(5) { PdfPageLayout(it, it * 110, 100, 80, 80.dp, 100.dp) }
        assertEquals(2..3, pdfViewportPages(pages, 215f, 440f))
        assertEquals(1..4, pdfViewportPages(pages, 209f, 441f))
        assertTrue(pdfViewportPages(pages, 210f, 220f).isEmpty())
    }
}
