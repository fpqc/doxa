package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.SummarizationResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ReaderAiRequestTest {
    @Test fun replacementDropsLateCallbacksAndOnlySavesCompleteOutput() = runTest {
        val request = ReaderAiRequest()
        val saved = mutableListOf<String>()
        lateinit var old: (SummarizationResult) -> Unit
        request.start(this, 3, save = { saved.add(it) }) { send ->
            old = send
            send(SummarizationResult(summary = "old"))
            CompletableDeferred<Unit>().await()
        }
        testScheduler.runCurrent()
        assertEquals("old", request.result?.summary)
        request.start(this, 3, save = { saved.add(it) }) { send ->
            old(SummarizationResult(error = "too late"))
            send(SummarizationResult(summary = "one "))
            send(SummarizationResult(summary = "two"))
        }
        testScheduler.advanceUntilIdle()
        assertEquals("one two", request.result?.summary)
        assertEquals(listOf("one two"), saved)
        assertFalse(request.loading)
    }

    @Test fun cacheHitsAndPartialFailuresNeverRewriteTheCache() = runTest {
        val request = ReaderAiRequest()
        request.start(this, 3, save = { fail("rewrote cache hit") }) {
            it(SummarizationResult(summary = "saved", isCacheHit = true))
        }
        testScheduler.advanceUntilIdle()
        assertTrue(request.result!!.isCacheHit)
        request.start(this, 3, save = { fail("cached partial answer") }) {
            it(SummarizationResult(summary = "partial"))
            it(SummarizationResult(error = "offline"))
        }
        testScheduler.advanceUntilIdle()
        assertEquals("offline", request.result?.error)
        assertFalse(request.loading)
    }

    @Test fun recapCanStreamIndependentlyAndClearingItCancelsTheWriter() = runTest {
        val summary = ReaderAiRequest()
        val recap = ReaderAiRequest()
        val end = CompletableDeferred<Unit>()
        summary.start(this, 3) { it(SummarizationResult(summary = "summary")); end.await() }
        recap.start(this, 3, revealOnFirstChunk = true) { it(SummarizationResult(summary = "recap")); end.await() }
        testScheduler.runCurrent()
        assertTrue(summary.loading)
        assertEquals("recap", recap.result?.summary)
        assertFalse(recap.loading)
        recap.clear()
        end.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertNull(recap.result)
        assertEquals("summary", summary.result?.summary)
    }

    @Test fun reopeningSameChapterKeepsTheStreamUntilExplicitClear() = runTest {
        val summary = ReaderAiRequest()
        val waiting = CompletableDeferred<Unit>()
        val saved = mutableListOf<String>()
        summary.start(this, 3, save = { saved.add(it) }) { send ->
            send(SummarizationResult(summary = "part"))
            waiting.await()
            send(SummarizationResult(summary = " two"))
        }
        testScheduler.runCurrent()
        summary.retainChapter(3)
        assertTrue(summary.forChapter(3)!!.loading)
        assertEquals("part", summary.forChapter(3)?.result?.summary)
        waiting.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("part two"), saved)
        summary.retainChapter(3)
        assertEquals("part two", summary.forChapter(3)?.result?.summary)
        summary.clear()
        assertNull(summary.forChapter(3))
    }

    @Test fun chapterChangeHidesOldResultBeforeCleanupAndDropsLateRecap() = runTest {
        val recap = ReaderAiRequest()
        lateinit var late: (SummarizationResult) -> Unit
        recap.start(this, 3, revealOnFirstChunk = true) { send ->
            late = send
            send(SummarizationResult(summary = "previous"))
            CompletableDeferred<Unit>().await()
        }
        testScheduler.runCurrent()
        assertEquals("previous", recap.forChapter(3)?.result?.summary)
        assertNull(recap.forChapter(4))
        recap.retainChapter(4)
        late(SummarizationResult(summary = "late"))
        testScheduler.advanceUntilIdle()
        assertNull(recap.result)
        assertNull(recap.forChapter(3))
        assertNull(recap.forChapter(4))
    }
}
