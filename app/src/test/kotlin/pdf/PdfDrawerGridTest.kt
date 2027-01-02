package io.github.fpqc.doxa.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfDrawerGridTest {
    @Test fun rowsIncludePartialLastRowWithoutAnExtraEmptyRow() {
        assertEquals(listOf(0, 1, 1, 1, 2, 2, 2, 3), (0..7).map(::pdfDrawerRowCount))
        assertEquals(715827883, pdfDrawerRowCount(Int.MAX_VALUE))
    }
}
