package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.ReaderScreenState
import io.github.fpqc.doxa.shared.AppReaderSessionState
import io.github.fpqc.doxa.shared.AppTabState
import io.github.fpqc.doxa.data.RecentFileItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class EpubReaderTabsTest {
    @Test fun drawerAndStripExcludeDisabledTabsAndReflowedDocuments() {
        val books = listOf(RecentFileItem("a", null, FileType.EPUB, "a", 1L))
        val state = ReaderScreenState(textOpenTabs = books, readerSession = AppReaderSessionState(bookId = "a"))
        assertEquals(books, state.visibleTextTabs())
        assertEquals(emptyList<RecentFileItem>(), state.copy(tabState = AppTabState(isEnabled = false)).visibleTextTabs())
        assertEquals(emptyList<RecentFileItem>(), state.copy(readerSession = AppReaderSessionState(bookId = "b_reflow")).visibleTextTabs())
    }

    @Test fun fallbackMustFinishBeforeSwitch() = runTest {
        val events = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val job = launch {
            switchReaderTab("a", "b", { events += it; gate.await() }, { events += it })
        }
        testScheduler.runCurrent()
        assertEquals(listOf("tab_switch"), events)
        gate.complete(Unit)
        job.join()
        assertEquals(listOf("tab_switch", "b"), events)
    }

    @Test fun pickerDismissesBeforeCaptureAndSelection() = runTest {
        val events = mutableListOf<String>()
        switchReaderTab("a", "b", { events += it }, { events += it }) { events += "hide" }
        assertEquals(listOf("hide", "new_tab", "b"), events)
    }

    @Test fun currentTabNeedsNoWrite() = runTest {
        switchReaderTab("a", "a", { error("capture") }, { error("switch") })
    }

    @Test fun cancellationDuringCapturePreventsNavigation() = runTest {
        launch {
            switchReaderTab("a", "b", { currentCoroutineContext().cancel() }, { error("switch") })
        }.join()
    }

    @Test fun pickerListsOnlyUnopenedTextBooksNewestFirst() {
        fun book(id: String, time: Long, type: FileType = FileType.EPUB) =
            RecentFileItem(id, null, type, id, time, title = "Title $id", author = "Writer")
        val books = listOf(book("a", 1), book("b", 2), book("c", 3), book("d_reflow", 4), book("p", 5, FileType.PDF))
        val candidates = newTextTabCandidates(books, listOf("b"), false)
        assertEquals(listOf("c", "a"), candidates.map { it.bookId })
        assertEquals("Title c", candidates.first().title)
        assertEquals("Writer", candidates.first().subtitle)
    }

    @Test fun latestChoiceWinsWhileOldCaptureIsSuspended() = runTest {
        val pending = PendingTabChange(this)
        val gate = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        pending.select("b") { switchReaderTab("a", "b", { gate.await() }, { events += it }) }
        testScheduler.runCurrent()
        pending.select("c") { switchReaderTab("a", "c", {}, { events += it }) }
        testScheduler.runCurrent()
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(listOf("c"), events)
    }

    @Test fun closingDestinationCancelsNavigationAndOnlyActiveCloseCaptures() = runTest {
        val pending = PendingTabChange(this)
        val events = mutableListOf<String>()
        pending.select("b") { events += "opened" }
        pending.close("a", "b", { error("inactive") }, { events += it })
        pending.close("a", "a", { events += it }, { events += it })
        testScheduler.runCurrent()
        assertEquals(listOf("b", "tab_close", "a"), events)
    }
}
