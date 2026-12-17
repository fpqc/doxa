package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.NativeVerticalVisibleTextRange
import org.junit.Assert.*
import org.junit.Test

class SpeechReturnTest {
    @Test fun evenPartialVisibilityHidesReturnUntilTheChunkLeaves() {
        val ranges = listOf(NativeVerticalVisibleTextRange(1, 2, 10, 30))
        assertFalse(speechOutsideViewport(ranges, 1, 2, 5, 6))
        assertFalse(speechOutsideViewport(ranges, 1, 2, 29, 9))
        assertTrue(speechOutsideViewport(ranges, 1, 2, 5, 5))
        assertTrue(speechOutsideViewport(ranges, 1, 2, 30, 4))
        assertTrue(speechOutsideViewport(ranges, 0, 2, 15, 2))
        assertTrue(speechOutsideViewport(emptyList(), 1, 2, 10, 12))
    }
}
