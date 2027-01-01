package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.text.AnnotatedString
import io.github.fpqc.doxa.paginatedreader.ParagraphBlock
import io.github.fpqc.doxa.paginatedreader.BookmarkPageStarts
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.ReadingSpreads
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubBookmarkIndexTest {
    private val point = Locator(1, 3, 7)
    private val mark = EpubBookmarkPage(1, "One", 13, 10, 5, emptyList()).vertical(point, "one")
    private val starts = BookmarkPageStarts().apply { publish(intArrayOf(0, 10, 15)) }
    private val spreads = ReadingSpreads()

    @Test fun renameDuringResolutionKeepsTheLiveLabelAndEitherPageCanRemoveTheSpread() = runTest {
        val session = AnnotationSession(AnnotationRecords(bookmarks = setOf(mark)), AnnotationWrites(this)) { _, _ -> }
        session.attach(null)
        val index = EpubBookmarkIndex(session, starts, spreads)
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Int>()
        val job = launch {
            index.resolve({ error("has locator") }) { entered.complete(Unit); gate.await() }
        }
        entered.await()
        index.rename(mark, "Live")
        gate.complete(3)
        job.join()
        assertEquals("Live", index.onSpread(6, 20, true)?.label)
        assertNull(index.onSpread(6, 20, false))
        assertEquals(listOf(13), index.recent(3, null, 20, true))
        index.toggleSpread(6, 20, true) { error("already bookmarked") }
        assertEquals(emptySet<Bookmark>(), session.bookmarks)
        assertNull(index.onSpread(6, 20, true))
    }

    @Test fun deletionExpiresThePendingLookupEvenIfTheSameItemIsRestored() = runTest {
        val session = AnnotationSession(AnnotationRecords(bookmarks = setOf(mark)), AnnotationWrites(this)) { _, _ -> }
        session.attach(null)
        val index = EpubBookmarkIndex(session, starts, spreads)
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Int>()
        val job = launch {
            index.resolve({ error("has locator") }) { entered.complete(Unit); gate.await() }
        }
        entered.await()
        index.delete(mark)
        session.bookmarks = setOf(mark)
        index.resolve({ error("has locator") }) { 4 }
        gate.complete(3)
        job.join()
        assertEquals(listOf(14), index.recent(3, null, 20, false))
    }

    @Test fun oldLayoutCannotChangeNewIndexAndPrefixCorrectionsMoveBothMarkers() = runTest {
        val session = AnnotationSession(AnnotationRecords(bookmarks = setOf(mark)), AnnotationWrites(this)) { _, _ -> }
        session.attach(null)
        val old = EpubBookmarkIndex(session, starts, spreads)
        val gate = CompletableDeferred<Int>()
        val job = launch { old.resolve({ error("has locator") }) { gate.await() } }
        val current = EpubBookmarkIndex(session, starts, spreads)
        current.resolve({ error("has locator") }) { 2 }
        gate.complete(3)
        job.join()
        assertEquals(mark, current.onSpread(12, 20, false))
        starts.publish(intArrayOf(0, 12, 15))
        assertNull(current.onSpread(12, 20, false))
        assertEquals(mark, current.onSpread(14, 20, false))
        assertEquals(listOf(14), current.recent(3, null, 20, false))
        assertEquals(mark, current.atViewport(null, point, 0))
    }

    @Test fun bookmarkFromRibbonIsImmediatelyRemovableFromVerticalOrDrawer() = runTest {
        val session = AnnotationSession(AnnotationRecords(), AnnotationWrites(this)) { _, _ -> }
        val index = EpubBookmarkIndex(session, starts, spreads)
        val blocks = listOf(ParagraphBlock(AnnotatedString("First"), blockIndex = 3, cfi = "first"))
        index.toggleSpread(0, 5, true) { page ->
            assertEquals(0, page)
            EpubBookmarkPage(0, "Opening", page, 0, 5, blocks)
        }
        val first = index.atViewport(null, Locator(0, 3, 0), 0)!!
        assertEquals(listOf(0), index.recent(3, null, 5, true))
        index.delete(first)
        assertNull(index.onSpread(0, 5, true))
        index.addVertical(Locator(0, 3, 7), EpubBookmarkPage(0, "End", 4, 0, 5, blocks)) { "last" }
        assertEquals("last", index.onSpread(2, 5, true)?.cfi)
        assertNull(index.onSpread(1, 5, true))
    }
}
