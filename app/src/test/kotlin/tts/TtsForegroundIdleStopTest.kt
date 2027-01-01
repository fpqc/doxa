package io.github.fpqc.doxa.tts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsForegroundIdleStopTest {
    private fun TestScope.tick(ms: Long) {
        testScheduler.advanceTimeBy(ms)
        testScheduler.runCurrent()
    }

    @Test fun replacementGetsAFullGracePeriodAndStopsOnlyItsOwnStartId() = runTest {
        val stops = mutableListOf<Int>()
        val idle = TtsForegroundIdleStop(this, { true }) { stops += it }
        idle.arm(7)
        tick(14_999)
        idle.arm(8)
        tick(14_999)
        assertTrue(stops.isEmpty())
        tick(1)
        tick(15_000)
        assertEquals(listOf(8), stops)
    }

    @Test fun preparationAndContinuationOutliveAnEmptyPlayer() = runTest {
        val stops = mutableListOf<Int>()
        val idle = TtsForegroundIdleStop(this, { true }) { stops += it }
        idle.arm(1)
        tick(14_999)
        idle.preparing()
        tick(1)
        idle.arm(2)
        tick(15_000)
        idle.preparing()
        idle.arm(3)
        tick(14_999)
        idle.stopped()
        tick(1)
        assertTrue(stops.isEmpty())
        idle.arm(4)
        tick(15_000)
        assertEquals(listOf(4), stops)
    }

    @Test fun checksActualPlayerActivityOnceAtTheDeadline() = runTest {
        val stops = mutableListOf<Int>()
        var inactive = true
        val idle = TtsForegroundIdleStop(this, { inactive }) { stops += it }
        idle.arm(1)
        tick(14_999)
        inactive = false
        tick(1)
        inactive = true
        tick(15_000)
        assertTrue(stops.isEmpty())
    }

    @Test fun destructionCancelsThePendingStart() = runTest {
        val service = Job(coroutineContext[Job])
        val stops = mutableListOf<Int>()
        val idle = TtsForegroundIdleStop(CoroutineScope(coroutineContext + service), { true }) { stops += it }
        idle.arm(1)
        tick(14_999)
        service.cancel()
        tick(1)
        assertTrue(stops.isEmpty())
    }
}
