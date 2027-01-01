package io.github.fpqc.doxa

import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.pdf.AnnotationType
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.VirtualPage
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PdfPageEditTest {
    private val pages = listOf(VirtualPage.PdfPage(0), VirtualPage.PdfPage(5))
    private val blank = VirtualPage.BlankPage("manual", 612, 792, wasManuallyAdded = true)
    private val bookmark = """[{"pageIndex":1,"title":"Keep","totalPages":2}]"""

    @Test
    fun liveBookmarksAndInkFollowThePdfPageWithoutReadingTheStoredRow() {
        val ink = PdfAnnotation(
            AnnotationType.INK, pageIndex = 1, points = emptyList(), color = Color.Black,
            strokeWidth = 1f, id = "ink", identity = null,
        )
        var reads = 0
        val saved = mutableListOf<List<VirtualPage>>()
        val inserted = PdfPageEdit.Insert(-2, blank).applyTo(
            pages, mapOf(1 to listOf(ink)), bookmark, { reads++; null }, saved::add,
        )
        assertEquals(listOf(blank) + pages, inserted.layout)
        assertEquals(ink.copy(pageIndex = 2), inserted.annotations.getValue(2).single())
        assertEquals(2, JSONArray(inserted.bookmarksJson).getJSONObject(0).getInt("pageIndex"))

        val removed = PdfPageEdit.Remove(0).applyTo(
            inserted.layout, inserted.annotations, inserted.bookmarksJson, { reads++; null }, saved::add,
        )
        assertEquals(0, reads)
        assertEquals(listOf(inserted.layout, pages), saved)
        assertEquals(ink, removed.annotations.getValue(1).single())
        val restored = JSONArray(removed.bookmarksJson).getJSONObject(0)
        assertEquals(1, restored.getInt("pageIndex"))
        assertEquals(2, restored.getInt("totalPages"))
    }

    @Test
    fun emptySnapshotReadsOnceBeforeSavingAndClampsTheInsertionToTheEnd() = runTest {
        val steps = mutableListOf<String>()
        val result = PdfPageEdit.Insert(Int.MAX_VALUE, blank).applyTo(
            pages, emptyMap(), " [ ] ",
            persistedBookmarks = { yield(); steps.add("read"); bookmark },
            saveLayout = { yield(); steps.add("save"); assertEquals(pages + blank, it) },
        )
        assertEquals(listOf("read", "save"), steps)
        assertEquals(3, JSONArray(result.bookmarksJson).getJSONObject(0).getInt("totalPages"))
    }

    @Test
    fun invalidRemovalPreservesTheOriginalSnapshotAndDoesNoIo() {
        var reads = 0
        val result = PdfPageEdit.Remove(pages.size).applyTo(
            pages, emptyMap(), "", { reads++; null }, { error("unexpected write") },
        )
        assertEquals(0, reads)
        assertSame(pages, result.layout)
        assertEquals("", result.bookmarksJson)
    }
}
