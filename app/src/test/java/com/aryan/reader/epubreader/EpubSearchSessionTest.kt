package com.aryan.reader.epubreader

import androidx.compose.ui.text.AnnotatedString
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
}
