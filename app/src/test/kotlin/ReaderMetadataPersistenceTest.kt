package io.github.fpqc.doxa

import android.net.Uri
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReaderMetadataPersistenceTest {
    @Test fun onlyExplicitEditsCanClearSavedBookmarks() = runTest {
        val uri = Uri.parse("content://books/original")
        val original = RecentFileItem("original", uri.toString(), FileType.PDF, "book.pdf", 1L)
        val store = mockk<AndroidBookStore>()
        coEvery { store.getFileByUri(uri.toString()) } returns original
        coEvery { store.getFileByBookId("original") } returns original.copy(bookmarksJson = "[1]")
        coEvery { store.updateBookmarks("original", "[]") } returns Unit
        val scheduled = mutableListOf<String>()
        val bookmarks = ReaderBookmarkPersistence(this, store, ReaderStateWrites(this)) { id, _ ->
            scheduled.add(id)
        }
        bookmarks.save(" original ", "[]", null, wipeProtection = true)
        testScheduler.runCurrent()
        coVerify(exactly = 0) { store.updateBookmarks(any(), any()) }
        assertTrue(scheduled.isEmpty())
        bookmarks.save("", "[]", uri, wipeProtection = false)
        testScheduler.runCurrent()
        coVerify(exactly = 1) { store.updateBookmarks("original", "[]") }
        assertEquals(listOf("original"), scheduled)
    }

    @Test fun intervalBatchesRepeatedChangesAndSkipsClosedBooks() = runTest {
        val sent = mutableListOf<String>()
        val dirty = mutableListOf<String>()
        val batch = ReaderMetadataFlushes(this, { dirty.add(it) }) { id, reason -> sent.add("$id/$reason") }
        batch.schedule("one", "bookmarks")
        batch.schedule("two", "highlights")
        batch.remove("two")
        testScheduler.advanceTimeBy(CLOUD_READING_POSITION_FLUSH_INTERVAL_MILLIS / 2)
        batch.schedule("one", "position")
        assertEquals(listOf("one", "two", "one"), dirty)
        testScheduler.advanceTimeBy(CLOUD_READING_POSITION_FLUSH_INTERVAL_MILLIS / 2)
        assertTrue(sent.isEmpty())
        testScheduler.runCurrent()
        assertEquals(listOf("one/interval"), sent)
    }

    @Test fun overlappingFlushLeavesNewEditsAndRetriesForTheNextBatch() = runTest {
        val release = CompletableDeferred<Unit>()
        val sent = mutableListOf<String>()
        val batch = ReaderMetadataFlushes(this, {}) { id, reason ->
            sent.add("$id/$reason")
            release.await()
        }
        batch.schedule("one", "position")
        val first = launch { batch.flush("background") }
        testScheduler.runCurrent()
        batch.schedule("one", "bookmarks")
        batch.retry("two")
        batch.flush("overlap")
        assertEquals(listOf("one/background"), sent)
        release.complete(Unit)
        first.join()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("one/interval", "two/interval"), sent.drop(1).sorted())
    }
}
