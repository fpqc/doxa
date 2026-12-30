package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Test

class AddAgainTest {
    private val fresh = RecentFileItem("book", "file:///test", FileType.EPUB, "Test", 0L)

    @Test fun pristineImportsCanUseTheExistingRow() {
        assertTrue(fresh.canBindFreshGeneration())
        assertTrue(fresh.copy(bookmarksJson = "[]", highlightsJson = " ").canBindFreshGeneration())
    }

    @Test fun neverAttachRetainedReadingHistoryToTheNewGeneration() {
        for (row in listOf(
            fresh.copy(lastPage = 0), fresh.copy(lastPositionCfi = "anchor"),
            fresh.copy(readingPositionModifiedTimestamp = 2L), fresh.copy(progressPercentage = .5f),
            fresh.copy(bookmarksJson = "[{}]"), fresh.copy(highlightsJson = "unreadable"),
            fresh.copy(isAvailable = false), fresh.copy(isDeleted = true),
        )) assertFalse(row.canBindFreshGeneration())
    }
}
