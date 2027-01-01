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
        request.start(this, save = { saved.add(it) }) { send ->
            old = send
            send(SummarizationResult(summary = "old"))
            CompletableDeferred<Unit>().await()
        }
        testScheduler.runCurrent()
        assertEquals("old", request.result?.summary)
        request.start(this, save = { saved.add(it) }) { send ->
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
        request.start(this, save = { fail("rewrote cache hit") }) {
            it(SummarizationResult(summary = "saved", isCacheHit = true))
        }
        testScheduler.advanceUntilIdle()
        assertTrue(request.result!!.isCacheHit)
        request.start(this, save = { fail("cached partial answer") }) {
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
        summary.start(this) { it(SummarizationResult(summary = "summary")); end.await() }
        recap.start(this, revealOnFirstChunk = true) { it(SummarizationResult(summary = "recap")); end.await() }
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
}
