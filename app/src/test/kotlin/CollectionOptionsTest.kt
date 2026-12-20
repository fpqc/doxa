package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Test

class CollectionOptionsTest {
    @Test fun intersectionAndResetPreserveOrderingAndView() {
        val book = RecentFileItem("a", null, FileType.EPUB, "One", 1, author = " Ana ", progressPercentage = 22f)
        val options = CollectionOptions(
            LibraryFilters(fileTypes = setOf(FileType.EPUB), readStatus = ReadStatusFilter.IN_PROGRESS),
            setOf("Ana"), SortOrder.AUTHOR_ASC, LibraryLayout.GRID,
        )
        assertTrue(options.matches(book))
        assertFalse(options.matches(book.copy(author = "Jan")))
        assertFalse(options.matches(book.copy(type = FileType.PDF)))
        assertFalse(options.matches(book.copy(progressPercentage = 100f)))
        assertEquals(CollectionOptions(sort = SortOrder.AUTHOR_ASC, layout = LibraryLayout.GRID), options.clear())
    }
}
