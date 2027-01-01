package io.github.fpqc.doxa.tts

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsPlaybackLifetimeTest {
    @Test fun discardsPendingStopAndLateSessionUpdatesButKeepsDetachedCleanup() = runTest {
        val lifetime = TtsPlaybackLifetime(StandardTestDispatcher(testScheduler))
        val events = mutableListOf<String>()
        fun post(event: String) = lifetime.scope.launch { events += event }
        post("active")
        testScheduler.runCurrent()
        post("queued")
        lifetime.disposeDetached { events += "previous playlist" }
        lifetime.release(stop = {
            events += "stop"
            post("stop notification")
        }, clearRemaining = { events += "remaining playlist" })
        assertTrue(lifetime.released)
        assertEquals(listOf("active", "stop"), events)
        post("late speech callback")
        lifetime.release({ events += "duplicate stop" }, { events += "duplicate clear" })
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("active", "stop", "previous playlist", "remaining playlist"), events)
    }

    @Test fun finalSweepWaitsForProducersToUnwindWithoutBlockingRelease() = runTest {
        val lifetime = TtsPlaybackLifetime(StandardTestDispatcher(testScheduler))
        val events = mutableListOf<String>()
        val producer = lifetime.scope.launch {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    delay(100)
                    events += "producer finished"
                }
            }
        }
        testScheduler.runCurrent()
        lifetime.release({ events += "stop" }, { events += "clear" })
        testScheduler.runCurrent()
        assertTrue(producer.isCancelled)
        assertEquals(listOf("stop"), events)
        testScheduler.advanceUntilIdle()
        assertTrue(producer.isCompleted)
        assertEquals(listOf("stop", "producer finished", "clear"), events)
    }

    @Test fun stopFailureStillCancelsCollectorsAndFinishesCleanup() = runTest {
        val lifetime = TtsPlaybackLifetime(StandardTestDispatcher(testScheduler))
        val collector = lifetime.scope.launch { awaitCancellation() }
        testScheduler.runCurrent()
        var cleared = false
        val result = runCatching {
            lifetime.release({ error("player stop failed") }, { cleared = true })
        }
        assertEquals("player stop failed", result.exceptionOrNull()?.message)
        testScheduler.advanceUntilIdle()
        assertTrue(collector.isCancelled)
        assertTrue(cleared)
    }
}
