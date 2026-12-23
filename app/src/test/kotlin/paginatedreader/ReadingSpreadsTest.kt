package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.*
import org.junit.Test

class ReadingSpreadsTest {
    @Test fun firstPassageBecomesReadableWhileTheFileIsStillStreaming() {
        val opening = OpeningPages(Locator(0, 0, 0))
        opening.append(Page(listOf(ParagraphBlock(AnnotatedString("text"), blockIndex = 0))))
        assertFalse(opening.following.isCompleted)
        assertTrue(opening.ready.isCompleted)
        assertEquals(0, kotlinx.coroutines.runBlocking { opening.ready.await() })
    }

    @Test fun splitParagraphWaitsOnlyForExactRange() {
        val opening = OpeningPages(Locator(4, 2, 30))
        fun append(offset: Int) = opening.append(Page(listOf(ParagraphBlock(
            AnnotatedString("a".repeat(10)), blockIndex = 2, startCharOffsetInSource = offset))))
        for (offset in 0..20 step 10) append(offset)
        assertFalse(opening.ready.isCompleted)
        append(30)
        assertTrue(opening.ready.isCompleted)
        assertFalse(opening.following.isCompleted)
        assertTrue(append(40))
        assertTrue(opening.following.isCompleted)
        append(50)
        assertEquals(3, kotlinx.coroutines.runBlocking { opening.ready.await() })
        assertEquals(30, (opening.page(3)!!.content.first() as ParagraphBlock).startCharOffsetInSource)
        assertNull(opening.page(6))
        assertEquals(30L, opening.before(3))
        val view = ReadingSpreads()
        view.attach(4)
        view.published(4, 20, opening.size())
        assertEquals(26, view.spreadCount(500, false))
        view.correct(1, 7)
        assertEquals(26, view.spreadCount(507, false))
        view.finished(4)
        assertEquals(500, view.spreadCount(507, false))
    }

    @Test fun onlyTheFirstHalfOfAPairNeedsAnotherPage() {
        assertFalse(needsFacingPage(0, false))
        assertFalse(needsFacingPage(7, false))
        assertTrue(needsFacingPage(0, true))
        assertFalse(needsFacingPage(7, true))
        assertTrue(needsFacingPage(8, true))
    }

    @Test fun priorCorrectionsPreserveBothPagesAndAutomaticTurns() {
        for (paired in listOf(false, true)) for (delta in -11..11) {
            val view = ReadingSpreads()
            view.attach(9)
            val before = view.visibleBookPages(20, 100, paired)
            view.correct(10, 3)
            view.correct(8, delta)
            val after = before.map { it + delta }
            assertEquals(after, view.visibleBookPages(20, 103 + delta, paired))
            val index = view.settle(20, paired)
            assertEquals(after, view.visibleBookPages(index, 103 + delta, paired))
            assertEquals(after.reversed(), view.visibleBookPagesForDisplay(index, 103 + delta, paired, true))
            for (page in after) assertEquals(index, view.bookPageToSpread(page, 103 + delta, paired))
            assertEquals(after.last() + 1, view.spreadToBookPage(index + 1, 103 + delta, paired))
            assertEquals(after.first() - 1, view.visibleBookPages(index - 1, 103 + delta, paired).last())
            view.retarget(17)
            assertEquals(0, view.origin)
            assertEquals(if (paired) 5 else 10, view.bookPageToSpread(10, 103 + delta, paired))
        }
    }

    @Test fun shiftedPairingVisitsEachPageOnceIncludingOddTail() {
        for (count in 1..50) {
            val view = ReadingSpreads()
            view.attach(2)
            view.correct(0, 1)
            view.settle(1, true)
            assertEquals(listOf(0), view.visibleBookPages(0, count, true))
            val pages = (0 until view.spreadCount(count, true)).flatMap { view.visibleBookPages(it, count, true) }
            assertEquals((0 until count).toList(), pages)
        }
    }
}
