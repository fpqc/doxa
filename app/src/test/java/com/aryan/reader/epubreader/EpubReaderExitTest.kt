package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.Locator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class EpubReaderExitTest {
    private val exit = EpubReaderExit()
    private val events = mutableListOf<String>()
    private val exact = EpubWebPosition.Exact(Locator(1, 2, 3), "/4/2:3")

    private fun CoroutineScope.back(capture: suspend () -> EpubWebPosition) {
        exit.request(this, { events += "back" }) {
            saveWebPositionOnExit(capture) {
                assertEquals(exact, it)
                events += "save"
            }
        }
    }

    @Test
    fun repeatedBackDuringCaptureAndTransitionOnlySavesAndLeavesOnce() = runTest {
        val reply = CompletableDeferred<EpubWebPosition>()
        back { reply.await() }
        assertTrue(exit.started)
        back { error("duplicate") }
        testScheduler.runCurrent()
        assertTrue(events.isEmpty())
        reply.complete(exact)
        testScheduler.runCurrent()
        back { exact }
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("save", "back"), events)
    }

    @Test
    fun missingViewLeavesImmediately() = runTest {
        back { EpubWebPosition.Unavailable }
        testScheduler.runCurrent()
        assertEquals(listOf("back"), events)
    }

    @Test
    fun replacedViewDoesNotWrite() = runTest {
        back { EpubWebPosition.Replaced }
        testScheduler.runCurrent()
        assertEquals(listOf("back"), events)
    }

    @Test
    fun failedConversionStillLeaves() = runTest {
        back { error("lost document") }
        testScheduler.runCurrent()
        assertEquals(listOf("back"), events)
    }

    @Test
    fun missingJavascriptReplyCannotCompleteAgainAfterDeadline() = runTest {
        lateinit var late: (String?) -> Unit
        back { captureWebPosition(true, { true }, { late = it }) { exact.locator } }
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("back"), events)
        late("""{"cfi":"/4/2:3"}""")
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("back"), events)
    }

    @Test
    fun stalledConversionIsBoundedByOriginalExitDeadline() = runTest {
        back { awaitCancellation() }
        testScheduler.advanceUntilIdle()
        assertEquals(1500L, testScheduler.currentTime)
        assertEquals(listOf("back"), events)
    }

    @Test
    fun disposalCannotPopTheNextScreen() = runTest {
        val book = Job()
        CoroutineScope(coroutineContext + book).back { awaitCancellation() }
        testScheduler.runCurrent()
        book.cancel()
        testScheduler.advanceUntilIdle()
        assertTrue(events.isEmpty())
    }
}