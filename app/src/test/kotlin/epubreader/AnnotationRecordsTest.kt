package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.HighlightColor
import io.github.fpqc.doxa.shared.ReaderLocator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AnnotationRecordsTest {
    private val address = ReaderLocator(chapterIndex = 0, cfi = "doxa-source-v1:range:0:0",
        startOffset = 10, endOffset = 14)
    private fun mark(id: String) = UserHighlight(id, id, "Same", HighlightColor.YELLOW, 0, locator = address)
    private fun pin(index: Int) = Bookmark("same", "Title", snippet = "Same", pageInChapter = null,
        totalPagesInChapter = null, chapterIndex = index)
    private val all = AnnotationRecords(listOf(mark("hidden"), mark("shown")), setOf(pin(0), pin(1)))
    private val shown = AnnotationRecords(listOf(mark("shown").copy(locator = ReaderLocator())), setOf(pin(1)))

    @Test fun deletingLastVisibleRecordsKeepsHiddenSiblings() = runBlocking {
        val remaining = all.edited(shown, AnnotationRecords(), null)
        assertEquals(listOf(mark("hidden")), remaining.highlights)
        assertEquals(setOf(pin(0)), remaining.bookmarks)
        assertEquals(AnnotationRecords(), remaining.edited(remaining, AnnotationRecords(), null))
    }

    @Test fun editsKeepUnprojectedExtentAndScopeBookmarkNamesToTheirFile() = runBlocking {
        val after = AnnotationRecords(listOf(shown.highlights.single().copy(note = "edited", color = HighlightColor.RED)),
            setOf(pin(1).copy(label = "renamed")))
        val result = all.edited(shown, after, null)
        assertEquals(mark("shown").copy(note = "edited", color = HighlightColor.RED), result.highlights.last())
        assertEquals(setOf(pin(0), pin(1).copy(label = "renamed")), result.bookmarks)
        assertEquals(all, all.edited(shown, shown, null))
    }

    @Test fun noLayoutDoesNotLeakHiddenQuoteIntoFallbackMatching() = runBlocking {
        val empty = all.copy(bookmarks = emptySet()).project(null)
        assertEquals(AnnotationRecords(), empty)
        assertEquals(all, all.edited(empty, empty, null))
    }
}
