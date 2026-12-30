package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.derivedStateOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookmarkPageStartsTest {
    @Test fun equalTotalsCanMoveChapterFourOnePageInEitherDirection() {
        val starts = BookmarkPageStarts()
        val heading = derivedStateOf { starts.page(3, 0) }
        val later = derivedStateOf { starts.page(3, 2) }
        assertNull(heading.value)
        // Chapter 3 grows and chapter 4 shrinks. Chapter 5 and the 353-page total stay fixed.
        val original = intArrayOf(0, 35, 80, 122, 160)
        starts.publish(original)
        assertEquals(122, heading.value)
        starts.publish(intArrayOf(0, 35, 80, 123, 160))
        assertEquals(123, heading.value)
        assertEquals(125, later.value)
        assertEquals(160, starts.page(4, 0))
        starts.publish(original)
        assertEquals(122, heading.value)
        assertEquals(124, later.value)
    }
}
