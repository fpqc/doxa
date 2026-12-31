package io.github.fpqc.doxa

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ReaderStateWritesTest {
    @Test fun closeJoinsBothChainsWithoutWaitingForAnotherBook() = runTest {
        val queue = ReaderStateWrites(this)
        val release = CompletableDeferred<Unit>()
        val other = CompletableDeferred<Unit>()
        val saved = mutableListOf<Int>()
        queue.position(" uri ") { release.await(); saved.add(1) }
        queue.position("uri") { saved.add(2) }
        queue.position("elsewhere") { other.await() }
        queue.bookmark("a") { saved.add(0) }
        val closing = async(start = CoroutineStart.UNDISPATCHED) { queue.awaitBook("uri", " a ") }
        val switching = async(start = CoroutineStart.UNDISPATCHED) { queue.awaitAll() }
        testScheduler.runCurrent()
        assertFalse(closing.isCompleted)
        assertEquals(listOf(0), saved)
        release.complete(Unit)
        closing.await()
        assertEquals(listOf(0, 1, 2), saved)
        assertFalse(switching.isCompleted)
        other.complete(Unit)
        switching.await()
    }

    @Test fun newestBookmarkSupersedesOnlyQueuedSnapshotsOfTheSameBook() = runTest {
        val queue = ReaderStateWrites(this)
        val saved = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        queue.bookmark("a") { release.await(); saved.add("first") }
        testScheduler.runCurrent()
        queue.bookmark("a") { saved.add("obsolete") }
        queue.bookmark("b") { saved.add("other") }
        queue.bookmark("a") { saved.add("last") }
        release.complete(Unit)
        queue.awaitAll()
        assertEquals(3, saved.size)
        assertTrue("other" in saved)
        assertEquals(listOf("first", "last"), saved.filterNot { it == "other" })
    }

    @Test fun emptyKeysCannotAbsorbAnotherReadersWork() = runTest {
        val queue = ReaderStateWrites(this)
        queue.position("  ") { fail() }.join()
        queue.bookmark("") { fail() }
        queue.awaitBook(null, null)
        queue.awaitAll()
    }
}
