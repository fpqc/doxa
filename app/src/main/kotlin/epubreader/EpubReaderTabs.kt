package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import io.github.fpqc.doxa.MainViewModel
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.ReaderScreenState
import io.github.fpqc.doxa.shared.ui.SharedReaderTab
import io.github.fpqc.doxa.shared.ui.SharedReaderTabStrip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import io.github.fpqc.doxa.cardTitle
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.ReaderTabKind
import io.github.fpqc.doxa.shared.isDerivedReflowBookId
import io.github.fpqc.doxa.shared.readerTabKind
import io.github.fpqc.doxa.shared.ui.SharedReaderNewTabCandidate
import io.github.fpqc.doxa.shared.ui.SharedReaderNewTabSheetContent
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** The view model drains queued writes before opening the destination. Capture must enqueue them first. */
internal suspend fun switchReaderTab(
    current: String?,
    target: String,
    capture: suspend (String) -> Unit,
    switch: (String) -> Unit,
    dismissPicker: (suspend () -> Unit)? = null,
) {
    if (current == target) return
    dismissPicker?.invoke()
    currentCoroutineContext().ensureActive()
    capture(if (dismissPicker == null) "tab_switch" else "new_tab")
    currentCoroutineContext().ensureActive()
    switch(target)
}

internal fun newTextTabCandidates(files: List<RecentFileItem>, open: List<String>, useFileName: Boolean): List<SharedReaderNewTabCandidate> {
    val ids = open.toSet()
    return files.filter {
        it.type.readerTabKind() == ReaderTabKind.TEXT && it.bookId !in ids && !it.bookId.isDerivedReflowBookId()
    }.sortedByDescending { it.timestamp }.map {
        SharedReaderNewTabCandidate(bookId = it.bookId, title = it.cardTitle(useFileName), subtitle = it.author)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EpubNewTabSheet(
    files: List<RecentFileItem>,
    open: List<String>,
    useFileName: Boolean,
    state: SheetState,
    dismiss: () -> Unit,
    pick: (String) -> Unit,
) {
    val candidates = remember(files, open, useFileName) { newTextTabCandidates(files, open, useFileName) }
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = state,
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = { WindowInsets.navigationBars },
    ) {
        SharedReaderNewTabSheetContent(
            title = stringResource(R.string.title_add_book_to_tab),
            emptyMessage = stringResource(R.string.msg_no_other_books_found),
            candidates = candidates,
            onPick = pick,
        )
    }
}

// A reflowed PDF still belongs to its fixed-layout tab. The drawer and strip share this rule.
internal fun ReaderScreenState.visibleTextTabs(): List<RecentFileItem> =
    if (isTabsEnabled && selectedBookId?.isDerivedReflowBookId() != true) textOpenTabs else emptyList()

/** Covers the gap before the view model takes ownership of a destination lookup. */
internal class PendingTabChange(private val scope: CoroutineScope) {
    private var pending: Job? = null
    private var destination: String? = null

    fun select(target: String, action: suspend () -> Unit) {
        pending?.cancel()
        destination = target
        pending = scope.launch { action() }
    }

    fun close(current: String?, target: String, capture: suspend (String) -> Unit, close: (String) -> Unit) {
        if (target != current) {
            if (destination == target) pending?.cancel()
            close(target)
            return
        }
        select(target) {
            capture("tab_close")
            currentCoroutineContext().ensureActive()
            close(target)
        }
    }
}

internal class EpubReaderTabs(
    private val change: PendingTabChange,
    private val state: ReaderScreenState,
    private val viewModel: MainViewModel,
    private val annotations: AnnotationSession,
    private val pages: EpubPageTracking,
    private val sheets: EpubReaderSheets,
) {
    val visible = state.visibleTextTabs()

    fun select(target: String, dismissPicker: (suspend () -> Unit)? = null) {
        change.select(target) {
            switchReaderTab(state.selectedBookId, target, ::capture, viewModel::switchTab, dismissPicker)
        }
    }

    fun close(target: String) = change.close(state.selectedBookId, target, ::capture, viewModel::closeTab)

    private suspend fun capture(reason: String) {
        annotations.capture()
        viewModel.annotationWrites.drain()
        pages.capture(reason)
    }

    @Composable
    fun Strip() {
        val useFileName = state.usePdfFileNameAsDisplayName
        SharedReaderTabStrip(
            tabs = remember(visible, useFileName) {
                visible.map { SharedReaderTab(bookId = it.bookId, title = it.cardTitle(useFileName)) }
            },
            activeBookId = state.activeTextTabBookId,
            onSelect = { select(it) },
            onClose = ::close,
            onNewTab = { sheets.open(EpubSheet.NewTab) },
            onSurface = true,
            newTabContentDescription = stringResource(R.string.content_desc_new_tab),
            closeTabContentDescription = stringResource(R.string.close_tab),
        )
    }
}
