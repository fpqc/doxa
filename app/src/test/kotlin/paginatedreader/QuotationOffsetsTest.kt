package io.github.fpqc.doxa.paginatedreader

import io.github.fpqc.doxa.shared.ReaderLocator
import org.junit.Assert.*
import org.junit.Test

class QuotationOffsetsTest {
    private fun paragraph(text: String, vararg runs: IntRange, index: Int = 0, path: String = "/4/2", start: Int = 0): SemanticParagraph =
        SemanticParagraph(text, runs.map { SemanticSpan(it.first, it.last + 1, CssStyle(), tag = "::before") },
            CssStyle(), null, path, start, index)

    private val old = paragraph("Read Alpha. Next word.")
    private val current = paragraph("Read “Alpha”. Next word.", 5..5, 11..11)
    private val mapping = requireNotNull(QuotationOffsets.between(listOf(old), listOf(current)))

    @Test fun repeatedOpenSaveDoesNotCompoundTheShift() {
        val stored = Locator(3, 0, 12)
        val live = Locator(3, 0, 14)
        assertEquals(live, mapping.position(stored))
        assertEquals(stored, mapping.reversed().position(live))
        assertEquals(live, mapping.position(requireNotNull(mapping.reversed().position(live))))
    }

    @Test fun selectionStartsAfterOpeningMarkAndEndsBeforeClosingMark() {
        val saved = ReaderLocator(blockIndex = 0, charOffset = 5, startOffset = 5, endOffset = 10, cfi = "/4/2:5")
        val expected = saved.copy(charOffset = 6, startOffset = 6, endOffset = 11, cfi = "/4/2:6")
        assertEquals(expected, mapping.annotation(saved))
        assertEquals(saved, mapping.reversed().annotation(expected))
    }

    @Test fun multiBlockSelectionMovesBothEndpointsAndChapterSeparator() {
        val last = paragraph("End", index = 1, path = "/4/4")
        val changed = paragraph("« End »", 0..1, 5..6, index = 1, path = "/4/4")
        val offsets = requireNotNull(QuotationOffsets.between(listOf(old, last), listOf(current, changed)))
        val saved = ReaderLocator(textQuote = "Alpha. Next word.\nEnd", startOffset = 5, endOffset = old.text.length + 4, cfi = "/4/2:5|/4/4:3")
        val live = saved.copy(textQuote = "Alpha\u201d. Next word.\n\u00ab End", startOffset = 6, endOffset = old.text.length + 8, cfi = "/4/2:6|/4/4:5")
        assertEquals(live, offsets.annotation(saved))
        assertEquals(saved, offsets.reversed().annotation(live))
    }

    @Test fun chunkSplitChangesBlockButPreservesElementOffsetAndLiteralPunctuation() {
        val offsets = requireNotNull(QuotationOffsets.between(
            listOf(paragraph("“A”BC")),
            listOf(paragraph("“A”«", 3..3), paragraph("BC", index = 1, start = 4))
        ))
        assertEquals(Locator(1, 1, 5), offsets.position(Locator(1, 0, 4)))
        assertEquals(Locator(1, 0, 1), offsets.position(Locator(1, 0, 1)))
    }

    @Test fun keepExplicitOuterMarksAndUnverifiedTextForQuoteFallback() {
        val live = ReaderLocator(startOffset = 5, endOffset = 12, textQuote = "\u201cAlpha\u201d")
        assertEquals(live.textQuote, mapping.reversed().annotation(live)?.textQuote)
        val stale = live.copy(startOffset = 6, endOffset = 18, textQuote = "Alpha!. Next")
        assertEquals(stale.textQuote, mapping.reversed().annotation(stale)?.textQuote)
    }

    @Test fun mismatchedTextAndUnknownPathsAreNotGuessed() {
        assertNull(QuotationOffsets.between(listOf(old), listOf(paragraph("Another chapter"))))
        assertNull(mapping.annotation(ReaderLocator(cfi = "/4/8:1")))
        assertNull(mapping.position(Locator(0, 0, 1000)))
    }
}
