package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.toBookMetadata
import org.junit.Assert.*
import org.junit.Test

class ReadingPositionMergeTest {
    private val local = RecentFileItem("book", "content://local", FileType.EPUB, "Book", 0L,
        fileSize = 64L, readingPositionModifiedTimestamp = 30L, lastPage = 3, lastChapterIndex = 2,
        locatorBlockIndex = 7, locatorCharOffset = 19, lastPositionCfi = "cfi", progressPercentage = 12f)
    private val stale = local.copy(uriString = null, fileSize = 0, lastPage = 1, lastChapterIndex = 0,
        readingPositionModifiedTimestamp = 20L, locatorBlockIndex = null, locatorCharOffset = null,
        lastPositionCfi = null, progressPercentage = 0f, isAvailable = false)

    @Test fun refreshOnlyFromSameBookWithNewerState() {
        assertSame(local, local.withFreshLocalReadingPositionForCloudUpload(stale))
        assertSame(stale, stale.withFreshLocalReadingPositionForCloudUpload(local.copy(bookId = "other")))
        assertEquals(local, stale.withFreshLocalReadingPositionForCloudUpload(local))
    }

    @Test fun positionAndLocalStorageCanWinIndependently() {
        val stored = stale.withLocalStorageForCloudMetadata(local)
        assertEquals(stale.copy(uriString = local.uriString, fileSize = 64, isAvailable = true), stored)
        assertEquals(local, stored.withLocalReadingPosition(local))
        assertEquals(local, stored.withCloudReadingPosition(local.toBookMetadata()))
    }
}
