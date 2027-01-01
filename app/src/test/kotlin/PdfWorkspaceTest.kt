package io.github.fpqc.doxa

import android.content.Context
import android.net.Uri
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.shared.PdfSplitOrientation
import io.github.fpqc.doxa.shared.PdfSplitPane
import io.github.fpqc.doxa.shared.PdfSplitWorkspaceAction
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PdfWorkspaceTest {
    @get:Rule val files = TemporaryFolder()
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = app.getSharedPreferences("split-test", Context.MODE_PRIVATE)
    private val a by lazy { pdf("a") }
    private val b by lazy { pdf("b") }
    private val c by lazy { pdf("c") }
    private val state by lazy {
        MutableStateFlow(startReaderSession(ReaderScreenState(selectedPdfUri = a.getUri()), a.bookId, FileType.PDF))
    }
    private val workspace by lazy { PdfWorkspace(state, prefs) }

    private fun pdf(id: String): RecentFileItem {
        val uri = Uri.fromFile(files.newFile("$id.pdf"))
        return RecentFileItem(id, uri.toString(), FileType.PDF, "$id.pdf", 1L)
    }

    private fun open() {
        assertTrue(workspace.open(b.bookId, listOf(a, b)))
        assertTrue(state.value.pdfSplitWorkspace.isSplit)
    }

    @Test fun rejectsUnavailableWrongTypeAndDuplicateUrisBeforeOpening() {
        val rows = listOf(a, b.copy(type = FileType.EPUB), c.copy(isAvailable = false),
            a.copy(bookId = "alias", uriString = a.uriString + "#page=4"), b.copy(bookId = "gone", isDeleted = true))
        for (id in listOf("a", "b", "c", "alias", "gone", "unknown")) {
            assertFalse(workspace.open(id, rows))
        }
        assertFalse(state.value.pdfSplitWorkspace.isOpen)
        assertFalse(prefs.contains("pdf_split_workspace"))
    }

    @Test fun focusFollowsTheDocumentAcrossSwapAndExit() {
        open()
        val focused = workspace.dispatch(PdfSplitWorkspaceAction.FocusChanged(PdfSplitPane.SECONDARY))
        assertEquals(b.bookId, focused.focusedDocument?.bookId)
        workspace.dispatch(PdfSplitWorkspaceAction.PanesSwapped)
        val restored = prefs.readPdfWorkspace()
        assertEquals(b.bookId, restored.primary?.bookId)
        assertEquals(b.bookId, restored.focusedDocument?.bookId)
        assertSame(b, workspace.leave(listOf(a, b)))
        assertFalse(state.value.pdfSplitWorkspace.isOpen)
        assertFalse(prefs.contains("pdf_split_workspace"))
    }

    @Test fun stalePaneAndDividerCallbacksCannotChangeReplacementOrPersistence() {
        open()
        val old = state.value.pdfSplitWorkspace
        val slot = PdfSplitPane.SECONDARY
        val oldId = requireNotNull(old.secondary).sessionId
        assertFalse(workspace.replace("a", slot, old.revision, oldId, listOf(a)))
        assertTrue(workspace.replace("c", slot, old.revision, oldId, listOf(c)))
        val next = state.value.pdfSplitWorkspace
        assertEquals("c", next.secondary?.bookId)
        assertFalse(workspace.replace("b", slot, old.revision, oldId, listOf(b)))
        workspace.dispatch(PdfSplitWorkspaceAction.FocusChanged(slot, expectedSessionId = oldId))
        workspace.dispatch(PdfSplitWorkspaceAction.PaneClosed(slot, expectedSessionId = oldId))
        workspace.dispatch(PdfSplitWorkspaceAction.DividerChanged(0.35f, PdfSplitOrientation.VERTICAL, old.revision))
        assertSame(next, state.value.pdfSplitWorkspace)
        assertEquals("c", prefs.readPdfWorkspace().secondary?.bookId)
    }

    @Test fun returningToTheSelectedBookDoesNotStartANewReaderSession() {
        open()
        val before = state.value.readerOpenId
        assertNull(workspace.leave(listOf(a, b)))
        assertEquals(before, state.value.readerOpenId)
        assertFalse(prefs.readPdfWorkspace().isOpen)
    }

    @Test fun recoveryPromotesTheReadableAliasPreservingItsPaneSession() {
        open()
        assertNull(workspace.inspect(app, listOf(a, b)))
        val original = requireNotNull(state.value.pdfSplitWorkspace.secondary)
        val renamed = b.copy(bookId = "new-b")
        val repair = requireNotNull(workspace.inspect(app, listOf(renamed)))
        assertSame(renamed, repair.survivor)
        assertTrue(workspace.recover(repair))
        val promoted = requireNotNull(state.value.pdfSplitWorkspace.primary)
        assertEquals(original.sessionId, promoted.sessionId)
        assertEquals("new-b", promoted.bookId)
        assertEquals("new-b", prefs.readPdfWorkspace().primary?.bookId)
        assertNull(state.value.pdfSplitWorkspace.secondary)
        assertFalse(workspace.recover(repair))
    }

    @Test fun unreadableProviderRowIsNotEvidenceOfAvailability() {
        open()
        val missing = b.copy(uriString = Uri.fromFile(files.root.resolve("missing.pdf")).toString())
        val repair = requireNotNull(workspace.inspect(app, listOf(a, missing)))
        assertSame(a, repair.survivor)
        assertTrue(workspace.recover(repair))
        assertEquals("a", prefs.readPdfWorkspace().primary?.bookId)
        assertNull(prefs.readPdfWorkspace().secondary)
    }

    @Test fun newerDividerCommitRejectsDelayedRepairWithoutOverwritingPreferences() {
        open()
        val delayed = requireNotNull(workspace.inspect(app, listOf(a)))
        val action = PdfSplitWorkspaceAction.DividerChanged(0.35f, PdfSplitOrientation.VERTICAL)
        val newer = workspace.dispatch(action)
        assertFalse(workspace.recover(delayed))
        assertSame(newer, state.value.pdfSplitWorkspace)
        val restored = prefs.readPdfWorkspace()
        assertTrue(restored.isSplit)
        assertEquals(0.35f, restored.verticalDividerFraction, 0.0001f)
    }

    @Test fun lostDocumentsDoNotClaimAnUnrelatedReaderAndDoNotDropOtherStateChanges() {
        open()
        val repair = requireNotNull(workspace.inspect(app, emptyList()))
        assertTrue(repair.lost("a"))
        assertTrue(repair.lost("b"))
        assertFalse(repair.lost("other"))
        assertFalse(repair.lost(null))
        state.value = state.value.copy(isLoading = true)
        assertTrue(workspace.recover(repair))
        assertTrue(state.value.isLoading)
        assertFalse(prefs.readPdfWorkspace().isOpen)
    }
}
