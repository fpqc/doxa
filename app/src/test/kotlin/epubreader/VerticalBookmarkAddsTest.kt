package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.text.AnnotatedString
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.ParagraphBlock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart.UNDISPATCHED
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VerticalBookmarkAddsTest {
    private fun page(chapter: Int, index: Int) = EpubBookmarkPage(
        chapter, "Chapter $chapter", index, chapter * 10, 10,
        listOf(ParagraphBlock(AnnotatedString("Page $index"), blockIndex = 1, cfi = "source"))
    )

    @Test fun delayedTapKeepsItsPageAndMergesWithLaterAddRenameAndRemoval() = runTest {
        val queue = AnnotationWrites(this)
        var saved = emptySet<Bookmark>()
        val session = AnnotationSession(AnnotationRecords(), queue) { _, next -> saved = next.bookmarks }
        val adds = VerticalBookmarkAdds(session)
        val keep = adds.add(Locator(0, 1, 0), page(0, 1)) { "keep" }!!
        adds.add(Locator(0, 1, 14), page(0, 2)) { "delete" }
        val gate = CompletableDeferred<String>()
        val first = Locator(1, 1, 50)
        var visible = page(1, 13)
        val pending = async(start = UNDISPATCHED) { adds.add(first, visible) { gate.await() } }
        assertNull(adds.add(first, visible) { error("duplicate lookup") })
        session.bookmarks = setOf(keep.copy(label = "Renamed"))
        session.capture()
        visible = page(2, 24)
        adds.add(Locator(2, 1, 17), visible) { "later" }
        gate.complete("first")
        val mark = pending.await()!!
        queue.drain()
        assertEquals("Chapter 1", mark.chapterTitle)
        assertEquals("Page 13", mark.snippet)
        assertEquals(4, mark.pageInChapter)
        assertEquals(first.toEpubJumpLocator(cfiOverride = "first"), mark.locator)
        assertEquals(setOf("keep", "later", "first"), saved.map { it.cfi }.toSet())
        assertEquals("Renamed", saved.single { it.cfi == "keep" }.label)
        // Rename assigns a fresh event ID to the stored record. The item ID stays stable.
        assertEquals(saved.associate { it.locationKey to it.label }, session.bookmarks.associate { it.locationKey to it.label })
    }

    @Test fun restoredLocatorWinsBeforeTheLookupCompletes() = runTest {
        val session = AnnotationSession(AnnotationRecords(), AnnotationWrites(this)) { _, _ -> error("unexpected save") }
        val adds = VerticalBookmarkAdds(session)
        val point = Locator(1, 1, 4)
        val tapped = page(1, 11)
        val gate = CompletableDeferred<String>()
        val pending = async(start = UNDISPATCHED) { adds.add(point, tapped) { gate.await() } }
        val restored = tapped.vertical(point, null)
        session.attach(null, AnnotationRecords(bookmarks = setOf(restored)))
        gate.complete("other")
        assertNull(pending.await())
        assertEquals(setOf(restored), session.bookmarks)
    }

    @Test fun canceledResolverCannotPublishEvenIfItReturnsNormallyAndCanBeRetried() = runTest {
        val session = AnnotationSession(AnnotationRecords(), AnnotationWrites(this)) { _, _ -> }
        val adds = VerticalBookmarkAdds(session)
        val locator = Locator(0, 1, 0)
        val tapped = page(0, 1)
        val pending = async(start = UNDISPATCHED) { adds.add(locator, tapped) { cancel(); "stale" } }
        pending.join()
        assertTrue(pending.isCancelled)
        assertTrue(session.bookmarks.isEmpty())
        adds.add(locator, tapped) { "retry" }
        assertEquals("retry", session.bookmarks.single().cfi)
    }
}
