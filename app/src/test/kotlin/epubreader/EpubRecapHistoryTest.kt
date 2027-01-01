package io.github.fpqc.doxa.epubreader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubRecapHistoryTest {
    @Test fun cachedAndStreamedChaptersAppearOnceInReadingOrder() = runTest {
        val caller = Thread.currentThread()
        val cache = mutableMapOf(0 to "cached")
        val writes = mutableListOf<Int>()
        val progress = mutableListOf<String>()
        val history = recapHistory(
            chapterIndex = 3,
            cached = {
                assertNotSame(caller, Thread.currentThread())
                cache[it]
            },
            chapterText = {
                assertNotSame(caller, Thread.currentThread())
                when (it) {
                    1 -> "a".repeat(101)
                    2 -> "b".repeat(100)
                    else -> error("Cache hit must skip extraction")
                }
            },
            summarize = { index, text, emit ->
                assertEquals(1, index)
                assertEquals(101, text.length)
                withContext(Dispatchers.IO) {
                    emit("two ")
                    emit("chunks")
                }
                true
            },
            save = { index, text ->
                assertNotSame(caller, Thread.currentThread())
                cache[index] = text
                writes += index
            },
            hasSummary = { it in cache },
            onProgressUpdate = {
                assertSame(caller, Thread.currentThread())
                progress += it
            },
        )
        assertEquals(listOf("cached", "two chunks"), history)
        assertEquals(listOf(1), writes)
        assertEquals("two chunks", cache[1])
        assertEquals((1..3).map { "Analyzing Chapter $it..." }, progress)
        assertEquals(500L, testScheduler.currentTime)
    }

    @Test fun lateProviderFailureAndBlankSuccessDoNotEnterCacheOrPrompt() = runTest {
        val writes = mutableListOf<String>()
        val history = recapHistory(
            chapterIndex = 3,
            cached = { null },
            chapterText = { "chapter ".repeat(15) },
            summarize = { i, _, emit ->
                emit(listOf("partial", "  \n", "done")[i])
                i != 0
            },
            save = { _, value -> writes += value },
            hasSummary = { it == 2 },
            onProgressUpdate = {},
        )
        assertEquals(listOf("done"), writes)
        assertEquals(writes, history)
    }

    @Test fun cancelledProviderCannotCommitOrStartAnotherChapter() = runTest {
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val requests = mutableListOf<Int>()
        val job = launch {
            recapHistory(
                chapterIndex = 2,
                cached = { null },
                chapterText = { "chapter ".repeat(15) },
                summarize = { i, _, emit ->
                    requests += i
                    emit("complete text")
                    entered.complete(Unit)
                    withContext(NonCancellable) { finish.await() }
                    true
                },
                save = { _, _ -> error("cancelled write") },
                hasSummary = { error("cancelled probe") },
                onProgressUpdate = {},
            )
            error("cancelled recap returned")
        }
        entered.await()
        job.cancel()
        finish.complete(Unit)
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(listOf(0), requests)
    }
}
