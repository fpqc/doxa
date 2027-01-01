package io.github.fpqc.doxa

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.core.content.edit
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.shared.PdfSplitPane
import io.github.fpqc.doxa.shared.PdfSplitPaneState
import io.github.fpqc.doxa.shared.PdfSplitWorkspaceAction
import io.github.fpqc.doxa.shared.PdfSplitWorkspaceJson
import io.github.fpqc.doxa.shared.PdfSplitWorkspaceState
import io.github.fpqc.doxa.shared.recoverMissingPanes
import io.github.fpqc.doxa.shared.reduce
import io.github.fpqc.doxa.shared.samePdfDocument
import kotlinx.coroutines.flow.MutableStateFlow

private const val WORKSPACE_KEY = "pdf_split_workspace"

internal fun SharedPreferences.readPdfWorkspace(): PdfSplitWorkspaceState =
    PdfSplitWorkspaceJson.decodeOrEmpty(getString(WORKSPACE_KEY, null))

/** One writer per reader host. The workspace itself lives only in ReaderScreenState. */
internal class PdfWorkspace(
    private val state: MutableStateFlow<ReaderScreenState>,
    private val prefs: SharedPreferences,
) {
    @MainThread
    fun open(bookId: String, books: List<RecentFileItem>): Boolean {
        val current = state.value
        val uri = current.selectedPdfUri ?: return false
        if (current.selectedFileType != FileType.PDF) return false
        val primary = PdfSplitPaneState(current.selectedBookId ?: uri.toString(), uri.toString())
        val secondary = books.document(bookId) ?: return false
        if (primary.samePdfDocument(secondary)) return false
        val action = if (current.pdfSplitWorkspace.isOpen) {
            PdfSplitWorkspaceAction.PaneOpened(PdfSplitPane.SECONDARY, secondary)
        } else {
            PdfSplitWorkspaceAction.Open(primary, secondary)
        }
        dispatch(action)
        return true
    }

    @MainThread
    fun replace(
        bookId: String,
        target: PdfSplitPane,
        expectedRevision: Long?,
        expectedSessionId: Long?,
        books: List<RecentFileItem>,
    ): Boolean {
        val current = state.value.pdfSplitWorkspace
        if (!current.isOpen) return false
        val document = books.document(bookId) ?: return false
        val other = if (target == PdfSplitPane.PRIMARY) current.secondary else current.primary
        if (document.samePdfDocument(other)) return false
        val action = PdfSplitWorkspaceAction.PaneOpened(target, document, expectedRevision, expectedSessionId)
        return commit(current, current.reduce(action))
    }

    @MainThread
    fun dispatch(action: PdfSplitWorkspaceAction): PdfSplitWorkspaceState {
        val current = state.value.pdfSplitWorkspace
        commit(current, current.reduce(action))
        return state.value.pdfSplitWorkspace
    }

    /** Return a row only when exiting requires a different reader session. */
    @MainThread
    fun leave(books: List<RecentFileItem>): RecentFileItem? {
        val current = state.value
        val exit = current.pdfSplitWorkspace.exitTargetDocument
        dispatch(PdfSplitWorkspaceAction.Closed)
        if (exit == null || exit.bookId == current.selectedBookId) return null
        return books.firstOrNull { it.bookId == exit.bookId && it.availablePdf() }
            ?: books.firstOrNull { it.matches(exit) }
    }

    class Repair(
        val expected: PdfSplitWorkspaceState,
        val next: PdfSplitWorkspaceState,
        val survivor: RecentFileItem?,
    ) {
        fun lost(bookId: String?): Boolean = bookId != null && survivor == null &&
            (bookId == expected.primary?.bookId || bookId == expected.secondary?.bookId)
    }

    /** A provider probe can suspend the calling thread. Never reopen the survivor to repair its URI. */
    @WorkerThread
    fun inspect(context: Context, books: List<RecentFileItem>): Repair? {
        val snapshot = state.value.pdfSplitWorkspace
        if (!snapshot.isOpen) return null
        val clean = snapshot.sanitized()
        fun readable(pane: PdfSplitPaneState?): RecentFileItem? {
            if (pane == null) return null
            val item = books.firstOrNull { it.matches(pane) } ?: return null
            val uri = item.getUri() ?: return null
            return item.takeIf {
                runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { true } == true }
                    .getOrDefault(false)
            }
        }

        val first = readable(clean.primary)
        val second = readable(clean.secondary)
        val recovery = clean.recoverMissingPanes(first != null, second != null)
        if (!recovery.hasMissingPanes) return null
        val survivor = first ?: second
        val next = recovery.workspace
        val repaired = if (survivor == null) next else next.copy(
            primary = next.primary?.copy(bookId = survivor.bookId, uriString = survivor.uriString.orEmpty()),
        ).sanitized()
        return Repair(snapshot, repaired, survivor)
    }

    @MainThread
    fun recover(repair: Repair): Boolean = commit(repair.expected, repair.next)

    /** Keep preference writes outside retryable state transforms. Other fields can change on IO. */
    @MainThread
    private fun commit(expected: PdfSplitWorkspaceState, next: PdfSplitWorkspaceState): Boolean {
        if (next == expected) return false
        while (true) {
            val current = state.value
            if (current.pdfSplitWorkspace != expected) return false
            if (state.compareAndSet(current, current.copy(pdfSplitWorkspace = next))) break
        }
        // An immediate collector can synchronously dispatch a newer action.
        if (state.value.pdfSplitWorkspace != next) return false
        prefs.edit {
            if (next.isOpen) putString(WORKSPACE_KEY, PdfSplitWorkspaceJson.encode(next))
            else remove(WORKSPACE_KEY)
        }
        return true
    }

    private fun List<RecentFileItem>.document(bookId: String): PdfSplitPaneState? {
        val row = firstOrNull { it.bookId == bookId && it.availablePdf() } ?: return null
        return PdfSplitPaneState(row.bookId, row.getUri()?.toString() ?: return null)
    }

    private fun RecentFileItem.availablePdf() = type == FileType.PDF && !isDeleted && isAvailable

    private fun RecentFileItem.matches(pane: PdfSplitPaneState) =
        availablePdf() && uriString?.let { PdfSplitPaneState(bookId, it).samePdfDocument(pane) } == true
}
