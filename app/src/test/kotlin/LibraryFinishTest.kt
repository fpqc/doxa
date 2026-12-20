package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Test

class LibraryFinishTest {
    @Test fun aManualDecisionWinsAtEitherEndWithoutChangingThePosition() {
        val book = RecentFileItem("a", null, FileType.EPUB, "First", 1, progressPercentage = 100f)
        val options = CollectionOptions(LibraryFilters(readStatus = ReadStatusFilter.COMPLETED))
        assertTrue(options.matches(book))
        assertFalse(options.copy(marks = mapOf("a" to false)).matches(book))
        assertEquals(ReadStatusFilter.IN_PROGRESS, book.readingStatus(mapOf("a" to false)))
        assertTrue(options.copy(marks = mapOf("a" to true)).matches(book.copy(progressPercentage = 4f)))
        assertEquals(100f, book.progressPercentage)
    }
}
