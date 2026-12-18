package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.gestures.ScrollableState
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeSearchJumpTest {
    @Test fun searchCurveIsSymmetricAndDistanceIndependent() {
        assertEquals(250, searchScrollSpec.durationMillis)
        val easing = searchScrollSpec.easing
        assertEquals(0.5f, easing.transform(0.5f), 0.001f)
        assertEquals(1f, easing.transform(0.25f) + easing.transform(0.75f), 0.001f)
        assertTrue(easing.transform(0.25f) < 0.2f)
    }

    @Test fun reducedMotionCentersBothDirectionsWithoutAFrameClock() = runTest {
        val steps = mutableListOf<Float>()
        val scroll = ScrollableState { steps.add(it); it }
        scroll.centerSearchLine(700f, 1000f, false)
        scroll.centerSearchLine(100f, 1000f, false)
        scroll.centerSearchLine(500f, 1000f, true)
        assertEquals(listOf(200f, -400f), steps)
    }

    @Test fun unevenFrameIntervalsStillUseTheOriginalCurveInBothDirections() {
        for (distance in listOf(-90000f, 90000f)) {
            var position = 0f
            var previous = 0f
            for (time in listOf(0f, .08f, .29f, .5f, .82f, .95f, 1f)) {
                val fraction = searchScrollSpec.easing.transform(time)
                position += (distance - position) * searchFrameShare(previous, fraction)
                assertEquals(distance * fraction, position, .02f)
                previous = fraction
            }
            assertEquals(distance, position, .01f)
        }
    }

    @Test fun frameRetargetsMeasuredLineWithoutPassingIt() {
        assertEquals(.5f, searchFrameShare(.5f, .75f), .001f)
        assertEquals(0f, searchFrameShare(.5f, .5f), 0f)
        assertEquals(0f, searchFrameShare(1f, 1f), 0f)
        assertEquals(1f, searchFrameShare(.75f, 1f), 0f)
        assertEquals(540, searchFrameItem(40, 1040, .5f))
        assertEquals(540, searchFrameItem(1040, 40, .5f))
        assertEquals(40, searchFrameItem(8000, 40, 1f))
    }

    @Test fun emptyViewportAdvancesToRealContentOnlyInTheDirectionOfTravel() {
        val loaded = setOf(0, 4, 10, 14)
        assertEquals(10, searchVisibleBlock(5, 8, 14, loaded::contains))
        assertEquals(4, searchVisibleBlock(6, 9, 0, loaded::contains))
        assertEquals(null, searchVisibleBlock(4, 8, 14, loaded::contains))
        assertEquals(null, searchVisibleBlock(5, 9, 8, loaded::contains))
        assertEquals(null, searchVisibleBlock(5, 7, 9, loaded::contains))
    }

    @Test fun coldChaptersCollapseOnlyInsideTheJumpInEitherDirection() {
        val jump = NativeSearchJump(Locator(7, 0, 0))
        for (start in listOf(1, 7, 13)) {
            val hidden = (0..15).filter { jump.skipsPlaceholder(start, it, loaded = false) }
            assertEquals(((minOf(7, start) + 1) until maxOf(7, start)).toList(), hidden)
            assertTrue((0..15).none { jump.skipsPlaceholder(start, it, loaded = true) })
        }
    }

    @Test fun aDragReleasesTheJumpAndRetargetingUsesTheNewEndpoints() = runTest {
        val old = NativeSearchJump(Locator(13, 0, 0))
        assertTrue(old.skipsPlaceholder(1, 8, false))
        old.cancel()
        assertTrue(runCatching { old.awaitLanding() }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        val next = NativeSearchJump(Locator(1, 0, 0))
        assertTrue(!next.skipsPlaceholder(6, 8, false))
        assertTrue(next.skipsPlaceholder(6, 4, false))
        next.finish()
        next.awaitLanding()
    }
}
