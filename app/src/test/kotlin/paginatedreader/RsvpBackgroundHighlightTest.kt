package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.AnnotatedString
import io.github.fpqc.doxa.shared.reader.RsvpWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RsvpBackgroundHighlightTest {
    private val slice = ParagraphBlock(AnnotatedString("hello"), blockIndex = 7, startCharOffsetInSource = 10)
    private val mark = RsvpBackgroundHighlight(2, 7, 11, 14, 12, 13)

    @Test
    fun rejectsMismatchedChapterOrBlock() {
        assertNull(mark.localRangeFor(null, slice))
        assertNull(mark.localRangeFor(3, slice))
        assertNull(mark.localRangeFor(2, slice.copy(blockIndex = 8)))
    }

    @Test
    fun convertsSourceOffsetsToSliceOffsets() {
        assertEquals(RsvpLocalHighlight(1, 4, 2, 3, false), mark.localRangeFor(2, slice))
    }

    @Test
    fun clipsWordAndPivotToSliceBoundaries() {
        val crossingStart = mark.copy(wordStart = 8, pivotStart = 9, pivotEnd = 11)
        val crossingEnd = mark.copy(wordEnd = 17, pivotStart = 15, pivotEnd = 17)
        assertEquals(RsvpLocalHighlight(0, 4, 0, 1, false), crossingStart.localRangeFor(2, slice))
        assertEquals(RsvpLocalHighlight(1, 5, 5, 5, false), crossingEnd.localRangeFor(2, slice))
        assertNull(mark.copy(wordStart = 8, wordEnd = 10).localRangeFor(2, slice))
    }

    @Test
    fun usesAsciiPivotAndPropagatesStopped() {
        val highlight = word("hello", 2).toBackgroundHighlight(stopped = true)
        assertEquals(RsvpBackgroundHighlight(2, 7, 10, 15, 12, 13, true), highlight)
        assertEquals(RsvpLocalHighlight(0, 5, 2, 3, true), highlight.localRangeFor(2, slice))
    }

    @Test
    fun expandsSurrogateAndCombiningMarkPivots() {
        assertEquals(RsvpBackgroundHighlight(2, 7, 10, 14, 11, 13), word("a😀b", 2).toBackgroundHighlight())
        assertEquals(RsvpBackgroundHighlight(2, 7, 10, 14, 11, 13), word("ae\u0301b", 2).toBackgroundHighlight())
    }

    @Test
    fun emptyTextCollapsesAllOffsets() {
        val empty = word("", 0).copy(charEnd = 15)
        assertEquals(RsvpBackgroundHighlight(2, 7, 10, 10, 10, 10), empty.toBackgroundHighlight())
    }

    private fun word(text: String, pivot: Int) = RsvpWord(text, pivot, 2, 7, 10, 10 + text.length)
}
