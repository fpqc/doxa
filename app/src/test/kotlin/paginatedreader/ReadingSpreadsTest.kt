package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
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

    private val textPage = Page(listOf(ParagraphBlock(AnnotatedString("abc"), blockIndex = 2)))

    @Test fun previousAndTargetMustBothBeReadyInEitherOrder() = runTest {
        for (targetFirst in listOf(false, true)) {
            val previous = CompletableDeferred<List<Page>?>()
            val complete = CompletableDeferred<List<Page>?>()
            val opening = OpeningPages(Locator(3, 2, 1))
            val view = ReadingSpreads()
            val ready = async {
                view.awaitOpening(3, 10, false, opening, complete, { 49 }, { error("No full layout") }) {
                    assertEquals(2, it)
                    previous.await()
                }
            }
            if (targetFirst) opening.append(textPage) else previous.complete(listOf(textPage))
            testScheduler.runCurrent()
            assertFalse(ready.isCompleted)
            if (targetFirst) previous.complete(listOf(textPage)) else opening.append(textPage)
            assertEquals(0, ready.await())
            assertFalse(complete.isCompleted)
            assertFalse(opening.following.isCompleted)
        }
    }

    @Test fun emptyFilesCannotStandInForThePreviousFacingPage() = runTest {
        val previous = CompletableDeferred<List<Page>?>()
        val complete = CompletableDeferred<List<Page>?>()
        val opening = OpeningPages(Locator(3, 2, 1))
        val view = ReadingSpreads()
        val ready = async {
            view.awaitOpening(3, 6, true, opening, complete, { 7 }, { error("Keep the exact match") }) {
                when (it) {
                    2 -> emptyList()
                    1 -> previous.await()
                    else -> error("Unexpected file $it")
                }
            }
        }
        opening.append(textPage)
        testScheduler.runCurrent()
        assertFalse(ready.isCompleted)
        complete.complete(listOf(textPage))
        opening.clear()
        testScheduler.runCurrent()
        assertFalse(ready.isCompleted)
        previous.complete(listOf(textPage))
        assertEquals(0, ready.await())
    }

    @Test fun pairedOpeningWaitsAcrossEmptyFilesAndKeepsParityWhenEarlierCountsChange() = runTest {
        val next = CompletableDeferred<List<Page>?>()
        val complete = CompletableDeferred<List<Page>?>()
        val view = ReadingSpreads()
        val ready = async {
            view.awaitOpening(2, 5, true, null, complete, { 8 }, { 0 }) {
                when (it) {
                    1 -> listOf(textPage)
                    3 -> emptyList()
                    4 -> next.await()
                    else -> error("Unexpected file $it")
                }
            }
        }
        complete.complete(listOf(textPage))
        testScheduler.runCurrent()
        assertFalse(ready.isCompleted)
        view.correct(0, 3)
        next.complete(listOf(textPage))
        assertEquals(0, ready.await())
        assertEquals(listOf(11, 12), view.visibleBookPages(4, 13, true))
    }

    @Test fun streamedSpreadsDoNotAdvertiseAnUncommittedHalf() = runTest {
        val opening = OpeningPages(Locator(0, 2, 0))
        val complete = CompletableDeferred<List<Page>?>()
        val view = ReadingSpreads()
        val ready = async {
            view.awaitOpening(0, 1, true, opening, complete, { 0 }, { error("No full layout") }) {
                error("Only one file")
            }
        }
        opening.append(textPage)
        testScheduler.runCurrent()
        assertFalse(ready.isCompleted)
        opening.append(textPage)
        assertEquals(0, ready.await())
        assertFalse(complete.isCompleted)
        view.published(0, 0, 3)
        assertEquals(1, view.spreadCount(50, true))
        assertEquals(3, view.spreadCount(50, false))
        view.finished(0)
        assertEquals(2, view.spreadCount(3, true))
    }

    @Test fun missingLayoutCannotProveEndOfBook() = runTest {
        suspend fun ready(file: Int, count: Int, pages: List<Page>?) = ReadingSpreads().awaitOpening(
            file, count, true, null, CompletableDeferred(pages), { 0 }, { 0 }, { null },
        )
        assertNull(ready(0, 1, null))
        assertNull(ready(0, 2, listOf(textPage)))
        assertNull(ready(1, 2, listOf(textPage)))
        assertEquals(0, ready(0, 1, listOf(textPage)))
    }

    @Test fun pageAtRepeatedStartBelongsToTheFirstNonEmptyFile() {
        val starts = intArrayOf(0, 0, 2, 5, 5, 5, 8)
        val expected = listOf(1, 1, 2, 2, 2, 5, 5, 5, 6)
        assertEquals(expected, expected.indices.map { starts.spineAtPage(it) })
    }
}
