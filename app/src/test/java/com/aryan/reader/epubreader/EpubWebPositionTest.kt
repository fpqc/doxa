package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.Locator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EpubWebPositionTest {
    private val responses = mutableListOf<(String?) -> Unit>()
    private val converted = mutableListOf<String>()
    private var current = true
    private val first = """{"cfi":"/4/2:12"}"""
    private val second = """{"cfi":"/4/2:34"}"""

    private suspend fun capture(settled: Boolean = true) = captureWebPosition(
        settled, { current }, { responses.add(it) },
    ) { cfi ->
        converted += cfi
        Locator(7, 3, cfi.substringAfter(':').toInt())
    }

    @Test
    fun overlappingQueriesCannotConsumeEachOthersReplies() = runTest {
        val older = async(start = CoroutineStart.UNDISPATCHED) { capture() }
        val newer = async(start = CoroutineStart.UNDISPATCHED) { capture() }
        responses[1](second)
        assertEquals(EpubWebPosition.Exact(Locator(7, 3, 34), "/4/2:34"), newer.await())
        assertFalse(older.isCompleted)
        responses[0](first)
        assertEquals(EpubWebPosition.Exact(Locator(7, 3, 12), "/4/2:12"), older.await())
    }

    @Test
    fun deadlineAllowsFallbackAndLateReplyDoesNothing() = runTest {
        assertEquals(EpubWebPosition.Unavailable, capture())
        assertEquals(1200L, testScheduler.currentTime)
        responses.single()(first)
        assertTrue(converted.isEmpty())
    }

    @Test
    fun supersededSwitchIgnoresLateReply() = runTest {
        val pending = async(start = CoroutineStart.UNDISPATCHED) { capture() }
        pending.cancelAndJoin()
        responses.single()(first)
        assertTrue(pending.isCancelled)
        assertTrue(converted.isEmpty())
    }

    @Test
    fun replacementBeforeReplySkipsConversion() = runTest {
        val pending = async(start = CoroutineStart.UNDISPATCHED) { capture() }
        current = false
        responses.single()(first)
        assertEquals(EpubWebPosition.Replaced, pending.await())
        assertTrue(converted.isEmpty())
    }

    @Test
    fun chapterChangeDuringConversionDiscardsTheResult() = runTest {
        val conversion = CompletableDeferred<Locator>()
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            captureWebPosition(true, { current }, { it(first) }) { conversion.await() }
        }
        current = false
        conversion.complete(Locator(7, 3, 12))
        assertEquals(EpubWebPosition.Replaced, pending.await())
    }

    @Test
    fun unsettledViewIsNotQueried() = runTest {
        assertEquals(EpubWebPosition.Unavailable, capture(false))
        assertTrue(responses.isEmpty())
    }

    @Test
    fun detachedViewMalformedResultAndUnresolvedPositionAllowFallback() = runTest {
        val miss = EpubWebPosition.Unavailable
        assertEquals(miss, captureWebPosition(true, { true }, { error("detached") }) { fail(); null })
        assertEquals(miss, captureWebPosition(true, { true }, { it("null") }) { fail(); null })
        assertEquals(miss, captureWebPosition(true, { true }, { it(first) }) { null })
    }
}
