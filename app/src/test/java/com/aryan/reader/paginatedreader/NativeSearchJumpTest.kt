package com.aryan.reader.paginatedreader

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
}
