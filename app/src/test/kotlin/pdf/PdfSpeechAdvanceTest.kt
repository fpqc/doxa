package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.reader.ReaderPageSpreadMode
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PdfSpeechAdvanceTest {
    // Display pages 2 and 4 are user-inserted blanks.
    private val pages = listOf(0, 1, null, 2, null, 3)
    private fun next(source: Int?, display: Int?) = nextPdfSpeechPage(
        source, display, 4, pages::getOrNull, pages::indexOf,
    )

    @Test fun serviceRebindUsesTheLastSpokenDisplayPageInsteadOfTheViewport() {
        assertEquals(5, next(null, 3))
        assertEquals(5, next(2, null))
        assertNull(next(null, 2))
        assertNull(next(null, 99))
        assertNull(next(null, null))
        assertNull(next(3, 5))
    }

    @Test fun continuesInsideASpreadThenRevealsExactlyOneSlotAcrossAnInsertedBlank() = runTest {
        val advance = PdfSpeechAdvance(this)
        val settings = ReaderSettings(pageSpreadMode = ReaderPageSpreadMode.TWO_PAGE, pdfFirstPageStandaloneInSpread = false)
        val spoken = mutableListOf<Int>()
        val moves = mutableListOf<Int>()
        for (source in 0..1) {
            val target = requireNotNull(next(source, null))
            advance.prepare(true) {
                advance.reveal(pdfPagerSlot(target, pages.size, settings), 0) { moves.add(it) }
                spoken.add(target)
            }
            runCurrent()
        }
        assertEquals(listOf(1, 3), spoken)
        assertEquals(listOf(1), moves)
        assertFalse(advance.advancing)
        assertTrue(advance.automaticChange(1))
        assertFalse(advance.automaticChange(1))
    }

    @Test fun replacementWhileScrollingCancelsTheOldStartWithoutClearingTheNewOne() = runTest {
        val advance = PdfSpeechAdvance(this)
        var started = false
        advance.prepare(true) {
            advance.reveal(2, 1) { awaitCancellation() }
            started = true
        }
        runCurrent()
        assertTrue(advance.moving)
        advance.prepare(true) { advance.reveal(3, 1) { awaitCancellation() } }
        runCurrent()
        assertTrue(advance.moving)
        assertTrue(advance.advancing)
        advance.cancel()
        runCurrent()
        assertFalse(started)
        assertFalse(advance.moving)
        assertFalse(advance.advancing)
        assertFalse(advance.automaticChange(3))
    }

    @Test fun manualTurnWhileExtractingCannotPublishLateSpeech() = runTest {
        val advance = PdfSpeechAdvance(this)
        val text = kotlinx.coroutines.CompletableDeferred<String>()
        var spoken: String? = null
        advance.prepare(true) {
            advance.reveal(1, 0) {}
            spoken = text.await()
        }
        runCurrent()
        assertFalse(advance.automaticChange(2))
        advance.cancel()
        text.complete("retired page")
        runCurrent()
        assertNull(spoken)
        assertFalse(advance.advancing)
    }

    @Test fun aTurnCancelsAnUnacknowledgedStartButNeverItsReplacement() = runTest {
        val advance = PdfSpeechAdvance(this)
        advance.prepare(true) { advance.sent(4L) }
        runCurrent()
        assertFalse(advance.advancing)
        assertTrue(advance.cancelForTurn(4L))
        assertFalse(advance.cancelForTurn(4L))
        advance.sent(5L)
        assertFalse(advance.cancelForTurn(6L))
        advance.sent(7L)
        advance.acknowledged()
        assertFalse(advance.cancelForTurn(7L))
    }

    @Test fun permissionPreservesSelectionExactlyOnceAndRejectsStaleResults() = runTest {
        val advance = PdfSpeechAdvance(this)
        val starts = mutableListOf<Pair<Int, Int?>>()
        fun result(version: Long) = advance.consumePermission(version) { page, offset -> starts.add(page to offset) }
        advance.awaitPermission(1L, 3, 42)
        result(1L)
        result(1L)
        advance.awaitPermission(1L, 4, 77)
        result(2L)
        advance.awaitPermission(2L, 5, 101)
        advance.cancel()
        result(2L)
        advance.awaitPermission(2L, 6, null)
        result(2L)
        assertEquals(listOf(3 to 42, 6 to null), starts)
    }
}
