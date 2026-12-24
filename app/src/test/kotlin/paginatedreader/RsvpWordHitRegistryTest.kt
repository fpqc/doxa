package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RsvpWordHitRegistryTest {
    @Test
    fun resolvesAsciiWordStartMiddleAndEnd() {
        val text = "hello world"
        assertEquals(0, resolveTappedWordStartOffset(text, 0))
        assertEquals(0, resolveTappedWordStartOffset(text, 2))
        assertEquals(0, resolveTappedWordStartOffset(text, 4))
        assertEquals(6, resolveTappedWordStartOffset(text, 6))
        assertEquals(6, resolveTappedWordStartOffset(text, 8))
        assertEquals(6, resolveTappedWordStartOffset(text, 10))
    }

    @Test
    fun handlesTrailingSpaceAndConsecutiveWhitespace() {
        val text = "hello  world"
        assertEquals(0, resolveTappedWordStartOffset(text, 5))
        assertNull(resolveTappedWordStartOffset(text, 6))
    }

    @Test
    fun rejectsLeadingAndPureWhitespace() {
        assertNull(resolveTappedWordStartOffset(" hello", 0))
        assertNull(resolveTappedWordStartOffset("   ", 1))
    }

    @Test
    fun rejectsEmptyAndOutOfRange() {
        assertNull(resolveTappedWordStartOffset("", 0))
        assertNull(resolveTappedWordStartOffset("hello", -1))
        assertNull(resolveTappedWordStartOffset("hello", 5))
    }

    @Test
    fun resolvesCjkTapToExactIndex() {
        assertEquals(2, resolveTappedWordStartOffset("日本語テスト", 2))
    }

    @Test
    fun emptyRegistryHitTestReturnsNull() {
        assertNull(RsvpWordHitRegistry().hitTestWord(Offset(10f, 10f)))
    }
}
