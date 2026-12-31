package io.github.fpqc.doxa

import android.net.Uri
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.paginatedreader.Locator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReaderPositionPersistenceTest {
    private val uri = Uri.parse("content://books/test")
    private val row = RecentFileItem("test", uri.toString(), FileType.PDF, "test.pdf", 1L)
    private val store = mockk<AndroidBookStore>()

    @Test fun pdfWaitsForTheWriteAndRejectsReplacedFiles() = runTest {
        val release = CompletableDeferred<Unit>()
        val notified = mutableListOf<String>()
        val persistence = ReaderPositionPersistence(store, ReaderStateWrites(this), { error("EPUB only") }) {
                id, _ -> notified.add(id)
        }
        coEvery { store.getFileByBookId("test") } returns row
        coEvery { store.updatePdfReadingPosition("test", 3, 100f) } coAnswers {
            release.await()
            true
        }
        val save = async { persistence.savePdfReadingPosition("test", uri, 3, 4, 101f) }
        testScheduler.runCurrent()
        assertFalse(save.isCompleted)
        assertTrue(notified.isEmpty())
        release.complete(Unit)
        save.await()
        persistence.savePdfReadingPosition("test", Uri.parse("content://books/other"), 1, 4, 25f)
        assertEquals(listOf("test"), notified)
        coVerify(exactly = 1) { store.updatePdfReadingPosition(any(), any(), any()) }
    }

    @Test fun managedReflowStoresConvertedLocatorAndSchedulesItsParent() = runTest {
        val writes = ReaderStateWrites(this)
        val notified = mutableListOf<String>()
        val persistence = ReaderPositionPersistence(store, writes, {
            assertEquals(uri, it)
            row.copy(bookId = "test_reflow")
        }) { id, _ -> notified.add(id) }
        val point = Locator(2, 6, 9)
        coEvery { store.getBookIdByUri(uri.toString()) } returns null
        coEvery { store.updateEpubReadingPosition("test_reflow", point, "cfi", 42f) } returns true
        persistence.saveEpubReadingPosition(uri, Locator(1, 2, 3), "cfi", 42f, { point })
        writes.awaitBook(uri.toString(), null)
        coVerify(exactly = 1) { store.updateEpubReadingPosition("test_reflow", point, "cfi", 42f) }
        assertEquals(listOf("test", "test_reflow"), notified)
    }
}
