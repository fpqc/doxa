package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.AppTabGroup
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchBookResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LibraryProjectionKeysTest {
    private val a = RecentFileItem("a", "content://a", FileType.EPUB, "a.epub", 1L)
    private val b = a.copy(bookId = "b", uriString = "content://b", displayName = "b.epub")
    private val projector = LibraryStateProjector()

    private fun project(state: ReaderScreenState, books: List<RecentFileItem> = listOf(a, b)): ReaderScreenState {
        val input = LibraryProjectionInput(state, books, emptyList(), emptyList(), emptyList(), emptyList())
        val expected = LibraryStateProjector().project(input)
        val actual = projector.project(input)
        assertEquals(expected, actual)
        assertEquals(expected.contextualActionItems.toList(), actual.contextualActionItems.toList())
        return actual
    }

    @Test
    fun `content scores stay live when only the result order changes and the catalog is reused`() {
        fun hit(id: String, score: Double) = SharedGlobalSearchBookResult(id, score, 1, emptyList())
        fun visible(result: ReaderScreenState) = filterUnifiedLibraryBooks(
            result.rawLibraryFiles, UnifiedLibraryFilter.ALL, "inside",
            result.libraryState.searchInsideFiles, result.libraryState.contentSearchResults,
        ).map { it.bookId }

        val query = LibraryState(
            searchQuery = "inside", searchInsideFiles = true,
            contentSearchResults = listOf(hit("a", 1.0), hit("b", 2.0)),
        )
        val first = project(ReaderScreenState(libraryState = query))
        assertEquals(listOf("b", "a"), visible(first))
        val changed = project(ReaderScreenState(libraryState = query.copy(
            contentSearchResults = listOf(hit("a", 3.0), hit("b", 2.0)),
        )))
        assertSame(first.rawLibraryFiles, changed.rawLibraryFiles)
        assertEquals(listOf("a", "b"), visible(changed))
        val subset = query.copy(contentSearchResults = listOf(hit("b", 1.0)))
        assertEquals(listOf("b"), visible(project(ReaderScreenState(libraryState = subset))))
        val off = subset.copy(searchInsideFiles = false)
        assertEquals(emptyList<String>(), visible(project(ReaderScreenState(libraryState = off))))
    }

    @Test
    fun `both tab orders and active IDs are independent of the live reader session`() {
        val state = ReaderScreenState(tabState = AppTabState(
            fixedLayout = AppTabGroup(listOf("a", "b"), "a"),
            text = AppTabGroup(listOf("b", "a"), "b"),
        ))
        val initial = project(state)
        val reading = startReaderSession(state, "b", FileType.EPUB)
        val opened = project(reading)
        assertSame(initial.rawLibraryFiles, opened.rawLibraryFiles)
        assertEquals("b", opened.selectedBookId)
        assertEquals("a", opened.tabState.fixedLayout.activeBookId)

        val reordered = reading.copy(tabState = reading.tabState.copy(
            fixedLayout = AppTabGroup(listOf("b", "a"), "b"),
            text = AppTabGroup(listOf("a", "b"), "a"),
        ))
        val result = project(reordered)
        assertEquals(listOf("b", "a"), result.openTabs.map { it.bookId })
        assertEquals(listOf("a", "b"), result.textOpenTabs.map { it.bookId })
        val active = reordered.tabState.text.copy(activeBookId = "b")
        assertEquals("b", project(reordered.copy(tabState = reordered.tabState.copy(text = active))).activeTextTabBookId)
        project(reordered.copy(tabState = reordered.tabState.copy(isEnabled = false)))
    }

    @Test
    fun `restored selections resolve against the latest rows with the current pin order`() {
        val state = ReaderScreenState(
            contextualActionItems = linkedSetOf(b, a),
            pinState = AppPinState(libraryBookIds = setOf("b")),
        )
        project(state, listOf(a))
        val moved = b.copy(uriString = "content://moved")
        val restored = project(state, listOf(a, moved))
        assertEquals(listOf("content://moved", "content://a"), restored.contextualActionItems.map { it.uriString })
        assertEquals("b", restored.allRecentFiles.first().bookId)
        val repinned = project(state.copy(pinState = AppPinState(libraryBookIds = setOf("a"))), listOf(a, moved))
        assertEquals("a", repinned.allRecentFiles.first().bookId)
        val empty = project(ReaderScreenState(), listOf(a, moved))
        assertEquals(emptySet<String>(), empty.libraryState.selectedBookIds)
    }
}
