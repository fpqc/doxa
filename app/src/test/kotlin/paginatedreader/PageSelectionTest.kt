package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Rect
import io.github.fpqc.doxa.shared.HighlightColor
import io.github.fpqc.doxa.shared.UserHighlight
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PageSelectionTest {
    private val mark = UserHighlight("selected", "cfi", "read", HighlightColor.YELLOW, 1)
    private val ranges = PaginatedPageHighlights(listOf(mark), mapOf(mark.id to mapOf(3 to listOf(1..4))))
    private val word = PaginatedSelection(3, 3, "cfi", "cfi", 1, 5, "read", Rect.Zero, 7, 7)

    @Test
    fun onlyTheSelectedPageCanSupplyTheMenuHighlight() {
        val state = PageSelection()
        state.active = word
        state.publish(8, ranges)
        assertNull(state.coveredHighlight(word))
        state.publish(7, ranges)
        state.publish(8, PaginatedPageHighlights(emptyList(), emptyMap()))
        assertSame(mark, state.coveredHighlight(word))
        val moved = word.copy(startPageIndex = 8, endPageIndex = 8)
        state.active = moved
        assertNull(state.coveredHighlight(moved))
    }

    @Test
    fun draggingAcrossBlocksWithMatchingLocalOffsetsDoesNotRecolorTheStartingHighlight() {
        val state = PageSelection()
        state.active = word
        state.publish(7, ranges)
        assertSame(mark, state.coveredHighlight(word))
        assertNull(state.coveredHighlight(word.copy(endBlockIndex = 4)))
        assertNull(state.coveredHighlight(word.copy(endPageIndex = 8)))
        assertNull(state.coveredHighlight(word.copy(endBlockCharOffset = 40)))
    }
}
