package io.github.fpqc.doxa.paginatedreader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VerticalChapterLoadsTest {
    private val loads = VerticalChapterLoads()
    private val loaded = mutableSetOf<Int>()

    @Test fun duplicateFinishesWithoutPollingOrWaitingForUnrelatedChapter() = runTest {
        val release = CompletableDeferred<Unit>()
        val leader = async(start = CoroutineStart.UNDISPATCHED) {
            loads.load(1, { 1 in loaded }) {
                release.await()
                loaded.add(1)
            }
        }
        val next = async(start = CoroutineStart.UNDISPATCHED) {
            loads.load(2, { 2 in loaded }) {
                assertTrue(1 in loaded)
                awaitCancellation()
            }
        }
        val duplicate = async(start = CoroutineStart.UNDISPATCHED) {
            loads.load(1, { 1 in loaded }) { error("already loaded") }
        }
        assertFalse(duplicate.isCompleted)
        release.complete(Unit)
        runCurrent()
        assertTrue(leader.await())
        assertTrue(duplicate.isCompleted)
        assertTrue(duplicate.await())
        assertTrue(next.isActive)
        next.cancelAndJoin()
    }

    @Test fun duplicateQueuedBehindAnotherChapterRechecksUnderTheLock() = runTest {
        val release = CompletableDeferred<Unit>()
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            loads.load(1, { 1 in loaded }) {
                release.await()
                loaded.add(1)
            }
        }
        val queued = List(2) {
            async(start = CoroutineStart.UNDISPATCHED) {
                loads.load(2, { 2 in loaded }) { loaded.add(2) }
            }
        }
        assertTrue(loaded.isEmpty())
        release.complete(Unit)
        assertTrue(first.await())
        queued.forEach { assertTrue(it.await()) }
    }

    @Test fun failureReleasesWaitersAndOnlyOneRetries() = runTest {
        val failure = CompletableDeferred<Boolean>()
        val leader = async(start = CoroutineStart.UNDISPATCHED) {
            loads.load(1, { 1 in loaded }) { failure.await() }
        }
        var attempts = 0
        val retries = List(2) {
            async(start = CoroutineStart.UNDISPATCHED) {
                loads.load(1, { 1 in loaded }) {
                    attempts++
                    loaded.add(1)
                }
            }
        }
        failure.complete(false)
        assertFalse(leader.await())
        retries.forEach { assertTrue(it.await()) }
        assertEquals(1, attempts)
    }

    @Test fun cancellingLeaderLetsWaitingCallerLoad() = runTest {
        val leader = async(start = CoroutineStart.UNDISPATCHED) {
            loads.load(1, { 1 in loaded }) { awaitCancellation() }
        }
        val waiter = async(start = CoroutineStart.UNDISPATCHED) {
            loads.load(1, { 1 in loaded }) { loaded.add(1) }
        }
        leader.cancelAndJoin()
        assertTrue(waiter.await())
    }

    @Test fun cancellingWaiterLeavesLeaderAlone() = runTest {
        val release = CompletableDeferred<Unit>()
        val leader = async(start = CoroutineStart.UNDISPATCHED) {
            loads.load(1, { 1 in loaded }) {
                release.await()
                loaded.add(1)
            }
        }
        val waiter = async(start = CoroutineStart.UNDISPATCHED) {
            loads.load(1, { 1 in loaded }) { error("unexpected second load") }
        }
        waiter.cancelAndJoin()
        assertTrue(leader.isActive)
        release.complete(Unit)
        assertTrue(leader.await())
        assertTrue(loads.load(1, { 1 in loaded }) { error("lost successful load") })
    }
}
