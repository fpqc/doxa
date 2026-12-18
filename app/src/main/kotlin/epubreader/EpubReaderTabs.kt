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
import io.github.fpqc.doxa.R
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
