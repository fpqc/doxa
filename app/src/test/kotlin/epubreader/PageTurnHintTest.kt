package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageTurnHintTest {
    @Test fun unavailableApiOrDisplayDoesNotOpenSession() {
        assertNull(turnHintFrameBudget(35, 120f))
        assertNull(turnHintFrameBudget(36, 0f))
        assertNull(turnHintFrameBudget(37, Float.NaN))
    }

    @Test fun sessionTargetsOneRefreshInterval() {
        assertEquals(8_333_333L, turnHintFrameBudget(36, 120f))
        assertEquals(16_666_666L, turnHintFrameBudget(37, 60f))
    }
}
