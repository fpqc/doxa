package io.github.fpqc.doxa

import android.net.Uri
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.AppReaderSessionAction
import io.github.fpqc.doxa.shared.reduce
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderDocumentTest {
    private val pdf = RecentFileItem(
        "pdf", "content://pdf", FileType.PDF, "test.pdf", 1L,
        lastPage = 7, bookmarksJson = "saved", highlightsJson = "highlights",
    )
    private val uri = mockk<Uri>()
    private val old = startReaderSession(ReaderScreenState(), "old", FileType.EPUB).copy(
        selectedEpubUri = mockk<Uri>(),
        selectedEpubBook = EpubBook("old.epub", "Old", "", "en", null),
        initialLocator = Locator(1, 2, 3),
        initialCfi = "old-cfi",
        initialPageInBook = 4,
        initialPageInBookIsExplicit = true,
        initialBookmarksJson = "old-bookmarks",
        initialHighlightsJson = "old-highlights",
        isOpeningFromTtsNotification = true,
        isTemporaryExternalOpen = true,
        librarySearchDeepLink = mockk<SharedLibrarySearchDeepLink>(),
        pendingAudiobookTtsPlayerTarget = pdf,
        tabState = AppTabState.ofFixedLayout(true, listOf("pdf"), "pdf"),
    )

    @Test
    fun reservationDropsTheOutgoingQueryButKeepsTheVisiblePage() {
        val reserved = old.reserveReaderOpen()
        assertEquals(old.copy(readerOpenId = old.readerOpenId + 1, librarySearchDeepLink = null), reserved)
        assertSame(old.readerSession, reserved.readerSession)
        val state = MutableStateFlow(reserved)
        state.startReaderRecovery(reserved.readerOpenId, "old", FileType.EPUB, reserved.selectedEpubUri!!)
        assertEquals(reserved.readerOpenId + 1, state.value.readerOpenId)
        assertEquals(old.initialCfi, state.value.initialCfi)
        assertEquals(old.initialBookmarksJson, state.value.initialBookmarksJson)
    }

    @Test
    fun closeAndFailureDropDocumentFieldsWithoutClearingOtherTargets() {
        val closed = old.closeDocument()
        assertEquals(old.readerOpenId + 1, closed.readerOpenId)
        val failed = old.failAndCloseDocument("old", "failed")
        assertEquals("failed", failed.errorMessage)
        assertSame(old, old.failAndCloseDocument("other", "late"))
        for (state in listOf(closed, failed)) {
            assertNull(state.selectedBookId)
            assertNull(state.selectedEpubUri)
            assertNull(state.selectedEpubBook)
            assertNull(state.initialLocator)
            assertNull(state.initialCfi)
            assertNull(state.initialBookmarksJson)
            assertNull(state.initialHighlightsJson)
            assertNull(state.initialPageInBook)
            assertFalse(state.initialPageInBookIsExplicit)
            assertFalse(state.isOpeningFromTtsNotification)
            assertFalse(state.isTemporaryExternalOpen)
            assertNull(state.librarySearchDeepLink)
            assertSame(pdf, state.pendingAudiobookTtsPlayerTarget)
            assertSame(old.tabState, state.tabState)
        }
        assertNull(old.openFixedDocument(pdf, uri).closeDocument().selectedPdfUri)
    }

    @Test
    fun directOpenPublishesOnlyTheIncomingRequest() {
        val search = mockk<SharedLibrarySearchDeepLink>()
        val state = old.beginDocument(
            "incoming", FileType.EPUB, uri, locator = Locator(2, 3, 4), cfi = "new",
            page = 15, explicit = true, fromSpeech = true, search = search,
        )
        assertEquals("incoming", state.selectedBookId)
        assertTrue(state.isLoading)
        assertNull(state.selectedEpubBook)
        assertNull(state.selectedEpubUri)
        assertNull(state.initialBookmarksJson)
        assertNull(state.initialHighlightsJson)
        assertEquals(Locator(2, 3, 4), state.initialLocator)
        assertEquals("new", state.initialCfi)
        assertEquals(15, state.initialPageInBook)
        assertTrue(state.initialPageInBookIsExplicit)
        assertTrue(state.isOpeningFromTtsNotification)
        assertFalse(state.isTemporaryExternalOpen)
        assertSame(search, state.librarySearchDeepLink)
    }

    @Test
    fun summaryBackfillBelongsToTheExactVisibleOpenEvenAfterReturningToTheSameUri() {
        val first = old.openFixedDocument(pdf, uri)
        assertNull(first.selectedEpubBook)
        assertNull(first.selectedEpubUri)
        assertNull(first.initialLocator)
        assertNull(first.initialCfi)
        assertNull(first.initialBookmarksJson)
        assertNull(first.initialHighlightsJson)
        assertEquals(7, first.initialPageInBook)
        assertFalse(first.initialPageInBookIsExplicit)
        val request = first.fixedDocumentOpenId
        val second = first.openFixedDocument(pdf, uri)
        assertSame(second, second.withFixedSidecars(request, uri, pdf))
        assertSame(first, first.withFixedSidecars(request, mockk<Uri>(), pdf))
        assertSame(first, first.withFixedSidecars(request, uri, pdf.copy(bookId = "other")))
        val loaded = first.reserveReaderOpen().withFixedSidecars(request, uri, pdf)
        assertEquals(pdf.bookmarksJson, loaded.initialBookmarksJson)
        assertEquals(pdf.highlightsJson, loaded.initialHighlightsJson)
    }

    @Test
    fun failedReflowSwitchStillAcceptsDelayedSidecarsForTheVisiblePdf() {
        val first = old.openFixedDocument(pdf, uri)
        val request = first.fixedDocumentOpenId
        val reserved = first.reserveReaderOpen()
        val rollback = reserved.copy(
            readerSession = reserved.readerSession.reduce(AppReaderSessionAction.SeamlessSwitchFailed),
        )
        assertNull(rollback.selectedFileType)
        val loaded = rollback.withFixedSidecars(request, uri, pdf)
        assertEquals(pdf.bookmarksJson, loaded.initialBookmarksJson)
        assertEquals(pdf.highlightsJson, loaded.initialHighlightsJson)
        assertNull(loaded.selectedFileType)
        val replacement = rollback.beginDocument(pdf.bookId, pdf.type, uri).copy(selectedPdfUri = uri)
        assertSame(replacement, replacement.withFixedSidecars(request, uri, pdf))
    }

    @Test
    fun seamlessSwitchAndRestoreHaveIndependentSidecarPolicies() {
        val item = pdf.copy(type = FileType.EPUB, bookId = "new")
        val book = EpubBook("new.epub", "New", "", "en", null)
        val state = old.openReflowDocument(item, uri, book, 8)
        assertSame(book, state.selectedEpubBook)
        assertEquals(item.bookmarksJson, state.initialBookmarksJson)
        assertEquals(item.highlightsJson, state.initialHighlightsJson)
        assertEquals(8, state.initialPageInBook)
        assertTrue(state.initialPageInBookIsExplicit)
        assertNull(state.initialCfi)
        assertFalse(state.isOpeningFromTtsNotification)
        assertFalse(state.isTemporaryExternalOpen)
        val restored = MutableStateFlow(state.closeDocument())
        restored.startReaderRestore(restored.value.readerOpenId, pdf, uri)
        assertSame(uri, restored.value.selectedPdfUri)
        assertEquals(pdf.lastPage, restored.value.initialPageInBook)
        assertEquals(pdf.bookmarksJson, restored.value.initialBookmarksJson)
        assertNull(restored.value.initialHighlightsJson)
    }
}
