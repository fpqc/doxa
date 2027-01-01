package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.shared.SummarizationResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PdfPageSummaryTest {
    @Test fun summaryUsesOriginalPageAndWritesExactlyOnceAfterCompletion() = runTest {
        val summary = PdfPageSummary()
        val layout = listOf(VirtualPage.BlankPage("inserted", 100, 200), VirtualPage.PdfPage(0))
        assertNull(pdfSummarySource(0, layout))
        assertEquals(0, pdfSummarySource(1, layout))
        assertEquals(1, pdfSummarySource(1, emptyList()))
        val saved = mutableListOf<String>()
        val done = CompletableDeferred<Unit>()
        summary.start(this, 1, 0, { saved.add(it) }) { send ->
            send(SummarizationResult(summary = "first"))
            done.await()
            send(SummarizationResult(summary = " second"))
        }
        testScheduler.runCurrent()
        summary.retain(1, 0)
        assertEquals("first", summary.forPage(1, 0)?.result?.summary)
        assertEquals(0, saved.size)
        done.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("first second"), saved)
        assertFalse(summary.forPage(1, 0)!!.loading)
    }

    @Test fun displayMoveSourceReplacementBlankInsertionAndDisposalRejectOldResults() = runTest {
        for (replacement in listOf(2 to 0, 1 to 1, 1 to null, null)) {
            val summary = PdfPageSummary()
            lateinit var late: (SummarizationResult) -> Unit
            summary.start(this, 1, 0, { error("saved expired result") }) { send ->
                late = send
                send(SummarizationResult(summary = "partial"))
                CompletableDeferred<Unit>().await()
            }
            testScheduler.runCurrent()
            if (replacement == null) summary.clear() else {
                assertNull(summary.forPage(replacement.first, replacement.second))
                summary.retain(replacement.first, replacement.second)
            }
            late(SummarizationResult(summary = "late"))
            testScheduler.advanceUntilIdle()
            assertFalse(summary.active)
            assertNull(summary.forPage(1, 0))
        }
    }
}
