package com.aryan.reader.epubreader

import androidx.compose.ui.text.AnnotatedString
import com.aryan.reader.paginatedreader.EpubSearchMark
import com.aryan.reader.paginatedreader.Locator
import com.aryan.reader.shared.ReaderLocator
import com.aryan.reader.shared.SearchResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

class EpubSearchSessionTest {
    private fun hit(query: String, ordinal: Int) =
        SearchResult(1, "Section", AnnotatedString(query), query, ordinal, 0)

    @Test fun draftAndClearPreserveSelectionOriginAndList() = runTest {
        val calls = mutableListOf<String>()
        val session = EpubSearchSession(this) { calls += it; listOf(hit(it, 0), hit(it, 1)) }
        val origin = ReaderLocator(chapterIndex = 3)
        session.open(origin, null)
        assertFalse(session.state.showSearchResultsPanel)
        session.draft = " one "
        assertTrue(calls.isEmpty())
        session.submit()
        testScheduler.advanceUntilIdle()
        val list = session.list
        assertEquals(-1, session.state.currentSearchResultIndex)
        assertEquals(hit("one", 1), session.select(1))
        assertNull(session.select(2))
        session.draft = ""
        session.open(null, null)
        assertEquals(origin, session.origin)
        assertEquals(1, session.state.currentSearchResultIndex)
        session.results()
        assertEquals(1, session.returnFocus)
        assertSame(list, session.list)
        session.draft = "two"
        assertEquals(listOf("one"), calls)
        session.submit()
        assertNotSame(list, session.list)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("one", "two"), calls)
        assertEquals(origin, session.origin)
    }

    @Test fun delayedQueryCannotReplaceNewerResponseOrReopenClosedBook() = runTest {
        val gate = CompletableDeferred<Unit>()
        val session = EpubSearchSession(this) {
            if (it == "slow") withContext(NonCancellable) { gate.await() }
            listOf(hit(it, 0))
        }
        session.open(null, null)
        session.draft = "slow"
        session.submit()
        testScheduler.runCurrent()
        session.draft = "fast"
        session.submit()
        testScheduler.runCurrent()
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals("fast", session.state.searchResults.single().query)
        val job = launch { CompletableDeferred<Unit>().await() }
        session.navigation = job
        session.close()
        assertTrue(job.isCancelled)
        assertFalse(session.state.isSearchActive)
        assertTrue(session.state.searchResults.isEmpty())
        session.open(null, null)
        session.draft = "fast"
        session.submit()
        session.close()
        testScheduler.advanceUntilIdle()
        assertTrue(session.state.searchResults.isEmpty())
    }

    @Test fun errorAndEmptyAreSeparateResponses() = runTest {
        val session = EpubSearchSession(this) { if (it == "bad") error("read") else emptyList() }
        session.open(null, null)
        for (query in listOf("bad", "absent")) {
            session.draft = query
            session.submit()
            assertTrue(session.state.isSearchInProgress)
            testScheduler.advanceUntilIdle()
            assertEquals(query == "bad", session.failed)
            assertFalse(session.state.isSearchInProgress)
            assertTrue(session.state.showSearchResultsPanel)
        }
    }

    @Test fun backRewindsOnceAndCollapseShowsResultsDirectly() = runTest {
        val session = EpubSearchSession(this) { listOf(hit(it, 0)) }
        session.open(ReaderLocator(chapterIndex = 0, pageIndex = 0), null)
        session.draft = "0018"
        session.submit()
        testScheduler.advanceUntilIdle()
        session.select(0)
        assertEquals(EpubSearchSession.Exit.LIST, session.exit(collapse = true, moved = true))
        assertEquals(EpubSearchSession.Exit.LIST, session.exit(collapse = false, moved = false))
        assertEquals(EpubSearchSession.Exit.REWIND, session.exit(collapse = false, moved = true))
        session.rewind()
        assertEquals(0, session.state.currentSearchResultIndex)
        assertEquals(EpubSearchSession.Exit.LIST, session.exit(collapse = false, moved = true))
        session.results()
        assertEquals(EpubSearchSession.Exit.CLOSE, session.exit(collapse = false, moved = false))
    }

    @Test fun onlySelectedOccurrencePaintsIncludingSplitAndSingleCharacterHits() {
        val mark = EpubSearchMark(Locator(1, 4, 7), 6)
        assertNull(mark.inChapter(2))
        assertNull(mark.range(3, 0, 20))
        assertNull(mark.range(4, 0, 7))
        assertEquals(7..12, mark.range(4, 0, 22))
        assertEquals(7..8, mark.range(4, 0, 9))
        assertEquals(0..3, mark.range(4, 9, 10))
        assertEquals(2..2, mark.copy(length = 1).range(4, 5, 8))
    }

    @Test fun readingMatchResumesUntilTurnOrDone() = runTest {
        val session = EpubSearchSession(this) { listOf(hit(it, 0)) }
        val origin = ReaderLocator(chapterIndex = 0)
        session.open(origin, null)
        session.draft = "anna"
        session.submit()
        testScheduler.advanceUntilIdle()
        val result = session.select(0)!!
        val list = session.list
        val target = Locator(1, 4, 7)
        session.nativeLanding(result, target, 9, false)
        assertTrue(session.readPreview(4))
        session.resumeMatch(4)
        session.nativeLanding(result, target, 9, true)
        assertTrue(session.readPreview(4))
        assertFalse(session.state.isSearchActive)
        session.settleReading(4)
        assertEquals(EpubSearchMark(target, 4), session.mark)
        session.resumeMatch(4)
        assertTrue(session.state.isSearchActive)
        assertSame(list, session.list)
        assertEquals(origin, session.origin)
        assertEquals("anna", session.draft)
        assertEquals(0, session.state.currentSearchResultIndex)
        assertTrue(session.readPreview(4))
        session.settleReading(5)
        session.resumeMatch(4)
        assertFalse(session.state.isSearchActive)
        assertNull(session.mark)
        assertTrue(session.state.searchResults.isEmpty())
        session.open(origin, null)
        session.close()
        session.resumeMatch(4)
        assertFalse(session.state.isSearchActive)
    }

    @Test fun overviewPanKeepsResolvedHitUntilDone() = runTest {
        val session = EpubSearchSession(this) { listOf(hit(it, 0)) }
        session.open(null, null)
        session.draft = "anna"
        session.submit()
        testScheduler.advanceUntilIdle()
        val result = session.select(0)!!
        val target = Locator(1, 4, 7)
        session.nativeLanding(result, target, 9, true)
        session.interrupt()
        assertEquals(EpubSearchMark(target, 4), session.mark)
        assertTrue(session.readPreview(10))
        assertFalse(session.state.isSearchActive)
        assertEquals(EpubSearchMark(target, 4), session.mark)
        session.resumeMatch(10)
        assertTrue(session.state.isSearchActive)
        assertEquals(9, session.landing?.pageIndex)
        assertEquals(0, session.state.currentSearchResultIndex)
        session.interrupt()
        assertTrue(session.readPreview(9))
        session.resumeMatch(9)
        session.whenSettled(0) { session.close() }
        testScheduler.advanceUntilIdle()
        session.resumeMatch(9)
        assertFalse(session.state.isSearchActive)
        assertNull(session.mark)
    }

    @Test fun webOriginUsesLiveCfiBeforePreviewAndRejectsLateReplies() = runTest {
        val session = EpubSearchSession(this) { listOf(hit(it, 0)) }
        val fallback = ReaderLocator(chapterIndex = 1, cfi = "android-scroll:808")
        val position = EpubWebPosition.Exact(Locator(1, 2, 3), "/4/2:3")
        session.open(fallback, null)
        session.captureOrigin { EpubWebPosition.Unavailable }
        assertEquals(fallback, session.origin)
        session.captureOrigin { position }
        assertEquals(position.cfi, session.origin?.cfi)
        session.close()
        session.open(fallback, null)
        val gate = CompletableDeferred<Unit>()
        session.captureOrigin { gate.await(); position }
        session.draft = "doctor"
        session.submit()
        testScheduler.runCurrent()
        session.select(0)
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(fallback, session.origin)
    }

    @Test fun earlyDoneWaitsAndRetargetOrDragInvalidatesIt() = runTest {
        val session = EpubSearchSession(this) { listOf(hit(it, 0), hit(it, 1)) }
        session.open(null, null)
        session.draft = "anna"
        session.submit()
        testScheduler.advanceUntilIdle()
        var commits = 0
        session.select(0)
        session.navigation = launch { CompletableDeferred<Unit>().await() }
        session.whenSettled(0) { commits++ }
        testScheduler.runCurrent()
        assertEquals(0, commits)
        session.select(1)
        session.select(0)
        testScheduler.advanceUntilIdle()
        assertEquals(0, commits)
        session.navigation = launch { CompletableDeferred<Unit>().await() }
        session.whenSettled(0) { commits++ }
        session.interrupt()
        testScheduler.advanceUntilIdle()
        assertTrue(session.dragged)
        assertNull(session.mark)
        assertEquals(0, commits)
        val gate = CompletableDeferred<Unit>()
        session.select(1)
        session.navigation = launch { gate.await() }
        session.whenSettled(1) { commits++ }
        testScheduler.runCurrent()
        assertEquals(0, commits)
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(1, commits)
    }

    @Test fun doneWaitsForWebDispatchAndStoresOneReturnPath() = runTest {
        val result = hit("word", 0)
        val origin = ReaderLocator(chapterIndex = 4)
        val session = EpubSearchSession(this) { listOf(result) }
        session.open(origin, null)
        session.draft = "word"
        session.submit()
        testScheduler.advanceUntilIdle()
        session.previewWeb(session.select(0)!!, 4) { _, _ -> }
        val events = mutableListOf<String>()
        session.keep(0, false, { error("position") }, { error("current") }, { error("slider") },
            { target, from ->
                assertEquals(origin, from)
                assertEquals(session.landing, target)
                events.add("history")
            }) { events.add("done") }
        testScheduler.advanceUntilIdle()
        assertTrue(events.isEmpty())
        session.takeWebJump(session.webJump!!, 1, true)!!.dispatch(listOf(result), emptyList(), 1) {
            events.add("scroll")
        }
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("scroll", "history", "done"), events)
    }

    @Test fun doneAfterPanningUsesActualLandingOrOriginalSliderThumbnail() = runTest {
        val result = hit("word", 0)
        val marker = EpubOverviewReturn(OverviewPagePosition(4, 2))
        val session = EpubSearchSession(this) { listOf(result) }
        session.open(ReaderLocator(chapterIndex = 4), marker)
        session.draft = "word"
        session.submit()
        testScheduler.advanceUntilIdle()
        session.select(0)
        session.nativeLanding(result, Locator(1, 0, 0), 2, true)
        session.interrupt()
        val actual = ReaderLocator(chapterIndex = 5)
        var saved = 0
        session.keep(0, false, { null }, { actual }, { error("slider") },
            { target, _ -> assertSame(actual, target); saved++ }) {}
        testScheduler.advanceUntilIdle()
        session.keep(0, true, { marker.position }, { actual }, { error("same page") },
            { _, _ -> error("history") }) {}
        session.keep(0, true, { OverviewPagePosition(4, 3) }, { actual }, { assertSame(marker, it); saved++ },
            { _, _ -> error("history") }) {}
        testScheduler.advanceUntilIdle()
        assertEquals(2, saved)
    }
}
