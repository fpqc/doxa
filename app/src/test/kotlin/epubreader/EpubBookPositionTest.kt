package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubBookPositionTest {
    private val progress = EpubBookProgress(listOf(EpubChapter("1", "file", "", "", "", "", plainTextLength = 100)))
    private val page = Locator(0, 0, 2)
    private val exact = Locator(0, 1, 5)
    private val saved = mutableListOf<Triple<Locator, String?, Float>>()
    private val position = EpubBookPosition(null, null, progress) { point, cfi, percent, _ ->
        saved.add(Triple(point, cfi, percent))
    }
    private val layout = EpubLayoutSession(SourceLanding(null), null)
    private val book = mockk<BookPaginator> {
        every { layoutSources } returns null
        every { getLocatorForPage(0) } returns page
        every { findChapterIndexForPage(0) } returns 0
        every { chapterStartPageIndices } returns java.util.concurrent.ConcurrentHashMap(mapOf(0 to 0))
        every { getCharactersScrolledInChapter(0, 0) } returns 2L
    }

    @Test fun oldPagerCannotReplaceTheLiveLocatorDuringReflowOrAfterAttach() {
        position.locator.value = exact
        layout.attach(book, null, paged = true)
        position.observePage(layout, mockk<BookPaginator>(), 0)
        assertEquals(exact, position.locator.value)
        layout.leave(exact, enteringPager = true)
        layout.attach(book, exact, paged = true)
        position.observePage(layout, book, 0)
        assertEquals(exact, position.locator.value)
        assertTrue(saved.isEmpty())
    }

    @Test fun blockedAutosaveCannotOverwriteRestoreAndAFailedFlushRemainsPending() = runTest {
        layout.attach(book, null, paged = true)
        position.resolve(layout, exact, "speech") { 25 }
        layout.leave(exact, enteringPager = true)
        assertNull(layout.paginator)
        assertFalse(layout.initialized)
        layout.attach(book, exact, paged = true)
        assertFalse(position.savePage(layout, 0, true))
        position.flush(layout, page, "paused")
        assertEquals(exact, position.locator.value)
        val stale = requireNotNull(layout.landing.destination(null, page))
        val target = requireNotNull(layout.landing.destination(null, exact))
        assertFalse(layout.finishRestore(stale, page, position))
        assertFalse(layout.initialized)
        assertTrue(layout.finishRestore(target, page, position))
        assertTrue(layout.initialized)
        position.flush(layout, page, "resumed")
        position.flush(layout, page, "stop")
        assertEquals(listOf(Triple(exact, "speech", 25f), Triple(page, "speech", 2f)), saved)
        assertTrue(position.savePage(layout, 0, true))
        assertEquals(Triple(page, null, 100f), saved.last())
    }

    @Test fun delayedOffsetCannotWriteIntoAnotherSurfaceWithTheSamePaginator() = runTest {
        layout.attach(book, null, paged = true)
        val entered = CompletableDeferred<Unit>()
        val offset = CompletableDeferred<Int>()
        val stale = launch {
            position.resolve(layout, exact, "old") {
                entered.complete(Unit)
                offset.await()
            }
        }
        entered.await()
        layout.leave(page)
        layout.attach(book, page, paged = false)
        assertSame(book, layout.paginator)
        assertTrue(requireNotNull(layout.landing.destination(null, page)).complete())
        position.resolve(layout, page, "current") { 42 }
        offset.complete(55)
        stale.join()
        assertEquals(listOf(Triple(page, "current", 42f)), saved)
        assertEquals(page, position.locator.value)
    }
}
