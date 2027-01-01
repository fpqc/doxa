package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.paginatedreader.EpubSearchMark
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.shared.ui.SharedReaderEpubTopBarHeight
import io.github.fpqc.doxa.shared.ui.SharedReaderTabStripHeight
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

    @Test fun matchPlacementReservesOnlyTheRowsOutsideTheSearchField() = runTest {
        val state = EpubSearchSession(this) { emptyList() }.state
        fun placement(width: Int, height: Int = 400, scale: Float = 1f, overview: Boolean = true) =
            state.matchPlacement(width.dp, height.dp, scale, overview)

        state.searchResults = listOf(hit("one", 0))
        state.currentSearchResultIndex = 0
        state.showSearchResultsPanel = false
        assertFalse(placement(840).preview)
        assertEquals(SharedReaderEpubTopBarHeight + SharedReaderTabStripHeight, placement(840).toolsAbove(true))
        state.isSearchActive = true
        assertEquals(MatchPlacement.INLINE, placement(840, scale = 1.25f))
        assertTrue(placement(840).preview)
        assertEquals(SharedReaderEpubTopBarHeight, placement(840).toolsAbove(false))
        assertEquals(MatchPlacement.ROW, placement(839))
        assertEquals(MatchPlacement.ROW, placement(840, 840))
        assertEquals(MatchPlacement.ROW, placement(840, overview = false))
        assertEquals(SharedReaderEpubTopBarHeight + 48.dp, placement(340).toolsAbove(false))
        assertEquals(SharedReaderEpubTopBarHeight + 88.dp, placement(339).toolsAbove(false))
        assertEquals(MatchPlacement.STACKED, placement(840, scale = 1.26f))
        state.showSearchResultsPanel = true
        assertFalse(placement(840).preview)
        state.showSearchResultsPanel = false
        state.searchResults = emptyList()
        assertFalse(placement(840).preview)
    }

    @Test fun pageTapCanTemporarilyHideAnEmptySearch() = runTest {
        val session = EpubSearchSession(this) { emptyList() }
        session.open(null, null)
        var hidden = false
        session.enterPreview(4, false, { error("center") }, { true }) { hidden = true }
        testScheduler.advanceUntilIdle()
        assertTrue(hidden)
        assertFalse(session.state.isSearchActive)
        session.resumeMatch(4)
        assertTrue(session.state.isSearchActive)
        session.draft = "absent"
        session.submit()
        testScheduler.advanceUntilIdle()
        assertTrue(session.readPreview(4))
        session.resumeMatch(4)
        assertEquals("absent", session.draft)
        assertTrue(session.readPreview(4))
        session.settleReading(5)
        session.resumeMatch(5)
        assertFalse(session.state.isSearchActive)
        assertEquals("", session.draft)
    }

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

    @Test fun lateLibraryHitAfterBookSwitchCannotRevivePreview() = runTest {
        val gate = CompletableDeferred<Unit>()
        val first = EpubSearchSession(this) {
            withContext(NonCancellable) { gate.await() }
            listOf(hit(it, 0))
        }
        first.open(null, null)
        first.draft = "doctor"
        first.submit(libraryQuote = "doctor", libraryChapter = 1)
        testScheduler.runCurrent()
        assertTrue(first.state.isSearchInProgress)

        // The reader disposes the old session and creates one keyed to the new book.
        first.close()
        val second = EpubSearchSession(this) { listOf(hit(it, 0), hit(it, 1)) }
        second.open(ReaderLocator(chapterIndex = 3), null)
        second.draft = "doctor"
        second.submit()
        testScheduler.runCurrent()
        assertEquals(hit("doctor", 1), second.select(1))

        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertFalse(first.state.isSearchActive)
        assertTrue(first.state.searchResults.isEmpty())
        assertNull(first.pendingPreview)
        assertNull(second.pendingPreview)
        assertEquals(1, second.state.currentSearchResultIndex)
        assertEquals(2, second.state.searchResults.size)
    }

    @Test fun reflowRequeriesSameBookAndFindsOccurrenceEvenWhenOrdinalChanges() = runTest {
        val origin = Locator(3, 12, 4).toEpubJumpLocator(45)
        val first = EpubSearchSession(this) { listOf(hit(it, 0), hit(it, 1)) }
        first.open(origin, EpubOverviewReturn(OverviewPagePosition(3, 2)))
        first.draft = "doctor"
        first.submit()
        testScheduler.advanceUntilIdle()
        first.select(1)
        first.draft = "other"
        val saved = first.saveSearch("one")
        first.close()
        assertTrue(first.saveSearch("one").isEmpty())
        val next = EpubSearchSession(this) { listOf(hit(it, 1)) }
        next.pendingRestore = saved
        assertFalse(next.restoreSearch("two"))
        assertFalse(next.state.isSearchActive)
        next.pendingRestore = saved
        assertTrue(next.restoreSearch("one"))
        testScheduler.advanceUntilIdle()
        assertEquals(0, next.pendingPreview)
        assertEquals("doctor", next.state.searchResults.single().query)
        assertEquals("other", next.draft)
        assertEquals(origin, next.origin)
        assertEquals(OverviewPagePosition(3, 2), next.thumbnail?.position)
        assertFalse(next.restoreSearch("one"))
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

    @Test fun keptSearchResolvesItsExactOriginEvenBeforeRotation() = runTest {
        val marker = EpubOverviewReturn(OverviewPagePosition(4, 2))
        val position = Locator(4, 8, 27)
        val session = EpubSearchSession(this) { listOf(hit(it, 0)) }
        session.open(position.toEpubJumpLocator(30), marker)
        session.draft = "word"
        session.submit()
        testScheduler.advanceUntilIdle()
        session.select(0)
        val layout = Any()
        var saved: EpubOverviewOrigin? = null
        session.keep(0, true, { OverviewPagePosition(4, 3) }, { error("history") },
            { preview, anchor ->
                assertSame(marker, preview)
                assertEquals(position, anchor)
                saved = preview.jumpOrigin(layout, anchor)
            },
            { _, _ -> error("history") }) {}
        testScheduler.advanceUntilIdle()
        val visit = requireNotNull(saved)
        assertTrue(visit.needsResolution(layout))
        assertTrue(visit.needsResolution(Any()))

        // The same preview can back a later TOC jump without a search anchor.
        val chapterVisit = marker.jumpOrigin(layout)
        assertFalse(chapterVisit.needsResolution(layout))
        assertTrue(chapterVisit.needsResolution(Any()))
        assertTrue(visit.needsResolution(layout))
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
        session.keep(0, false, { null }, { actual }, { _, _ -> error("slider") },
            { target, _ -> assertSame(actual, target); saved++ }) {}
        testScheduler.advanceUntilIdle()
        session.keep(0, true, { marker.position }, { actual }, { _, _ -> error("same page") },
            { _, _ -> error("history") }) {}
        session.keep(0, true, { OverviewPagePosition(4, 3) }, { actual }, { preview, anchor ->
                assertSame(marker, preview)
                assertNull(anchor)
                saved++
            },
            { _, _ -> error("history") }) {}
        testScheduler.advanceUntilIdle()
        assertEquals(2, saved)
    }

    @Test fun rapidBackAndCollapseReturnOnceEvenIfTheListClosesFirst() = runTest {
        for (collapse in listOf(false, true)) {
            val session = EpubSearchSession(this) { listOf(hit(it, 0)) }
            val origin = ReaderLocator(chapterIndex = 6, pageIndex = 42)
            session.open(origin, null)
            session.draft = "doctor"
            session.submit()
            testScheduler.runCurrent()
            session.select(0)
            val gate = CompletableDeferred<Unit>()
            val arrivals = mutableListOf<ReaderLocator>()
            var starts = 0
            fun leave() = session.leave(collapse, moved = true) { destination ->
                starts++
                launch { gate.await(); arrivals += destination }
            }
            if (!collapse) assertEquals(EpubSearchSession.Exit.REWIND, leave())
            assertEquals(EpubSearchSession.Exit.LIST, leave())
            assertEquals(0, session.returnFocus)
            assertEquals(EpubSearchSession.Exit.CLOSE, leave())
            assertFalse(session.state.isSearchActive)
            gate.complete(Unit)
            testScheduler.advanceUntilIdle()
            assertEquals(1, starts)
            assertEquals(listOf(origin), arrivals)
        }
    }

    @Test fun newSelectionOrBookDisposalCancelsTheReturn() = runTest {
        val session = EpubSearchSession(this) { listOf(hit(it, 0)) }
        session.open(ReaderLocator(chapterIndex = 6), null)
        session.draft = "doctor"
        session.submit()
        testScheduler.runCurrent()
        repeat(2) { step ->
            session.select(0)
            val returning = launch { CompletableDeferred<Unit>().await() }
            session.leave(false, true) { returning }
            if (step == 0) session.select(0) else session.close()
            assertTrue(returning.isCancelled)
        }
    }

    @Test fun interruptedPreviewCannotHideBarsOrReopenTheKeyboard() = runTest {
        val session = EpubSearchSession(this) { listOf(hit(it, 0)) }
        session.open(null, null)
        session.draft = "doctor"
        session.submit()
        testScheduler.runCurrent()
        val result = session.select(0)!!
        session.nativeLanding(result, Locator(1, 0, 0), 6, true)
        val gate = CompletableDeferred<Unit>()
        var hidden = false
        session.enterPreview(8, true, { withContext(NonCancellable) { gate.await() } }, { true }) { hidden = true }
        testScheduler.runCurrent()
        session.interrupt()
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertFalse(hidden)
        assertTrue(session.state.isSearchActive)
        session.enterPreview(9, false, { error("already centered") }, { true }) { hidden = true }
        testScheduler.advanceUntilIdle()
        assertTrue(hidden)
        session.resumeMatch(9)
        assertFalse(session.autoFocus)
        assertNotNull(session.mark)
        session.close()
        session.open(null, null)
        assertTrue(session.autoFocus)
    }

    @Test fun libraryAutoStepBelongsToOneSubmissionEvenForIdenticalQueries() = runTest {
        val session = EpubSearchSession(this) { listOf(hit("first passage", 0), hit("second passage", 1)) }
        session.open(null, null, focus = false)
        assertFalse(session.autoFocus)
        session.draft = "passage"
        session.submit("second passage", 1)
        testScheduler.advanceUntilIdle()
        assertEquals(1, session.pendingPreview)
        session.select(0)
        assertNull(session.pendingPreview)
        session.submit("missing", 1)
        testScheduler.advanceUntilIdle()
        assertEquals(0, session.pendingPreview)
        session.submit()
        testScheduler.advanceUntilIdle()
        assertNull(session.pendingPreview)
        assertEquals(-1, session.state.currentSearchResultIndex)
    }
}
