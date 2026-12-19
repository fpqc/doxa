package io.github.fpqc.doxa.paginatedreader.data

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerMathStartupTest {
    @Test fun proseSkipsStartupAndMixedDocumentsWaitForOneRenderer() = runTest {
        var starts = 0
        var ready = false
        val math = WorkerMathStartup { starts++; delay(100); ready = true; true }
        repeat(300) { math.prepare(false, false) }
        assertEquals(0, starts)
        repeat(8) { index ->
            launch {
                math.prepare(index % 2 == 0, index % 2 != 0)
                assertTrue(ready)
            }
        }
        testScheduler.advanceUntilIdle()
        assertEquals(1, starts)
    }

    @Test fun texAloneStartsAndFailurePreventsPublication() = runTest {
        var starts = 0
        val math = WorkerMathStartup { starts++; false }
        repeat(2) {
            assertTrue(runCatching { math.prepare(false, true) }.exceptionOrNull() is IllegalStateException)
        }
        assertEquals(1, starts)
    }
}
