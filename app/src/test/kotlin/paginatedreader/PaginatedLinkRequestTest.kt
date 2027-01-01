package io.github.fpqc.doxa.paginatedreader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PaginatedLinkRequestTest {
    @Test fun replacedLookupCannotNavigateOrHideTheNewOverlay() = runTest {
        val link = PaginatedLinkRequest(this, StandardTestDispatcher(testScheduler))
        val first = CompletableDeferred<Int>()
        val second = CompletableDeferred<Int>()
        val visited = mutableListOf<Int?>()
        link.start({ null }, { withContext(NonCancellable) { first.await() } }, { error(it) }, { visited.add(it) })
        runCurrent()
        assertTrue(link.resolving)
        link.start({ " " }, { second.await() }, { error(it) }, { visited.add(it) })
        first.complete(37)
        runCurrent()
        assertTrue(visited.isEmpty())
        assertTrue(link.resolving)
        second.complete(11)
        runCurrent()
        assertEquals(listOf(11), visited)
        assertFalse(link.resolving)
    }

    @Test fun reflowDropsOldPageAndLateTapsEvenThoughTheReaderScopeSurvives() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val old = PaginatedLinkRequest(this, io)
        val page = CompletableDeferred<Int>()
        val events = mutableListOf<String>()
        old.start({ null }, { withContext(NonCancellable) { page.await() } }, { error(it) }, { events.add("old") })
        runCurrent()
        assertTrue(old.resolving)
        old.dispose()
        assertFalse(old.resolving)
        old.start({ error("disposed") }, { 4 }, { error(it) }, { events.add("late") })

        val current = PaginatedLinkRequest(this, io)
        current.start({ "note" }, { error("footnote has priority") }, { events.add(it) }, { events.add("jump") })
        page.complete(44)
        runCurrent()
        assertEquals(listOf("note"), events)
        assertFalse(current.resolving)
    }

    @Test fun unresolvedTargetStillReportsFailureAndReleasesTheOverlay() = runTest {
        val link = PaginatedLinkRequest(this, StandardTestDispatcher(testScheduler))
        val results = mutableListOf<Int?>()
        link.start({ null }, { null }, { error(it) }, { results.add(it) })
        runCurrent()
        assertEquals(listOf<Int?>(null), results)
        assertFalse(link.resolving)
    }
}
