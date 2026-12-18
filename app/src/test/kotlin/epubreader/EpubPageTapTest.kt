package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubPageTapTest {
    private fun tap(x: Int, rtl: Boolean = false) =
        EpubPageTap.resolve(x.toFloat(), 1008, enabled = true, rightToLeft = rtl)

    @Test
    fun physicalQuarterBoundariesStayInsideTheControlsZone() {
        assertEquals(EpubPageTap.Previous, tap(251))
        for (x in listOf(252, 504, 748, 756)) assertEquals(EpubPageTap.Controls, tap(x))
        for (x in listOf(757, 918, 1007)) assertEquals(EpubPageTap.Next, tap(x))
    }

    @Test
    fun rightToLeftReversesTurnsWithoutMovingTheZones() {
        assertEquals(EpubPageTap.Next, tap(251, true))
        assertEquals(EpubPageTap.Controls, tap(252, true))
        assertEquals(EpubPageTap.Controls, tap(756, true))
        assertEquals(EpubPageTap.Previous, tap(757, true))
    }

    @Test
    fun disabledAndUnpositionedTapsToggleControls() {
        assertEquals(EpubPageTap.Controls, EpubPageTap.resolve(990f, 1008, false, false))
        assertEquals(EpubPageTap.Controls, EpubPageTap.resolve(null, 1008, true, false))
        assertEquals(EpubPageTap.Controls, EpubPageTap.resolve(990f, 0, true, true))
    }

    @Test
    fun anEdgeTapTurnsOnePagerSlotWithinTheBook() {
        assertEquals(4, tap(918).destination(3, 5))
        assertEquals(2, tap(86).destination(3, 5))
        assertNull(tap(918).destination(4, 5))
        assertNull(tap(86).destination(0, 5))
        assertNull(tap(504).destination(3, 5))
    }

    @Test
    fun emptyOrChangingLayoutsCannotDispatchAnInvalidTurn() {
        assertNull(tap(86, true).destination(0, 0))
        assertNull(tap(918).destination(0, 0))
        assertNull(tap(86).destination(6, 2))
    }
}
