package io.github.fpqc.doxa

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.data.RecentFileItem

internal data class HomeBooks(val resume: RecentFileItem?, val recent: List<RecentFileItem>)

// The projection supplies recents in reading order, independent of collection sort and filters.
internal fun homeBooks(recents: List<RecentFileItem>): HomeBooks {
    val resume = findContinueReadingBook(recents)
    return HomeBooks(resume, recents.asSequence().filterNot { it.bookId == resume?.bookId }.take(5).toList())
}

@Composable
internal fun ReadingHome(
    uiState: ReaderScreenState,
    state: LazyListState,
    onLibrary: () -> Unit,
    onBookClick: (RecentFileItem) -> Unit,
    onBookLongClick: (RecentFileItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val books = remember(uiState.recentFiles) { homeBooks(uiState.recentFiles) }
    LazyColumn(
        state = state,
        modifier = modifier.fillMaxSize().testTag("ReadingHome"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
    ) {
        books.resume?.let { book ->
            item("resume") {
                UnifiedContinueReadingCard(book, onClick = { onBookClick(book) })
            }
        }
        if (books.resume == null && !uiState.isLoading) {
            item("empty") {
                Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.no_recent_files), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.no_recent_files_desc), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item("library") {
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (books.recent.isNotEmpty()) {
                    Text(stringResource(R.string.sort_recent), style = MaterialTheme.typography.titleLarge)
                }
                TextButton(onClick = onLibrary, modifier = Modifier.testTag("HomeOpenLibrary")) {
                    Text(stringResource(R.string.home_open_library))
                }
            }
        }
        items(books.recent, key = { "recent-${it.bookId}" }) { book ->
            CompactLibraryRow(
                item = book,
                isSelected = uiState.contextualActionItems.any { it.bookId == book.bookId },
                isPinned = book.bookId in uiState.pinnedLibraryBookIds,
                onClick = { onBookClick(book) },
                onLongClick = { onBookLongClick(book) },
                isDownloading = book.bookId in uiState.downloadingBookIds,
                usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
            )
        }
    }
}
