package io.github.fpqc.doxa.epubreader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class EpubReaderExitTest {
    @Test
    fun repeatedBackDuringCaptureAndTransitionOnlySavesAndLeavesOnce() = runTest {
        val exit = EpubReaderExit()
        val saved = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        fun back() = exit.request(this, { events.add("leave") }) {
            events.add("save")
            saved.await()
        }
        back()
        back()
        testScheduler.runCurrent()
        assertEquals(listOf("save"), events)
        saved.complete(Unit)
        testScheduler.runCurrent()
        back()
        testScheduler.runCurrent()
        assertEquals(listOf("save", "leave"), events)
    }

    @Test
    fun disposalCannotPopTheNextScreen() = runTest {
        var popped = false
        val saving = CompletableDeferred<Unit>()
        val host = launch {
            EpubReaderExit().request(this, { popped = true }) { saving.await() }
        }
        testScheduler.runCurrent()
        host.cancel()
        saving.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(false, popped)
    }
}
