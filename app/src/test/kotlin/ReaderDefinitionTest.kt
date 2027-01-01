package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.AiDefinitionResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderDefinitionTest {
    @Test fun closingOnePaneCancelsItsStreamWithoutFinishingAnother() = runTest {
        val first = ReaderDefinition()
        val other = ReaderDefinition()
        val finish = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        first.start(this, "first") { emit ->
            emit(AiDefinitionResult(definition = "partial"))
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
                emit(AiDefinitionResult(error = "too late"))
            }
        }
        other.start(this, "other") { emit ->
            emit(AiDefinitionResult(definition = "second"))
            finish.await()
        }
        testScheduler.runCurrent()
        assertEquals("partial", first.result?.definition)
        first.dismiss()
        cancelled.await()
        testScheduler.runCurrent()
        assertNull(first.word)
        assertNull(first.result)
        assertFalse(first.loading)
        assertEquals("second", other.result?.definition)
        assertTrue(other.loading)
        finish.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertFalse(other.loading)
    }

    @Test fun errorCannotBeOverwrittenByLateChunks() = runTest {
        val request = ReaderDefinition()
        request.start(this, "term") { emit ->
            emit(AiDefinitionResult(error = "offline"))
            emit(AiDefinitionResult(definition = "late"))
        }
        testScheduler.advanceUntilIdle()
        assertEquals("offline", request.result?.error)
        assertFalse(request.loading)
    }

    @Test fun dismissAndRepeatedLookupRejectLateTokensAndErrors() = runTest {
        val request = ReaderDefinition()
        val old = CompletableDeferred<(AiDefinitionResult) -> Unit>()
        request.start(this, "same") { old.complete(it); CompletableDeferred<Unit>().await() }
        val stale = old.await()
        request.start(this, "same") { emit ->
            stale(AiDefinitionResult(error = "late"))
            emit(AiDefinitionResult(definition = "new "))
            emit(AiDefinitionResult(definition = "answer"))
        }
        assertTrue(request.loading)
        testScheduler.advanceUntilIdle()
        assertEquals("new answer", request.result?.definition)
        assertFalse(request.loading)
        request.dismiss()
        stale(AiDefinitionResult(definition = "late"))
        testScheduler.advanceUntilIdle()
        assertNull(request.word)
        assertNull(request.result)
    }
}
