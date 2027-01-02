package io.github.fpqc.doxa.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfBookmarkTitleTest {
    @Test fun usesSixWordsAndTheSourceChapter() {
        assertEquals("a b c d e f...\nChapter", pdfBookmarkTitle(" a\nb  c d e f g h", "Page 4", "Chapter"))
    }

    @Test fun blankInsertionsHaveNoSourceText() {
        assertEquals("Page 4", pdfBookmarkTitle(" \n ", "Page 4", null))
    }
}
