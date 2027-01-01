package io.github.fpqc.doxa.pdf

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfZoomResetsTest {
    private fun page(scale: Float, locked: Boolean) = needsPdfZoomReset(scale, 1f, locked)

    private fun vertical(scale: Float, fit: Float, locked: Boolean) = needsPdfZoomReset(scale, fit, locked)

    @Test fun paginatedCameraResetsOnlyAboveOneWhenUnlocked() {
        assertEquals(false, page(1f, false))
        assertEquals(true, page(1.01f, false))
        assertEquals(false, page(2f, true))
    }

    @Test fun scrollingCameraUsesFitRatherThanAbsoluteZoom() {
        assertEquals(false, vertical(1.3f, 1.3f, false))
        assertEquals(false, vertical(1.1f, 1.3f, false))
        assertEquals(true, vertical(.8f, .7f, false))
        assertEquals(false, vertical(.8f, .7f, true))
    }

    @Test fun attachingAfterARequestDoesNotReplayItEvenWhenAnotherPageWasListening() = runTest {
        val requests = PdfZoomResets()
        var first = 0
        var second = 0
        var peer = 0
        requests.request()
        backgroundScope.launch { requests.observe { first++ } }
        backgroundScope.launch { PdfZoomResets().observe { peer++ } }
        testScheduler.runCurrent()
        assertEquals(0, first)
        requests.request()
        testScheduler.runCurrent()
        backgroundScope.launch { requests.observe { second++ } }
        testScheduler.runCurrent()
        assertEquals(1, first)
        assertEquals(0, second)
        requests.request()
        testScheduler.runCurrent()
        assertEquals(2, first)
        assertEquals(1, second)
        assertEquals(0, peer)
    }

    @Test fun retappingRedirectsAndDetachingCancelsTheOldCameraWrite() = runTest {
        val requests = PdfZoomResets()
        var started = 0
        var finished = 0
        val view = backgroundScope.launch {
            requests.observe {
                started++
                delay(300)
                finished++
            }
        }
        testScheduler.runCurrent()
        requests.request()
        testScheduler.advanceTimeBy(150)
        requests.request()
        testScheduler.advanceTimeBy(151)
        assertEquals(2, started)
        assertEquals(0, finished)
        view.cancelAndJoin()
        testScheduler.advanceTimeBy(300)
        assertEquals(0, finished)
    }
}
