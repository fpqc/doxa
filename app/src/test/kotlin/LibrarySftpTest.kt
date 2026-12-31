package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v4.ProfileProvider
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Test

class LibrarySftpTest : CloudTextFixture() {
    @Test fun interruptedReadingGetsOneRefreshWithoutReplayingWrites() {
        for (trigger in listOf(LibraryAction.READING, LibraryAction.REFRESH)) {
            assertTrue(trigger.canReconnect(savedKey = true, busy = false))
            assertFalse(trigger.canReconnect(savedKey = false, busy = false))
            assertFalse(trigger.canReconnect(savedKey = true, busy = true))
        }
        assertFalse(LibraryAction.AFTER_LOGIN.canReconnect(savedKey = true, busy = false))
        assertFalse(LibraryAction.OTHER.canReconnect(savedKey = true, busy = false))
    }

    @Test fun permissionChangeReconnectsEvenAfterAnInterruptedWriteButNeverLoops() {
        for (trigger in LibraryAction.entries) {
            val recovery = trigger.onAccessChange()
            assertEquals(trigger != LibraryAction.AFTER_LOGIN, recovery.canReconnect(savedKey = true, busy = false))
            assertFalse(recovery.canReconnect(savedKey = false, busy = false))
            assertFalse(recovery.canReconnect(savedKey = true, busy = true))
        }
    }

    @Test fun connectionChangeDiscardsQueuedReadingAndRefreshRequests() {
        fun session() = java.lang.reflect.Proxy.newProxyInstance(
            ProfileProvider::class.java.classLoader, arrayOf(ProfileProvider::class.java)
        ) { _, _, _ -> error("No I/O during an identity check") } as ProfileProvider
        val first = session()
        val second = session()
        for (trigger in listOf(LibraryAction.READING, LibraryAction.REFRESH, LibraryAction.AFTER_LOGIN)) {
            assertFalse(trigger.acceptsSession(first, second))
            assertFalse(trigger.acceptsSession(first, null))
            assertFalse(trigger.acceptsSession(null, null))
            assertTrue(trigger.acceptsSession(second, second))
        }
    }

    private val remote = RemoteBook("a".repeat(64), "book.epub", "Title", "Author", "EPUB", 27)
    private val local = RecentFileItem("original", "file:///books/read.epub", FileType.EPUB, "Mine", 100L,
        progressPercentage = 0.7f)
    private val catalog = SftpCatalog(books = mapOf(remote.id to remote))

    @Test fun missingOriginalsAndLegacyMetadataAreStillVisibleWithoutACatalog() {
        val missing = local.copy(isAvailable = false, fileSize = 10)
        val legacy = local.copy(bookId = "legacy", isAvailable = false, uriString = null)
        val rows = listOf(missing, legacy)
        assertEquals(rows, SftpCatalog().merge(rows))
    }

    @Test fun remoteCatalogIsBrowsableBeforeDownloading() {
        val book = catalog.merge(emptyList()).single()
        assertFalse(book.isAvailable)
        assertNull(book.uriString)
        assertEquals("Author", book.author)
        assertTrue(CollectionOptions(storage = LibraryTransfer.DOWNLOAD).matches(book))
        assertFalse(CollectionOptions(storage = LibraryTransfer.UPLOAD).matches(book))
    }

    @Test fun changedContentRetainsRowIdentityButRequiresNewVerification() {
        val replacement = remote.copy(id = "b".repeat(64))
        val updated = catalog.copy(books = mapOf(remote.id to replacement), verified = mapOf(remote.id to remote.id))
        assertEquals(remote.id, updated.merge(emptyList()).single().bookId)
        assertTrue(updated.downloadedIds().isEmpty())
        assertEquals(setOf(remote.id), updated.copy(verified = mapOf(remote.id to replacement.id)).downloadedIds())
    }

    @Test fun matchingImportAndDownloadedGenerationKeepIndependentRowsWithoutOfferingAnotherUpload() {
        val imported = local.copy(bookId = remote.id, fileSize = remote.size)
        val download = imported.copy(bookId = "cloud-profile-generation", progressPercentage = 0f)
        val cloud = SftpCatalog(books = mapOf(download.bookId to remote), verified = mapOf(download.bookId to remote.id))
        assertEquals(listOf(imported, download), cloud.merge(listOf(imported, download)))
        assertTrue(cloud.separateImport(imported))
        assertFalse(cloud.separateImport(download))
        assertFalse(cloud.separateImport(imported.copy(fileSize = 28)))
        assertFalse(cloud.separateImport(imported.copy(bookId = "b".repeat(64))))
        assertFalse(cloud.copy(verified = emptyMap()).separateImport(imported))
        assertEquals(setOf(download.bookId), cloud.downloadedIds())
    }

    @Test fun existingIdsKeepLocalReadingStateAndRequireVerification() {
        val matching = local.copy(bookId = remote.id)
        assertSame(matching, catalog.merge(listOf(matching)).single())
        assertTrue(catalog.downloadedIds().isEmpty())
        val restored = catalog.copy(verified = mapOf(local.bookId to remote.id))
        assertSame(local, restored.merge(listOf(local)).single())
        val filter = CollectionOptions(storage = LibraryTransfer.DOWNLOADED, downloadedBookIds = restored.downloadedIds())
        assertTrue(filter.matches(local))
        assertFalse(filter.matches(local.copy(bookId = "unrelated")))
        assertTrue(filter.clear().matches(local.copy(bookId = "unrelated")))
        assertTrue(restored.copy(books = emptyMap()).downloadedIds().isEmpty())
        assertEquals(remote.id, restored.merge(emptyList()).single().bookId)
    }
}
