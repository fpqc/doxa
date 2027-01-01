package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.SourceResume
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchHit
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

class EpubLibrarySearchTest {
    private val origin = ReaderLocator(chapterIndex = 1, blockIndex = 2, charOffset = 3, pageIndex = 4)
    private val hit = SharedGlobalSearchHit("book", 0, ReaderLocator(chapterIndex = 5), "record", score = 1.0, chapterIndex = 5)
    private val link = SharedLibrarySearchDeepLink("book", "record", hit, origin)

    @Test fun delayedOriginCannotOpenSearchOrConsumeAnIdenticalNewerRequest() = runTest {
        val gate = CompletableDeferred<Unit>()
        var active = 8L
        var pending: SharedLibrarySearchDeepLink? = link
        val lookup = launch(start = CoroutineStart.UNDISPATCHED) {
            link.enterEpubSearch(8L, null, null, { gate.await(); it }, { id, expected ->
                assertEquals(8L, id)
                assertSame(link, expected)
                (id == active && pending === expected).also { if (it) pending = null }
            }) { error("stale history or search") }
        }
        active++
        val replacement = link.copy()
        pending = replacement
        gate.complete(Unit)
        lookup.join()
        assertSame(replacement, pending)
    }

    @Test fun cancelledLayoutLeavesTheSameRequestAvailableEvenIfMigrationIgnoresCancellation() = runTest {
        val gate = CompletableDeferred<Unit>()
        val lookup = launch(start = CoroutineStart.UNDISPATCHED) {
            link.enterEpubSearch(8L, null, null, {
                withContext(NonCancellable) { gate.await() }
                it
            }, { _, _ -> error("premature consumption") }) { error("stale history") }
        }
        lookup.cancel()
        gate.complete(Unit)
        lookup.join()
        assertTrue(lookup.isCancelled)
    }

    @Test fun sourceOriginWaitsForPaginator() = runTest {
        val saved = SourceResume.authored(SourcePoint(1, 3))
        val source = saved.locator.toEpubJumpLocator(4, saved.cfi)
        link.copy(epubOrigin = source).enterEpubSearch(8L, 5, null,
            { error("legacy migration") }, { _, _ -> error("premature consumption") }) { error("no paginator") }
    }

    @Test fun successfulClaimSeedsReturnAndLeavesTheQueryInTheReaderScope() = runTest {
        val gate = CompletableDeferred<Unit>()
        val queries = mutableListOf<String>()
        val session = EpubSearchSession(this) { query ->
            gate.await()
            queries.add(query)
            emptyList()
        }
        session.pendingRestore = mapOf("book" to "book", "query" to "old")
        val destination = ReaderLocator(chapterIndex = 6)
        var entered = false
        val effect = launch(start = CoroutineStart.UNDISPATCHED) {
            link.enterEpubSearch(8L, 6, null, { it.copy(charOffset = 9) }, { _, _ ->
                coroutineContext[kotlinx.coroutines.Job]?.cancel()
                true
            }) { back ->
                assertEquals(EpubLibraryReturn(6, Locator(1, 2, 9).toEpubJumpLocator(4)), back)
                session.openLibrarySearch(link, destination, null)
                entered = true
            }
        }
        effect.join()
        assertTrue(entered)
        assertTrue(effect.isCancelled)
        assertNull(session.pendingRestore)
        assertEquals(destination, session.origin)
        assertFalse(session.autoFocus)
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("record"), queries)
    }
}
