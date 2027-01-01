package io.github.fpqc.doxa.tts

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookSleepTimerTest {
    private fun TestScope.tick(ms: Long) {
        testScheduler.advanceTimeBy(ms)
        testScheduler.runCurrent()
    }

    @Test fun pauseFreezesTheCountdownAndPlaybackResumesIt() = runTest {
        val expired = mutableListOf<Int>()
        var playing = true
        val timer = BookSleepTimer(this, { playing }) { expired += it }
        timer.setMinutes(1)
        tick(30_000)
        playing = false
        tick(90_000)
        playing = true
        tick(29_999)
        assertTrue(expired.isEmpty())
        tick(1)
        tick(60_000)
        assertEquals(listOf(1), expired)
    }

    @Test fun replacingAtTheLastTickStartsANewCountdown() = runTest {
        val expired = mutableListOf<Int>()
        val timer = BookSleepTimer(this, { true }) { expired += it }
        timer.setMinutes(1)
        tick(59_999)
        timer.setMinutes(2)
        tick(119_999)
        assertTrue(expired.isEmpty())
        tick(1)
        assertEquals(listOf(2), expired)
    }

    @Test fun cancellationInvalidDurationsAndServiceDestructionPreventExpiry() = runTest {
        val service = Job(coroutineContext[Job])
        val expired = mutableListOf<Int>()
        val timer = BookSleepTimer(CoroutineScope(coroutineContext + service), { true }) { expired += it }
        timer.setMinutes(1)
        tick(59_999)
        timer.cancel()
        timer.cancel()
        for (minutes in listOf(0, -1)) {
            timer.setMinutes(1)
            tick(59_999)
            timer.setMinutes(minutes)
            tick(1)
        }
        timer.setMinutes(1)
        tick(59_999)
        service.cancel()
        tick(60_000)
        assertTrue(expired.isEmpty())
    }

    @Test fun replacementDuringSaveCannotStopPlaybackOrLoseTheNewCancellationHandle() = runTest {
        val saving = CompletableDeferred<Unit>()
        val saved = CompletableDeferred<Unit>()
        val stopped = mutableListOf<Int>()
        val timer = BookSleepTimer(this, { true }) { minutes ->
            saving.complete(Unit)
            saved.await()
            stopped += minutes
        }
        timer.setMinutes(1)
        tick(60_000)
        assertTrue(saving.isCompleted)
        timer.setMinutes(2)
        saved.complete(Unit)
        tick(1)
        timer.cancel()
        tick(120_000)
        assertTrue(stopped.isEmpty())
    }
}
