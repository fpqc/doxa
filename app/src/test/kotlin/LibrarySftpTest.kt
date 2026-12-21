package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.cloudlibrary.RemoteBook
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class LibrarySftpTest {
    private val remote = RemoteBook("a".repeat(64), "book.epub", "Title", "Author", "EPUB", 27)
    private val local = RecentFileItem("original", "file:///books/read.epub", FileType.EPUB, "Mine", 100L,
        progressPercentage = 0.7f)
    private val catalog = SftpCatalog(books = mapOf(remote.id to remote))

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
        assertTrue(updated.syncedIds().isEmpty())
        assertEquals(setOf(remote.id), updated.copy(verified = mapOf(remote.id to replacement.id)).syncedIds())
    }

    @Test fun existingIdsKeepLocalReadingStateAndRequireVerification() {
        val matching = local.copy(bookId = remote.id)
        assertSame(matching, catalog.merge(listOf(matching)).single())
        assertTrue(catalog.syncedIds().isEmpty())
        val verified = catalog.copy(verified = mapOf(local.bookId to remote.id))
        val restored = Json.decodeFromString<SftpCatalog>(Json.encodeToString(verified))
        assertSame(local, restored.merge(listOf(local)).single())
        val filter = CollectionOptions(storage = LibraryTransfer.SYNCED, synced = restored.syncedIds())
        assertTrue(filter.matches(local))
        assertFalse(filter.matches(local.copy(bookId = "unrelated")))
        assertTrue(filter.clear().matches(local.copy(bookId = "unrelated")))
        assertTrue(restored.copy(books = emptyMap()).syncedIds().isEmpty())
        assertEquals(remote.id, restored.merge(emptyList()).single().bookId)
    }
}
