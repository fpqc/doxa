package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadTapPositionTest {
    private val tap = SpreadTapPosition()

    @Test
    fun rightPageUsesTheSamePhysicalPositionForTextAndBackground() {
        val right = Offset(918f, 1100f)
        tap.record(right)
        assertEquals(right, tap.resolve(Offset(360f, 5f), true))
        assertEquals(right, tap.resolve(Offset(389f, 1100f), true))
    }

    @Test
    fun nextTouchReplacesThePreviousPositionIncludingNearTheSpine() {
        tap.record(Offset(918f, 1100f))
        tap.record(Offset(530f, 800f))
        assertEquals(530f, tap.resolve(Offset(1f, 8f), true).x)
        tap.record(Offset(55f, 800f))
        assertEquals(55f, tap.resolve(Offset(8f, 8f), true).x)
    }

    @Test
    fun singlePagesAndUnobservedInputRetainLocalCoordinates() {
        val local = Offset(33f, 9f)
        assertEquals(local, tap.resolve(local, true))
        tap.record(Offset(900f, 100f))
        assertEquals(local, tap.resolve(local, false))
    }
}
