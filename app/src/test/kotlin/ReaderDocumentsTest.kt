package io.github.fpqc.doxa

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import io.github.fpqc.doxa.data.AndroidBookStore
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchHit
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderDocumentsTest {
    private val context = mockk<Context>()
    private val prefs = mockk<SharedPreferences>()
    private val store = mockk<AndroidBookStore>()
    private val graph = mockk<AndroidAppGraph> { every { bookStore } returns store }
    private val intake = mockk<LibraryIntake>()
    private val state = MutableStateFlow(ReaderScreenState())
    private val uri = mockk<Uri>()
    private val row = RecentFileItem("id", null, FileType.PDF, "PDF", 1L)

    private fun TestScope.documents() = ReaderDocuments(context, prefs, graph, intake, this, state)

    @Test fun explicitTapBeatsSuspendedRestoreEvenWhenRestoreRowVanished() = runTest {
        val reader = documents()
        val restore = CompletableDeferred<RecentFileItem?>()
        every { prefs.getString("last_open_book_id", null) } returns "previous"
        every { prefs.getString("last_open_file_type", null) } returns "PDF"
        coEvery { store.getFileForReading("previous") } coAnswers { restore.await() }
        reader.restore { check(!restore.isCompleted); emptyList() }
        runCurrent()
        coVerify { store.getFileForReading("previous") }
        val tap = reader.pending.begin()
        restore.complete(null)
        runCurrent()
        assertTrue(tap.isCurrent())
        verify(exactly = 0) { prefs.edit() }
    }

    @Test fun restorePreservesReplacementWithSameIdAndRenewsTheSavedSession() = runTest {
        val reader = documents()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        val replacement = row.copy(uriString = "file:///replacement.pdf")
        every { prefs.getString("last_open_book_id", null) } returns "id"
        every { prefs.getString("last_open_file_type", null) } returns "PDF"
        every { prefs.edit() } returns editor
        coEvery { store.getFileForReading("id") } returns replacement
        mockkStatic(RecentFileItem::getUri) {
            every { replacement.getUri() } returns uri
            reader.restore { listOf(PendingExternalFileRemoval("id", "file:///old.pdf")) }
            runCurrent()
        }
        assertSame(uri, state.value.selectedPdfUri)
        verify { editor.putString("last_open_book_id", "id") }
        verify { editor.putString("last_open_file_type", "PDF") }
        verify(exactly = 0) { editor.remove(any()) }
    }

    @Test fun lastHitWinsWhenTwoSearchResultsOpenSameUri() = runTest {
        val reader = documents()
        val first = CompletableDeferred<RecentFileItem?>()
        val second = CompletableDeferred<RecentFileItem?>()
        coEvery { store.getFileByBookId("id") } coAnswers { first.await() } coAndThen { second.await() }
        fun target(page: Int): ReaderOpenTarget {
            val hit = SharedGlobalSearchHit("id", 0, ReaderLocator(chapterIndex = page), "word", score = 1.0)
            return ReaderOpenTarget(uri, "id", FileType.PDF, initialPageOverride = page,
                isInitialPageExplicit = true, persistToLibrary = false,
                librarySearchDeepLink = SharedLibrarySearchDeepLink("id", "word", hit))
        }
        val older = target(2)
        val newer = target(7)
        reader.open(older)
        runCurrent()
        val losingId = state.value.readerOpenId
        reader.open(newer)
        runCurrent()
        second.complete(row.copy(bookmarksJson = "winner"))
        runCurrent()
        val winner = state.value
        assertTrue(winner.readerOpenId > losingId)
        assertSame(newer.librarySearchDeepLink, winner.librarySearchDeepLink)
        assertSame(uri, winner.selectedPdfUri)
        assertEquals(7, winner.initialPageInBook)
        assertEquals("winner", winner.initialBookmarksJson)
        first.complete(row.copy(bookmarksJson = "loser"))
        runCurrent()
        assertSame(winner, state.value)
        verify { listOf(prefs, intake) wasNot Called }
    }

    @Test fun closeDuringRowReadCannotReopenOrSaveTheTab() = runTest {
        val reader = documents()
        val first = CompletableDeferred<RecentFileItem?>()
        coEvery { store.getFileByBookId("id") } coAnswers { first.await() }
        reader.open(ReaderOpenTarget(uri, "id", FileType.PDF))
        runCurrent()
        reader.close(temporary = true)
        val closed = state.value
        first.complete(row)
        runCurrent()
        assertSame(closed, state.value)
        assertNull(state.value.selectedBookId)
        verify { listOf(prefs, intake) wasNot Called }
    }

    @Test fun laterSearchLookupBeatsSeamlessSwitchStillReadingRow() = runTest {
        val reader = documents()
        val first = CompletableDeferred<RecentFileItem?>()
        coEvery { store.getFileByBookId("id") } coAnswers { first.await() }
        reader.switchToFileSeamlessly(row, null)
        runCurrent()
        val search = reader.pending.begin()
        first.complete(row)
        runCurrent()
        assertTrue(search.isCurrent())
        assertNull(state.value.errorMessage)
        assertFalse(state.value.isLoading)
        verify { listOf(prefs, intake) wasNot Called }
    }
}
