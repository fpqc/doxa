package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Rect
import io.github.fpqc.doxa.shared.HighlightColor
import io.github.fpqc.doxa.shared.UserHighlight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class VerticalSelectionTest {
    @Test fun replacementKeepsOnlyTheTextRangeAndRejectsLateRelease() {
        val old = PageSelection()
        val selected = PaginatedSelection(3, 3, "cfi", "cfi", 1, 5, "read", Rect(0f, 1f, 8f, 9f), 7, 7)
        old.active = selected
        val mark = UserHighlight("id", "cfi", "read", HighlightColor.YELLOW, 7)
        val ranges = PaginatedPageHighlights(listOf(mark), mapOf(mark.id to mapOf(3 to listOf(1..4))))
        old.publish(7, ranges)
        assertSame(mark, old.coveredHighlight(selected))
        old.drags.drag(SelectionHandle.START) {
            val next = old.reflowVerticalSelection()
            assertNotSame(old.layouts, next.layouts)
            assertFalse(next.drags.dragging)
            assertNull(next.coveredHighlight(selected))
            old.active = null
            assertEquals(selected.copy(rect = Rect.Zero), next.active)
            next.publish(7, ranges)
            assertSame(mark, next.coveredHighlight(selected))
        }
        assertNull(null.reflowVerticalSelection().active)
    }
}
