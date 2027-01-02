package io.github.fpqc.doxa.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfRasterSizeTest {
    @Test fun extremeAspectRatiosStillHavePixels() {
        assertEquals(1 to 800, fitPdfPage(600, 800, 0.0001f, false))
        assertEquals(600 to 1, fitPdfPage(600, 800, 10000f, false))
    }

    @Test fun fittedAndVerticalPagesKeepTheirGeometry() {
        assertEquals(400 to 800, fitPdfPage(600, 800, 0.5f, false))
        assertEquals(600 to 800, fitPdfPage(600, 800, 0.5f, true))
        assertEquals(900 to 1200, pdfBaseBitmapSize(600, 800))
        assertEquals(3000 to 1, pdfBaseBitmapSize(4000, 1))
    }
}
