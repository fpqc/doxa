package io.github.fpqc.doxa

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryStartupTest {
    @Test fun oneCollectionReleasesAllWorkersWithTheirOwnDelays() = runTest {
        val gate = LibraryStartup()
        val ready = launch { gate.awaitDelay(0) }
        var subscriptions = 0
        val inventory = flow {
            subscriptions++
            delay(4_000)
            emit(Unit)
            error("Only the first inventory is needed")
        }
        val restore = launch { gate.awaitDelay(500) }
        launch { gate.awaitFirstInventory(inventory) }
        val sweep = launch { gate.awaitDelay(2_000) }
        advanceTimeBy(4_000)
        assertFalse(ready.isCompleted)
        runCurrent()
        assertTrue(ready.isCompleted)
        val sync = launch { gate.awaitDelay(2_000) }
        advanceTimeBy(500)
        assertFalse(restore.isCompleted)
        runCurrent()
        assertTrue(restore.isCompleted)
        advanceTimeBy(1_500)
        assertFalse(sweep.isCompleted)
        assertFalse(sync.isCompleted)
        runCurrent()
        assertTrue(sweep.isCompleted && sync.isCompleted)
        assertEquals(1, subscriptions)
    }

    @Test fun timeoutAndFailureRetainTheStartupFallback() = runTest {
        val gate = LibraryStartup()
        val ready = launch { gate.awaitDelay(0) }
        launch { gate.awaitFirstInventory(flow<Unit> { awaitCancellation() }) }
        advanceTimeBy(10_000)
        assertFalse(ready.isCompleted)
        runCurrent()
        assertTrue(ready.isCompleted)

        val failed = LibraryStartup()
        failed.awaitFirstInventory(flow<Unit> { error("DB unavailable") })
        failed.awaitDelay(0)

        val interrupted = LibraryStartup()
        interrupted.awaitFirstInventory(flow<Unit> { throw kotlinx.coroutines.CancellationException("DB reset") })
        interrupted.awaitDelay(0)
    }

    @Test fun clearingTheScopeDoesNotReleaseWork() = runTest {
        val gate = LibraryStartup()
        val loading = launch { gate.awaitFirstInventory(flow<Unit> { awaitCancellation() }) }
        val waiting = launch { gate.awaitDelay(0); error("Should stay deferred") }
        runCurrent()
        loading.cancelAndJoin()
        runCurrent()
        assertTrue(waiting.isActive)
        waiting.cancelAndJoin()
    }
}
