package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.ui.text.AnnotatedString
import io.github.fpqc.doxa.paginatedreader.ParagraphBlock
import io.github.fpqc.doxa.paginatedreader.BookmarkPageStarts
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.NativeVerticalLocation
import io.github.fpqc.doxa.paginatedreader.NativeVerticalVisibleTextRange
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

    @Test fun lateVerticalTapUsesTheLivePageBeforeTheNextComposition() = runTest {
        val session = AnnotationSession(AnnotationRecords(bookmarks = setOf(mark)), AnnotationWrites(this)) { _, _ -> }
        session.attach(null)
        val index = EpubBookmarkIndex(session, starts, spreads)
        index.resolve({ error("has locator") }) { 3 }
        val page = mutableStateOf(13)
        val marked = index.verticalMark(mutableStateOf(null), page) { null }
        val click: () -> Unit = { marked.value?.let(index::delete) }
        assertEquals(mark, marked.value)
        page.value = 14
        click()
        assertEquals(setOf(mark), index.bookmarks)
        page.value = 13
        click()
        assertNull(marked.value)
    }

    @Test fun emptyIndexSkipsLookupAndOnlyChangingTheVisibleBookmarkInvalidatesControls() = runTest {
        val session = AnnotationSession(AnnotationRecords(), AnnotationWrites(this)) { _, _ -> }
        val index = EpubBookmarkIndex(session, starts, spreads)
        val page = mutableStateOf(0)
        val location = mutableStateOf<NativeVerticalLocation?>(null)
        var lookups = 0
        val marked = index.verticalMark(location, page) { lookups++; null }
        val observer = SnapshotStateObserver { it() }
        var invalid = false
        val invalidate: (String) -> Unit = { invalid = true }
        fun observe() {
            invalid = false
            observer.observeReads("controls", invalidate) { marked.value }
        }
        Snapshot.sendApplyNotifications()
        observer.start()
        try {
            observe()
            page.value = 1
            Snapshot.sendApplyNotifications()
            assertEquals(false, invalid)
            assertEquals(0, lookups)
            session.bookmarks = setOf(mark)
            index.resolve({ error("has locator") }) { 3 }
            val here = NativeVerticalLocation(
                null, 1, 2f, 1, 15, 2, 0, 500, false, false,
                listOf(NativeVerticalVisibleTextRange(1, 3, 0, 100)),
            )
            location.value = here
            Snapshot.sendApplyNotifications()
            assertEquals(true, invalid)
            assertEquals(mark, marked.value)
            observe()
            location.value = here.copy(firstVisibleItemScrollOffset = 2)
            Snapshot.sendApplyNotifications()
            assertEquals(false, invalid)
            location.value = here.copy(visibleTextRanges = emptyList())
            Snapshot.sendApplyNotifications()
            assertEquals(true, invalid)
            assertNull(marked.value)
        } finally {
            observer.stop()
            observer.clear()
        }
    }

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
