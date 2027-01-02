package io.github.fpqc.doxa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PopupReadingRangeTest {
    @Test fun repeatedChunksUseThePlaybackPosition() {
        assertEquals(6..10, popupReadingRange("Echo. Echo.", "Echo.", 6))
    }

    @Test fun paragraphBreaksRemainInTheDisplayedRange() {
        assertEquals(0..11, popupReadingRange("Echo.\n\nEcho. Next.", "Echo. Echo.", 0))
    }

    @Test fun replacedOrMissingTextDoesNotHighlightAnotherOccurrence() {
        assertNull(popupReadingRange("Echo. More.", "Echo.", 6))
        assertNull(popupReadingRange("Echo.", "Echo.", -1))
        assertNull(popupReadingRange("Echo.", "Echo. More.", 0))
        assertNull(popupReadingRange("Echo.", null, 0))
    }
}
