package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.AddBooksSource
import io.github.fpqc.doxa.shared.SortOrder

data class SharedAndroidShelfScreenStrings(
    val back: String,
    val closeSearch: String,
    val clearQuery: String,
    val searchPlaceholder: String,
    val sortDescription: String,
    val selectedDescription: String,
    val searchShelfDescription: String,
    val moreOptionsDescription: String,
    val renameShelf: String,
    val deleteShelf: String,
    val addBooks: String,
    val emptyShelf: String,
    val noResults: (String) -> String,
    val foldersSection: String,
    val filesSection: String,
    val addToShelfTitle: (String) -> String,
    val addCount: (Int) -> String,
    val noUnshelvedBooks: String,
    val allBooksInShelf: String,
    val sortLabels: Map<SortOrder, String>,
    val sourceLabels: Map<AddBooksSource, String>,
)

/** Exact Android add-books-to-shelf presentation with platform book rows injected. */
@Composable
fun <BookItem> SharedAndroidAddBooksModeScreen(
    shelfName: String,
    books: List<BookItem>,
    selectedCount: Int,
    source: AddBooksSource,
    sortOrder: SortOrder,
    strings: SharedAndroidShelfScreenStrings,
    bookKey: (BookItem) -> Any,
    onSortOrderChange: (SortOrder) -> Unit,
    onSourceChange: (AddBooksSource) -> Unit,
    onBack: () -> Unit,
    onAddSelectedBooks: () -> Unit,
    bookRow: @Composable (BookItem) -> Unit,
    sortIcon: @Composable () -> Unit,
    sortButtonTestTag: String = "AddBooksSortButton",
    modifier: Modifier = Modifier,
) {
    var showSortMenu by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        // Nested inside the Library Beta scaffold, which already applies the bottom system
        // inset to its content. Re-applying it here would lift this screen's FAB by twice
        // the navigation bar height.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                SharedMobileTopAppBar(
                    title = { Text(strings.addToShelfTitle(shelfName)) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, strings.back) } },
                    actions = {
                        Box {
                            TextButton(onClick = { showSortMenu = true }, modifier = Modifier.testTag(sortButtonTestTag)) {
                                sortIcon(); Spacer(Modifier.width(8.dp)); Text(strings.sortLabels.getValue(sortOrder))
                            }
                            SharedDropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                SortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = { Text(strings.sortLabels.getValue(order)) },
                                        onClick = { onSortOrderChange(order); showSortMenu = false },
                                        trailingIcon = { if (order == sortOrder) Icon(Icons.Default.Check, strings.selectedDescription) },
                                    )
                                }
                            }
                        }
                    },
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AddBooksSource.entries.forEach { candidate ->
                        FilterChip(selected = candidate == source, onClick = { onSourceChange(candidate) }, label = { Text(strings.sourceLabels.getValue(candidate)) })
                    }
                }
            }
        },
        floatingActionButton = {
            if (selectedCount > 0) ExtendedFloatingActionButton(
                text = { Text(strings.addCount(selectedCount)) },
                icon = { Icon(Icons.Default.Check, strings.addBooks) },
                onClick = onAddSelectedBooks,
            )
        },
    ) { padding ->
        if (books.isEmpty()) Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text(if (source == AddBooksSource.UNSHELVED) strings.noUnshelvedBooks else strings.allBooksInShelf, style = MaterialTheme.typography.bodyLarge)
        } else LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { items(books, key = bookKey) { bookRow(it) } }
    }
}
