package io.github.fpqc.doxa

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.ui.activeFilterCount
import kotlinx.coroutines.delay

internal class CollectionQuery(
    input: androidx.compose.runtime.MutableState<String>,
    authors: androidx.compose.runtime.MutableState<ArrayList<String>>,
    transfer: androidx.compose.runtime.MutableState<LibraryTransfer?>,
    val scroll: CollectionScroll,
) {
    var query by input
    var authorFilter by authors
    var storage by transfer
}

@Composable
internal fun rememberCollectionQuery(): CollectionQuery {
    val input = rememberSaveable { mutableStateOf("") }
    val authors = rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val storage = rememberSaveable { mutableStateOf<LibraryTransfer?>(null) }
    val scroll = rememberCollectionScroll()
    return remember(scroll) { CollectionQuery(input, authors, storage, scroll) }
}

internal class LibraryProjection(
    val query: String,
    val books: List<RecentFileItem>,
    val searched: List<RecentFileItem>,
    val options: CollectionOptions,
)

@Composable
internal fun CollectionQuery.project(
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    section: UnifiedLibrarySection,
    marks: LibraryMarks,
    downloadedBookIds: Set<String>,
): LibraryProjection {
    // Filtering + sorting is O(n log n) on Main; debounce keystrokes so each
    // character doesn't pay a full pass. The field itself stays instant —
    // only the list lags up to 300ms behind fast typing.
    var debouncedQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) {
        delay(300)
        debouncedQuery = query
    }
    // Content-index search follows the same debounce; the engine publishes
    // matching book ids for the collection only.
    LaunchedEffect(section, debouncedQuery, uiState.libraryState.searchInsideFiles) {
        if (section == UnifiedLibrarySection.LIBRARY) viewModel.searchLibraryContent(debouncedQuery)
    }
    val options = CollectionOptions(uiState.libraryFilters, authorFilter.toSet(), uiState.sortOrder, uiState.libraryLayout, marks.values, storage, downloadedBookIds)
    val searchedBooks = if (section == UnifiedLibrarySection.LIBRARY) {
        visibleLibraryBooks(uiState, debouncedQuery)
    } else emptyList()
    val collectionBooks = remember(searchedBooks, options) { searchedBooks.filter(options::matches) }
    val selectedId = uiState.contextualActionItems.lastOrNull()?.bookId
    LaunchedEffect(selectedId, section, collectionBooks, options.layout, debouncedQuery, uiState.libraryState.searchInsideFiles) {
        if (section != UnifiedLibrarySection.LIBRARY || selectedId == null) return@LaunchedEffect
        val index = collectionBooks.indexOfFirst { it.bookId == selectedId }
        if (index >= 0) {
            // Wait for the selection sheet to reduce the collection viewport.
            androidx.compose.runtime.withFrameNanos { }
            scroll.reveal(index, options.layout, uiState.libraryState.searchInsideFiles && debouncedQuery.isNotBlank())
        }
    }
    return LibraryProjection(debouncedQuery, collectionBooks, searchedBooks, options)
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun CollectionQuery.Content(
    projection: LibraryProjection,
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    padding: androidx.compose.foundation.layout.PaddingValues,
    widthSizeClass: WindowWidthSizeClass,
) {
    val sftp = LocalSftp.current
    val options = projection.options
    val collectionScroll = scroll
    val searchedBooks = projection.searched
    val collectionBooks = projection.books
    val debouncedQuery = projection.query
    val filter = uiState.libraryFilters.readStatus.toUnifiedLibraryFilter()
    val setFilter: (UnifiedLibraryFilter) -> Unit = {
        viewModel.updateLibraryFilters(uiState.libraryFilters.copy(readStatus = it.readStatus()))
    }
    val advancedFilterCount = uiState.libraryFilters.activeFilterCount() + options.authors.size
    LibraryCollection(
        modifier = Modifier.padding(padding),
        books = collectionBooks,
        filterStrip = {
            sftp?.client?.let { client ->
                // Automatic login can replace an idle SSH connection mid-pull.
                // Do not insert a row above the filters until that attempt fails.
                if (!sftp.connected && !(sftp.busy && sftp.deviceLogin)) {
                    client.index?.let { Text(cloudText(R.string.cl_lib_offline_last_updated, java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.checked)))) }
                }
            }
            LibraryFilterStrip(
                options, uiState.rawLibraryFiles, searchedBooks, uiState.syncedFolders,
                uiState.allTags.associate { it.id to it.name },
            ) { next ->
                if (next.filters != options.filters) viewModel.updateLibraryFilters(next.filters)
                authorFilter = ArrayList(next.authors)
                storage = next.storage
                if (next.sort != options.sort) viewModel.setSortOrder(next.sort)
                if (next.layout != options.layout) {
                    collectionScroll.switchLayout(options.layout, next.layout)
                    viewModel.setLibraryLayout(next.layout)
                }
            }
        },
        scroll = collectionScroll,
        filter = filter,
        query = debouncedQuery,
        sortOrder = uiState.sortOrder,
        advancedFilterCount = advancedFilterCount,
        layout = uiState.libraryLayout,
        selectedBookIds = uiState.contextualActionItems.mapTo(mutableSetOf()) { it.bookId },
        pinnedBookIds = uiState.pinnedLibraryBookIds,
        downloadingBookIds = uiState.downloadingBookIds,
        usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
        onFilterChange = setFilter,
        onControlsClick = {},
        onAdvancedFiltersClick = {},
        onLayoutChange = viewModel::setLibraryLayout,
        widthSizeClass = widthSizeClass,
        onBookClick = { item -> viewModel.onRecentFileClicked(item) },
        onBookLongClick = viewModel::onRecentItemLongPress,
        onContentHitClick = { item, hit, hitQuery ->
            viewModel.openLibrarySearchHit(item, hit, hitQuery)
        },
        searchInsideFiles = uiState.libraryState.searchInsideFiles,
        contentSearchResults = uiState.libraryState.contentSearchResults,
        isLoading = uiState.isLoading,
        clearFiltersLabel = stringResource(R.string.action_clear_filters),
        onClearFilters = {
            viewModel.updateLibraryFilters(LibraryFilters())
            authorFilter = arrayListOf()
            storage = null
            query = ""
        },
    )
}
