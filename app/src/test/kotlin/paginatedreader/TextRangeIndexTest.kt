package io.github.fpqc.doxa.paginatedreader

import org.junit.Assert.*
import org.junit.Test

class TextRangeIndexTest {
    private val ranges = listOf(
        TextRangeIndex(0, 4, 0, 226),
        TextRangeIndex(1, 17, 0, 100),
        TextRangeIndex(2, 17, 100, 226),
    )

    @Test
    fun caretAtParagraphEndKeepsTheFinalPageOfItsOwnBlock() {
        assertEquals(2, ranges.pageForTextPosition(Locator(185, 17, 226)))
    }

    @Test
    fun continuationWinsAtAnExactPageBreak() {
        assertEquals(2, ranges.pageForTextPosition(Locator(185, 17, 100)))
        assertEquals(1, ranges.pageForTextPosition(Locator(185, 17, 99)))
    }

    @Test
    fun unavailableTextStillUsesTheCallerFallback() {
        assertNull(ranges.pageForTextPosition(Locator(185, 18, 226)))
        assertNull(ranges.pageForTextPosition(Locator(185, 17, 227)))
    }
}
