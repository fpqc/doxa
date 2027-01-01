package io.github.fpqc.doxa.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfJumpHistoryTest {
    private val history = PdfJumpHistory()

    @Test
    fun reversingAfterManualTurnsUsesTheActualPageInBothDirections() {
        history.record(2, 11, 30)
        assertEquals(2, history.step(PdfJumpStep.BACK, 13, 30))
        assertEquals(13, history.forwardPage)
        assertEquals(13, history.step(PdfJumpStep.FORWARD, 4, 30))
        assertEquals(4, history.backPage)
        assertNull(history.forwardPage)
    }

    @Test
    fun aNewJumpAfterBackDropsOnlyTheForwardBranch() {
        history.record(2, 11, 30)
        history.record(11, 16, 30)
        assertEquals(11, history.step(PdfJumpStep.BACK, 16, 30))
        history.record(11, 8, 30)
        assertNull(history.forwardPage)
        assertEquals(11, history.step(PdfJumpStep.BACK, 8, 30))
        assertEquals(2, history.step(PdfJumpStep.BACK, 11, 30))
        assertNull(history.step(PdfJumpStep.BACK, 2, 30))
    }

    @Test
    fun removedForwardTargetIsPrunedEvenBeforeTheCountEffectRuns() {
        history.record(2, 11, 30)
        assertEquals(2, history.step(PdfJumpStep.BACK, 11, 30))
        assertNull(history.step(PdfJumpStep.FORWARD, 2, 6))
        assertNull(history.forwardPage)
        assertNull(history.backPage)
    }

    @Test
    fun emptyDocumentDuringBackNeverLaunchesNavigation() {
        history.record(2, 11, 30)
        assertNull(history.step(PdfJumpStep.BACK, 0, 0))
        assertNull(history.backPage)
        assertNull(history.forwardPage)
    }

    @Test
    fun separatePanesCanClearOrPruneTheSameBookIndependently() {
        val other = PdfJumpHistory()
        history.record(2, 11, 30)
        other.record(9, 12, 30)
        history.clear()
        assertNull(history.backPage)
        assertEquals(9, other.backPage)
        other.prune(9)
        assertNull(other.backPage)
    }
}
