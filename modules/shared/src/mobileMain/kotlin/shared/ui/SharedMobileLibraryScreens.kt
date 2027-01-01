package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Ai
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Fonts
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.BookItem
import io.github.fpqc.doxa.shared.AddBooksSource
import io.github.fpqc.doxa.shared.FileType
import io.github.fpqc.doxa.shared.LibraryFilters
import io.github.fpqc.doxa.shared.ReadStatusFilter
import io.github.fpqc.doxa.shared.currentTimestamp
import io.github.fpqc.doxa.shared.ReaderPlatform
import io.github.fpqc.doxa.shared.SharedReaderScreenState
import io.github.fpqc.doxa.shared.Shelf
import io.github.fpqc.doxa.shared.ShelfType
import io.github.fpqc.doxa.shared.SortOrder
import io.github.fpqc.doxa.shared.SyncedFolder
import io.github.fpqc.doxa.shared.Tag
import io.github.fpqc.doxa.shared.SharedFileCapabilities
import io.github.fpqc.doxa.shared.canExportOriginalFile
import io.github.fpqc.doxa.shared.booksAvailableForShelfAddition
import io.github.fpqc.doxa.shared.opds.OpdsAcquisition
import io.github.fpqc.doxa.shared.opds.OpdsCatalog
import io.github.fpqc.doxa.shared.opds.OpdsEntry
import io.github.fpqc.doxa.shared.opds.SharedOpdsDownloadLocation
import io.github.fpqc.doxa.shared.opds.SharedOpdsScreenState
import io.github.fpqc.doxa.shared.sortBooks
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive

internal fun MobileUnifiedLibraryDrawerAppearance.icon(): ImageVector = when (this) {
    MobileUnifiedLibraryDrawerAppearance.THEME -> Icons.Default.Palette
    MobileUnifiedLibraryDrawerAppearance.SETTINGS -> Icons.Default.Settings
    MobileUnifiedLibraryDrawerAppearance.FONTS -> Icons.Default.Fonts
    MobileUnifiedLibraryDrawerAppearance.AI -> Icons.Default.Ai
}

@Composable
fun SharedMobileLibraryScreen(
    state: SharedReaderScreenState,
    selectedTab: SharedMobileLibraryTab,
    onTabChange: (SharedMobileLibraryTab) -> Unit,
    opdsState: SharedOpdsScreenState,
    onImportBooks: () -> Unit,
    onOpenBook: (BookItem) -> Unit,
    onLongPressBook: (BookItem) -> Unit,
    onSearchQueryChange: (String) -> Unit = {},
    onSearchActiveChange: (Boolean) -> Unit = {},
    onSortOrderChange: (SortOrder) -> Unit = {},
    onClearSelection: () -> Unit = {},
    onSelectAll: (Set<String>) -> Unit = { _ -> },
    onFilterClick: () -> Unit = {},
    onClearFilters: () -> Unit = {},
    onRemoveFilters: (LibraryFilters) -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onNewShelfClick: () -> Unit = {},
    onOpenShelf: (Shelf) -> Unit = {},
    onLongPressShelf: (Shelf) -> Unit = {},
    onTogglePinned: (BookItem) -> Unit = {},
    onToggleSelectedPins: (Set<String>) -> Unit = {},
    onUpdateBook: (BookItem) -> Unit = {},
    onSaveBook: (BookItem) -> Unit = {},
    onShareBook: (BookItem) -> Unit = {},
    onExportAnnotations: (BookItem) -> Unit = {},
    onImportCover: () -> Unit = {},
    importedCoverPath: String? = null,
    onCreateAndAssignTag: (Set<String>, String) -> Unit = { _, _ -> },
    onToggleTagForBooks: (Set<String>, String, Boolean) -> Unit = { _, _, _ -> },
    onDeleteTag: (String) -> Unit = {},
    onCreateShelf: (String, Set<String>) -> Unit = { _, _ -> },
    onAddBooksToShelves: (Set<String>, Set<String>) -> Unit = { _, _ -> },
    onRemoveBooksFromShelf: (Shelf, Set<String>) -> Unit = { _, _ -> },
    onDeleteBooks: (Set<String>) -> Unit = {},
    onDeleteShelves: (Set<String>) -> Unit = {},
    onAddFolder: () -> Unit = {},
    onScanFolders: () -> Unit = {},
    onSyncFolderMetadata: () -> Unit = {},
    onFolderLocalSyncChange: (SyncedFolder, Boolean) -> Unit = { _, _ -> },
    onFolderFileTypesChange: (SyncedFolder, Set<FileType>) -> Unit = { _, _ -> },
    onRemoveFolder: (SyncedFolder) -> Unit = {},
    onRenameShelf: (Shelf, String) -> Unit = { _, _ -> },
    onNavigateShelfBack: () -> Unit = {},
    onShelfAddBooksStateChange: (Boolean, AddBooksSource) -> Unit = { _, _ -> },
    onOpenCatalog: (OpdsCatalog) -> Unit = {},
    onOpenFeedUrl: (String) -> Unit = {},
    onOpdsNavigateBack: () -> Unit = {},
    onOpdsSearch: (String) -> Unit = {},
    onOpdsLoadNextPage: () -> Unit = {},
    onAddCatalog: (String, String, String?, String?) -> Unit = { _, _, _, _ -> },
    onUpdateCatalog: (String, String, String, String?, String?) -> Unit = { _, _, _, _, _ -> },
    onRemoveCatalog: (OpdsCatalog) -> Unit = {},
    onDeleteCatalogStreams: (String) -> Unit = {},
    onDownloadOpdsBook: (OpdsEntry, OpdsAcquisition) -> Unit = { _, _ -> },
    onStreamOpdsBook: (OpdsEntry, OpdsCatalog?) -> Unit = { _, _ -> },
    onClearOpdsError: () -> Unit = {},
    onOpdsDownloadLocationChange: (SharedOpdsDownloadLocation) -> Unit = {},
    opdsCoverContent: (@Composable (OpdsEntry, Modifier) -> Unit)? = null,
    // Android benchmark: readable file types differ per platform (FileCapabilities.kt).
    // Defaults to IOS to preserve current iOS callers; Android must pass ANDROID on adoption.
    platform: ReaderPlatform = ReaderPlatform.IOS,
    modifier: Modifier = Modifier
) {
    val selectedIds = state.selectedBookIds
    val selectedShelves = state.selectedShelfIds
    val isBookContextualMode = selectedIds.isNotEmpty()
    val isShelfContextualMode = selectedShelves.isNotEmpty() &&
        selectedTab in setOf(SharedMobileLibraryTab.SHELVES, SharedMobileLibraryTab.FOLDERS)
    var showFilters by remember { mutableStateOf(false) }
    var showCreateShelf by remember { mutableStateOf(false) }
    var showAddToShelf by remember { mutableStateOf(false) }
    var showDeleteBooks by remember { mutableStateOf(false) }
    var showDeleteShelves by remember { mutableStateOf(false) }
    var infoBook by remember { mutableStateOf<BookItem?>(null) }
    var showTagDialog by remember { mutableStateOf(false) }
    val viewedShelf = state.viewingShelfId?.let { id -> state.shelves.firstOrNull { it.id == id } }
    val sortedSearchedBooks = remember(
        state.rawLibraryBooks,
        state.searchQuery,
        state.libraryFilters,
        state.syncedFolders,
        state.sortOrder,
        state.pinnedLibraryBookIds,
    ) {
        state.visibleIosLibraryBooks()
    }

    if (viewedShelf != null) {
        val shelfBreadcrumb = remember(state.shelves, viewedShelf.id) {
            shelfBreadcrumbPath(state.shelves, viewedShelf.id)
        }
        SharedMobileShelfDetail(
            shelf = viewedShelf,
            libraryBooks = state.rawLibraryBooks,
            shelves = state.shelves,
            knownTags = state.allTags,
            sortOrder = state.sortOrder,
            selectedBookIds = selectedIds,
            pinnedBookIds = state.pinnedLibraryBookIds,
            downloadingBookIds = state.downloadingBookIds,
            onBack = {
                viewedShelf.parentShelfId
                    ?.let { parentId -> state.shelves.firstOrNull { it.id == parentId } }
                    ?.let(onOpenShelf)
                    ?: onNavigateShelfBack()
            },
            onOpenChildShelf = onOpenShelf,
            onOpenBook = onOpenBook,
            onLongPressBook = onLongPressBook,
            onTogglePinned = onTogglePinned,
            onClearSelection = onClearSelection,
            onSortOrderChange = onSortOrderChange,
            onCreateAndAssignTag = onCreateAndAssignTag,
            onToggleTagForBooks = onToggleTagForBooks,
            onDeleteTag = onDeleteTag,
            onUpdateBook = onUpdateBook,
            onSaveBook = onSaveBook,
            onShareBook = onShareBook,
            onExportAnnotations = onExportAnnotations,
            onImportCover = onImportCover,
            importedCoverPath = importedCoverPath,
            onRemoveBooks = { ids -> onRemoveBooksFromShelf(viewedShelf, ids) },
            onAddBooks = { ids -> onAddBooksToShelves(ids, setOf(viewedShelf.id)) },
            onRenameShelf = { name -> onRenameShelf(viewedShelf, name) },
            onDeleteShelf = { onDeleteShelves(setOf(viewedShelf.id)) },
            initialIsAddingBooks = state.isAddingBooksToShelf,
            initialAddBooksSource = state.addBooksSource,
            onAddingBooksStateChange = onShelfAddBooksStateChange,
            modifier = modifier,
            breadcrumbEntries = shelfBreadcrumb,
            homeContentDescription = readerString("tab_shelves", "Shelves"),
            onBreadcrumbNavigate = { entry ->
                if (entry.id == null) {
                    onNavigateShelfBack()
                } else {
                    state.shelves.firstOrNull { it.id == entry.id }?.let(onOpenShelf)
                }
            },
        )
        return
    }

    val tabTitles = SharedMobileLibraryTab.entries.map { it.sharedMobileLabel() }
    val pagerState = rememberPagerState(
        initialPage = selectedTab.ordinal.coerceIn(0, SharedMobileLibraryTab.entries.lastIndex),
        pageCount = { SharedMobileLibraryTab.entries.size },
    )
    val pagerScope = rememberCoroutineScope()
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .drop(1)
            .distinctUntilChanged()
            .collect { page ->
                SharedMobileLibraryTab.entries.getOrNull(page)?.let(onTabChange)
            }
    }
    LaunchedEffect(selectedTab) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != selectedTab.ordinal) {
            pagerScope.launch { pagerState.animateScrollToPage(selectedTab.ordinal) }
        }
    }

    SharedAndroidLibraryScaffold(
        pagerState = pagerState,
        scope = pagerScope,
        tabTitles = tabTitles,
        hasBookSelection = isBookContextualMode,
        hasShelfSelection = isShelfContextualMode,
        isSearchActive = state.isSearchActive,
        searchQuery = state.searchQuery,
        showAddFileFab = sortedSearchedBooks.isNotEmpty(),
        strings = SharedAndroidLibraryScaffoldStrings(
            title = readerString("library_title", "Library"),
            searchPlaceholder = readerString("search_placeholder", "Search books"),
            closeSearchDescription = readerString("content_desc_close_search", "Close search"),
            clearQueryDescription = readerString("content_desc_clear_query", "Clear search"),
            addFile = readerString("fab_add_file", "Add file"),
            newShelf = readerString("fab_new_shelf", "New shelf"),
        ),
        onSearchQueryChange = onSearchQueryChange,
        onSearchActiveChange = onSearchActiveChange,
        onSelectFile = onImportBooks,
        onNewShelf = { showCreateShelf = true; onNewShelfClick() },
        onTabAnimationStarted = { _, _ -> },
        onTabAnimationFinished = { _, _ -> },
        nowNanos = { currentTimestamp() },
        bookContextualTopBar = {
            SharedSelectionTopBar(
                selectedCount = selectedIds.size,
                onClose = onClearSelection,
            )
        },
        shelfContextualTopBar = {
            SharedSelectionTopBar(
                selectedCount = selectedShelves.size,
                onClose = onClearSelection,
            )
        },
        contextualToolbar = when {
            isBookContextualMode -> {
                {
                    SharedSelectionToolbar(
                        selectedCount = selectedIds.size,
                        onSelectAll = { onSelectAll(sortedSearchedBooks.mapTo(linkedSetOf()) { it.id }) },
                        onPin = { onToggleSelectedPins(selectedIds) },
                        onAddToShelf = { showAddToShelf = true },
                        onTag = { showTagDialog = true },
                        onShare = selectedIds.singleOrNull()?.let { id ->
                            state.libraryBooks.firstOrNull { it.id == id }
                                ?.takeIf { it.canExportOriginalFile() }
                                ?.let { book -> { onShareBook(book) } }
                        },
                        onExportAnnotations = selectedIds.singleOrNull()?.let { id ->
                            state.libraryBooks.firstOrNull { it.id == id }?.let { book -> { onExportAnnotations(book) } }
                        },
                        onInfo = selectedIds.singleOrNull()?.let { id ->
                            state.libraryBooks.firstOrNull { it.id == id }?.let { book -> { infoBook = book } }
                        },
                        onSave = selectedIds.singleOrNull()?.let { id ->
                            state.libraryBooks.firstOrNull { it.id == id }
                                ?.takeIf { it.canExportOriginalFile() }
                                ?.let { book -> { onSaveBook(book) } }
                        },
                        onDelete = { showDeleteBooks = true },
                        onClear = onClearSelection,
                    )
                }
            }
            isShelfContextualMode -> {
                {
                    SharedSelectionToolbar(
                        selectedCount = selectedShelves.size,
                        onSelectAll = null,
                        onPin = null,
                        onDelete = { showDeleteShelves = true },
                        onClear = onClearSelection,
                    )
                }
            }
            else -> null
        },
        normalTopBarActions = {
            if (pagerState.currentPage == 0) {
                IconButton(onClick = { showFilters = true; onFilterClick() }, modifier = Modifier.testTag("MobileLibraryFilter")) {
                    Icon(
                        Icons.Default.FilterList,
                        contentDescription = readerString("content_desc_filter", "Filter"),
                        tint = if (state.libraryFilters.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SharedMobileLibrarySortControl(
                    sortOrder = state.sortOrder,
                    labels = SortOrder.entries.associateWith { it.sharedMobileLabel() },
                    selectedContentDescription = readerString("content_desc_selected", "Selected"),
                    onSortOrderChange = onSortOrderChange,
                    icon = {
                        Icon(
                            Icons.Default.Sort,
                            contentDescription = readerString("content_desc_sort", "Sort"),
                            modifier = Modifier.size(20.dp),
                        )
                    },
                )
                IconButton(onClick = { onSearchActiveChange(true) }, modifier = Modifier.testTag("MobileLibrarySearch")) {
                    Icon(Icons.Default.Search, contentDescription = readerString("action_search", "Search"))
                }
            }
            IconButton(onClick = onSettingsClick, modifier = Modifier.testTag("MobileLibrarySettings")) {
                Icon(Icons.Default.Settings, contentDescription = readerString("settings", "Settings"))
            }
        },
        filterChips = {
            AnimatedVisibility(visible = state.libraryFilters.isActive && pagerState.currentPage == 0) {
                SharedMobileLibraryFilterChips(
                    filters = state.libraryFilters,
                    fileTypesLabel = readerString(
                        "filter_types",
                        "Types: %1\$s",
                        state.libraryFilters.fileTypes.joinToString { it.name },
                    ),
                    foldersLabel = readerString(
                        "filter_folders",
                        "Folders: %1\$s",
                        state.libraryFilters.sourceFolders.size,
                    ),
                    statusLabel = readerString(
                        "filter_status",
                        "Status: %1\$s",
                        state.libraryFilters.readStatus.sharedMobileLabel(),
                    ),
                    tagsLabel = readerString(
                        "filter_tags",
                        "Tags: %1\$s",
                        state.libraryFilters.tagIds.size,
                    ),
                    clearContentDescription = readerString("action_clear", "Clear"),
                    onRemoveFilters = onRemoveFilters,
                )
            }
        },
        pageContent = { page ->
            when (SharedMobileLibraryTab.entries.getOrNull(page)) {
                SharedMobileLibraryTab.BOOKS -> when (
                    mobileLibraryBooksState(sortedSearchedBooks.size, state.searchQuery)
                ) {
                    SharedMobileLibraryBooksState.CONTENT -> SharedMobileBookList(
                        books = sortedSearchedBooks,
                        selectedBookIds = state.selectedBookIds,
                        pinnedBookIds = state.pinnedLibraryBookIds,
                        downloadingBookIds = state.downloadingBookIds,
                        onOpenBook = { book ->
                            when (mobileBookTapIntent(selectedIds)) {
                                SharedMobileBookTapIntent.OPEN -> onOpenBook(book)
                                SharedMobileBookTapIntent.TOGGLE_SELECTION -> onLongPressBook(book)
                            }
                        },
                        onLongPressBook = onLongPressBook,
                        onTogglePinned = onTogglePinned,
                        empty = {},
                        modifier = Modifier.fillMaxSize()
                    )

                    SharedMobileLibraryBooksState.SEARCH_NO_RESULTS -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            readerString(
                                "no_results_found",
                                "No results found for \"%1\$s\"",
                                state.searchQuery.trim(),
                            )
                        )
                    }

                    SharedMobileLibraryBooksState.EMPTY_LIBRARY -> SharedMobileEmptyLibrary(
                        title = readerString("library_empty_title", "Your library is empty"),
                        message = readerString("library_empty_desc", "Select a PDF, EPUB, comic, or document to start reading."),
                        actionLabel = readerString("empty_select_file", "Select a File"),
                        onAction = onImportBooks,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                SharedMobileLibraryTab.SHELVES -> SharedMobileShelfList(
                    shelves = topLevelMobileShelves(state.shelves),
                    onOpenShelf = { shelf ->
                        when (mobileShelfTapIntent(selectedShelves)) {
                            SharedMobileShelfTapIntent.OPEN -> onOpenShelf(shelf)
                            SharedMobileShelfTapIntent.TOGGLE_SELECTION -> onLongPressShelf(shelf)
                        }
                    },
                    onLongPressShelf = { shelf ->
                        if (
                            shelf.type == ShelfType.MANUAL &&
                            shelf.id != "unshelved" &&
                            shouldSelectShelfOnLongPress(shelf.id, selectedShelves)
                        ) {
                            onLongPressShelf(shelf)
                        }
                    },
                    selectedShelfIds = state.selectedShelfIds,
                    modifier = Modifier.fillMaxSize()
                )

                SharedMobileLibraryTab.FOLDERS -> SharedMobileFolderSyncScreen(
                    folders = state.syncedFolders,
                    books = state.rawLibraryBooks,
                    isLoading = state.isRefreshing,
                    onAddFolder = onAddFolder,
                    onScanAll = onScanFolders,
                    onSyncMetadata = onSyncFolderMetadata,
                    onLocalSyncChange = onFolderLocalSyncChange,
                    onFileTypesChange = onFolderFileTypesChange,
                    onRemoveFolder = onRemoveFolder,
                    modifier = Modifier.fillMaxSize()
                )

                SharedMobileLibraryTab.CATALOGS -> {
                    val catalogModifier = Modifier.fillMaxSize()
                    if (opdsCoverContent == null) {
                        SharedOpdsScreen(
                            state = opdsState, localLibraryBooks = state.rawLibraryBooks,
                            onOpenCatalog = onOpenCatalog, onOpenFeedUrl = onOpenFeedUrl,
                            onNavigateBack = onOpdsNavigateBack, onSearch = onOpdsSearch,
                            onLoadNextPage = onOpdsLoadNextPage, onAddCatalog = onAddCatalog,
                            onUpdateCatalog = onUpdateCatalog, onRemoveCatalog = onRemoveCatalog,
                            onDeleteCatalogStreams = onDeleteCatalogStreams,
                            onDownloadBook = onDownloadOpdsBook, onReadBook = onOpenBook,
                            onStreamBook = onStreamOpdsBook, onClearError = onClearOpdsError,
                            onDownloadLocationChange = onOpdsDownloadLocationChange,
                            syncedFolders = state.syncedFolders,
                            mobileLayout = true, modifier = catalogModifier,
                        )
                    } else {
                        SharedOpdsScreen(
                            state = opdsState, localLibraryBooks = state.rawLibraryBooks,
                            onOpenCatalog = onOpenCatalog, onOpenFeedUrl = onOpenFeedUrl,
                            onNavigateBack = onOpdsNavigateBack, onSearch = onOpdsSearch,
                            onLoadNextPage = onOpdsLoadNextPage, onAddCatalog = onAddCatalog,
                            onUpdateCatalog = onUpdateCatalog, onRemoveCatalog = onRemoveCatalog,
                            onDeleteCatalogStreams = onDeleteCatalogStreams,
                            onDownloadBook = onDownloadOpdsBook, onReadBook = onOpenBook,
                            onStreamBook = onStreamOpdsBook, onClearError = onClearOpdsError,
                            onDownloadLocationChange = onOpdsDownloadLocationChange,
                            syncedFolders = state.syncedFolders,
                            coverContent = opdsCoverContent, mobileLayout = true, modifier = catalogModifier,
                        )
                    }
                }

                null -> Unit
            }
        },
    )

    if (showFilters) {
        SharedMobileLibraryFilterDialog(
            filters = state.libraryFilters.withCanonicalFolderFilterIdentities(state.syncedFolders),
            allTags = state.allTags,
            syncedFolders = state.syncedFolders,
            readableFileTypes = SharedFileCapabilities.readableTypesFor(platform),
            fileTypeLabels = FileType.entries.associateWith { SharedFileCapabilities.displayNameFor(it) },
            readStatusLabels = ReadStatusFilter.entries.associateWith { it.sharedMobileLabel() },
            labels = sharedMobileLibraryFilterLabels(),
            onApply = onRemoveFilters,
            onDismiss = { showFilters = false },
        )
    }
    if (showCreateShelf) {
        SharedMobileCreateShelfDialog(
            title = if (selectedIds.isEmpty()) {
                readerString("fab_new_shelf", "New shelf")
            } else {
                readerString("desktop_add_to_shelf", "Add selected books to shelf")
            },
            onDismiss = { showCreateShelf = false },
            onCreate = { name ->
                onCreateShelf(name, selectedIds)
                showCreateShelf = false
            }
        )
    }
    if (showAddToShelf) {
        SharedAddToShelfDialog(
            shelves = state.shelves.filter { it.type == ShelfType.MANUAL },
            onDismiss = { showAddToShelf = false },
            onCreateShelf = {
                showAddToShelf = false
                showCreateShelf = true
            },
            onShelvesSelected = { shelfIds ->
                onAddBooksToShelves(selectedIds, shelfIds)
                showAddToShelf = false
            },
        )
    }
    if (showDeleteBooks) {
        val containsFolderBooks = state.rawLibraryBooks.any {
            it.id in selectedIds && it.sourceFolder != null
        }
        SharedMobileDeleteConfirmationDialog(
            title = "Permanently delete ${selectedIds.size} selected book(s)?",
            body = if (containsFolderBooks) {
                "Warning: Some selected items are synced from a local folder. Proceeding will delete the actual files from your device storage.\n\nThis action cannot be undone."
            } else {
                "Permanently delete ${selectedIds.size} selected book(s)? This action cannot be undone."
            },
            confirmLabel = readerString("action_delete", "Delete"),
            emphasizeConfirm = containsFolderBooks,
            onDismiss = { showDeleteBooks = false },
            onConfirm = {
                onDeleteBooks(selectedIds)
                showDeleteBooks = false
            }
        )
    }
    if (showDeleteShelves) {
        SharedMobileDeleteConfirmationDialog(
            title = readerString("dialog_delete_shelves_title", "Delete shelves?"),
            body = "Delete ${selectedShelves.size} selected shelf/shelves? Books will remain in the library.",
            confirmLabel = readerString("action_delete", "Delete"),
            onDismiss = { showDeleteShelves = false },
            onConfirm = {
                onDeleteShelves(selectedShelves)
                showDeleteShelves = false
            }
        )
    }
    infoBook?.let { book ->
        SharedBookInfoDialog(
            book = book,
            knownTags = state.allTags,
            formattedAddedDate = formatSharedMobileBookInfoDateTime(book.timestamp),
            formattedModifiedDate = book.fileContentModifiedTimestamp
                .takeIf { it > 0L }
                ?.let(::formatSharedMobileBookInfoDateTime),
            displayLocation = mobileBookInfoDisplayLocation(
                book,
                opdsLabel = readerString("source_opds", "Source: OPDS Stream"),
                inAppLabel = readerString("source_in_app", "In-App Storage"),
            ),
            onRequestCover = onImportCover,
            externallySelectedCoverPath = importedCoverPath,
            onDismiss = { infoBook = null },
            onSave = {
                onUpdateBook(it)
                infoBook = null
            },
            onRestore = {
                onUpdateBook(it)
                infoBook = null
            }
        )
    }
    if (showTagDialog) {
        SharedMobileTagSheet(
            allTags = state.allTags,
            selectedBookIds = selectedIds,
            books = state.rawLibraryBooks,
            onCreateAndAssign = { name -> onCreateAndAssignTag(selectedIds, name) },
            onToggleTag = { tagId, assign -> onToggleTagForBooks(selectedIds, tagId, assign) },
            onDeleteTag = onDeleteTag,
            onDismiss = { showTagDialog = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedMobileShelfDetail(
    shelf: Shelf,
    libraryBooks: List<BookItem>,
    shelves: List<Shelf>,
    knownTags: List<Tag>,
    sortOrder: SortOrder,
    selectedBookIds: Set<String>,
    pinnedBookIds: Set<String>,
    downloadingBookIds: Set<String>,
    onBack: () -> Unit,
    onOpenChildShelf: (Shelf) -> Unit,
    onOpenBook: (BookItem) -> Unit,
    onLongPressBook: (BookItem) -> Unit,
    onTogglePinned: (BookItem) -> Unit,
    onClearSelection: () -> Unit,
    onSortOrderChange: (SortOrder) -> Unit,
    onCreateAndAssignTag: (Set<String>, String) -> Unit,
    onToggleTagForBooks: (Set<String>, String, Boolean) -> Unit,
    onDeleteTag: (String) -> Unit,
    onUpdateBook: (BookItem) -> Unit,
    onSaveBook: (BookItem) -> Unit,
    onShareBook: (BookItem) -> Unit,
    onExportAnnotations: (BookItem) -> Unit,
    onImportCover: () -> Unit,
    importedCoverPath: String?,
    onRemoveBooks: (Set<String>) -> Unit,
    onAddBooks: (Set<String>) -> Unit,
    onRenameShelf: (String) -> Unit,
    onDeleteShelf: () -> Unit,
    initialIsAddingBooks: Boolean,
    initialAddBooksSource: AddBooksSource,
    onAddingBooksStateChange: (Boolean, AddBooksSource) -> Unit,
    modifier: Modifier = Modifier,
    breadcrumbEntries: List<SharedShelfBreadcrumbEntry> = emptyList(),
    homeContentDescription: String = "",
    onBreadcrumbNavigate: (SharedShelfBreadcrumbEntry) -> Unit = {},
) {
    var infoBook by remember { mutableStateOf<BookItem?>(null) }
    var showTagDialog by remember { mutableStateOf(false) }
    var showRemoveBooks by remember { mutableStateOf(false) }
    var isAddingBooks by remember(shelf.id) { mutableStateOf(initialIsAddingBooks) }
    var addBooksSource by remember(shelf.id) { mutableStateOf(initialAddBooksSource) }
    var booksSelectedForAdding by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var isSearchActive by remember(shelf.id) { mutableStateOf(false) }
    var searchQuery by remember(shelf.id) { mutableStateOf("") }
    val shelfSearchFocusRequester = remember(shelf.id) { FocusRequester() }
    var showRenameShelf by remember { mutableStateOf(false) }
    var showDeleteShelf by remember { mutableStateOf(false) }
    val selectedShelfBooks = shelf.directBooks.filter { it.id in selectedBookIds }
    val normalizedQuery = searchQuery.trim()
    val childShelves = remember(shelves, shelf.childShelfIds) {
        shelf.childShelfIds.mapNotNull { childId -> shelves.firstOrNull { it.id == childId } }
    }
    val visibleChildShelves = remember(childShelves, normalizedQuery) {
        if (normalizedQuery.isBlank()) {
            childShelves
        } else {
            childShelves.filter { child ->
                child.name.contains(normalizedQuery, ignoreCase = true) ||
                    child.books.filteredSharedMobileBooks(normalizedQuery).isNotEmpty()
            }
        }
    }
    val visibleBooks = remember(shelf.directBooks, normalizedQuery) {
        shelf.directBooks.filteredSharedMobileBooks(normalizedQuery)
    }
    LaunchedEffect(isSearchActive, shelf.id) {
        if (isSearchActive) shelfSearchFocusRequester.requestFocus()
    }
    if (isAddingBooks) {
        SharedMobileAddBooksToShelfScreen(
            shelf = shelf,
            libraryBooks = libraryBooks,
            shelves = shelves,
            source = addBooksSource,
            sortOrder = sortOrder,
            selectedBookIds = booksSelectedForAdding,
            downloadingBookIds = downloadingBookIds,
            onSourceChange = {
                addBooksSource = it
                booksSelectedForAdding =
                    mobileAddBooksSelectionAfterSourceChange(booksSelectedForAdding)
                onAddingBooksStateChange(true, it)
            },
            onSortOrderChange = onSortOrderChange,
            onToggleBook = { id ->
                booksSelectedForAdding = if (id in booksSelectedForAdding) {
                    booksSelectedForAdding - id
                } else {
                    booksSelectedForAdding + id
                }
            },
            onBack = {
                isAddingBooks = false
                booksSelectedForAdding = emptySet()
                onAddingBooksStateChange(false, AddBooksSource.UNSHELVED)
            },
            onAddSelectedBooks = {
                onAddBooks(booksSelectedForAdding)
                isAddingBooks = false
                booksSelectedForAdding = emptySet()
                onAddingBooksStateChange(false, AddBooksSource.UNSHELVED)
            },
            modifier = modifier,
        )
        return
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            if (selectedShelfBooks.isNotEmpty()) {
                SharedSelectionTopBar(
                    selectedCount = selectedShelfBooks.size,
                    onClose = onClearSelection,
                )
            } else if (isSearchActive) {
                TopAppBar(
                    title = {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text(readerString("search_placeholder", "Search title or author…")) },
                            singleLine = true,
                            trailingIcon = if (searchQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = readerString("content_desc_clear_query", "Clear query"))
                                    }
                                }
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(shelfSearchFocusRequester),
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                isSearchActive = false
                                searchQuery = ""
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = readerString("content_desc_close_search", "Close search"))
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(shelf.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (shelf.type == ShelfType.FOLDER && shelf.childShelfCount > 0) {
                                    "${shelf.childShelfCount} folder${if (shelf.childShelfCount == 1) "" else "s"} · ${shelf.directBookCount} book${if (shelf.directBookCount == 1) "" else "s"}"
                                } else {
                                    "${shelf.bookCount} book${if (shelf.bookCount == 1) "" else "s"}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        Box {
                            TextButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.Default.Sort, contentDescription = readerString("content_desc_sort", "Sort"))
                                Spacer(Modifier.width(8.dp))
                                Text(sortOrder.sharedMobileLabel())
                            }
                            SharedDropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                            ) {
                                SortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = { Text(order.sharedMobileLabel()) },
                                        onClick = {
                                            onSortOrderChange(order)
                                            showSortMenu = false
                                        },
                                        trailingIcon = if (order == sortOrder) {
                                            { Icon(Icons.Default.Check, contentDescription = null) }
                                        } else {
                                            null
                                        },
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { isSearchActive = true }) {
                            Icon(Icons.Default.Search, contentDescription = readerString("content_desc_search_shelf", "Search shelf"))
                        }
                        if (shelf.type == ShelfType.MANUAL && shelf.id != "unshelved") {
                            Box {
                                IconButton(onClick = { showMoreMenu = true }) {
                                    Icon(Icons.Default.MoreVert, contentDescription = readerString("content_desc_more_options", "More options"))
                                }
                                SharedDropdownMenu(
                                    expanded = showMoreMenu,
                                    onDismissRequest = { showMoreMenu = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(readerString("menu_rename_shelf", "Rename shelf")) },
                                        onClick = {
                                            showMoreMenu = false
                                            showRenameShelf = true
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(readerString("menu_delete_shelf", "Delete shelf")) },
                                        onClick = {
                                            showMoreMenu = false
                                            showDeleteShelf = true
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            if (shelf.type == ShelfType.MANUAL && shelf.id != "unshelved" && selectedShelfBooks.isEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = {
                        isAddingBooks = true
                        addBooksSource = AddBooksSource.UNSHELVED
                        booksSelectedForAdding = emptySet()
                        onAddingBooksStateChange(true, AddBooksSource.UNSHELVED)
                    },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text(readerString("fab_add_books", "Add books")) },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
        Column(Modifier.fillMaxSize()) {
            if (breadcrumbEntries.size > 1 && normalizedQuery.isBlank()) {
                SharedMobileShelfBreadcrumb(
                    entries = breadcrumbEntries,
                    onNavigate = onBreadcrumbNavigate,
                    homeContentDescription = homeContentDescription,
                    modifier = Modifier.padding(horizontal = 16.dp).padding(top = 4.dp),
                )
            }
            if (visibleChildShelves.isEmpty() && visibleBooks.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (normalizedQuery.isBlank()) {
                        readerString("shelf_empty", "This shelf is empty")
                    } else {
                        readerString("no_results_found", "No results found for \"%1\$s\"", normalizedQuery)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                if (visibleChildShelves.isNotEmpty()) {
                    if (shelf.type == ShelfType.FOLDER) {
                        item("folder_section") {
                            Text(
                                readerString("section_folders", "Folders"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(visibleChildShelves, key = { "child_${it.id}" }) { child ->
                        SharedMobileShelfRow(
                            shelf = child,
                            selected = false,
                            onClick = { onOpenChildShelf(child) },
                            onLongClick = {},
                        )
                    }
                }
                if (visibleBooks.isNotEmpty() && shelf.type == ShelfType.FOLDER && visibleChildShelves.isNotEmpty()) {
                    item("file_section") {
                        Text(
                            readerString("section_files", "Files"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(visibleBooks, key = { "book_${it.id}" }) { book ->
                    SharedMobileLibraryListItem(
                        book = book,
                        selected = book.id in selectedBookIds,
                        pinned = book.id in pinnedBookIds,
                        downloading = book.id in downloadingBookIds,
                        onClick = {
                            when (mobileBookTapIntent(selectedBookIds)) {
                                SharedMobileBookTapIntent.OPEN -> onOpenBook(book)
                                SharedMobileBookTapIntent.TOGGLE_SELECTION -> onLongPressBook(book)
                            }
                        },
                        onLongClick = {
                            if (shouldSelectBookOnLongPress(book.id, selectedBookIds)) {
                                onLongPressBook(book)
                            }
                        },
                        onTogglePinned = { onTogglePinned(book) },
                    )
                }
                }
            }
        }
            // Removing books from a shelf is the shelf's own delete, so the icon stays the same
            // even though the book survives it.
            if (selectedShelfBooks.isNotEmpty()) {
                SharedSelectionToolbar(
                    selectedCount = selectedShelfBooks.size,
                    onSelectAll = null,
                    onPin = null,
                    onTag = { showTagDialog = true },
                    onInfo = selectedShelfBooks.singleOrNull()?.let { book -> { infoBook = book } },
                    onSave = selectedShelfBooks.singleOrNull()
                        ?.takeIf { it.canExportOriginalFile() }
                        ?.let { book -> { onSaveBook(book) } },
                    onShare = selectedShelfBooks.singleOrNull()
                        ?.takeIf { it.canExportOriginalFile() }
                        ?.let { book -> { onShareBook(book) } },
                    onExportAnnotations = selectedShelfBooks.singleOrNull()?.let { book -> { onExportAnnotations(book) } },
                    onDelete = { showRemoveBooks = true },
                    onClear = onClearSelection,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp),
                )
            }
        }
    }
    if (showRemoveBooks) {
        SharedMobileDeleteConfirmationDialog(
            title = readerString("dialog_remove_from_shelf", "Remove from shelf?"),
            body = "Remove ${selectedShelfBooks.size} selected book(s) from \"${shelf.name}\"? The books will remain in the library.",
            onDismiss = { showRemoveBooks = false },
            onConfirm = {
                onRemoveBooks(selectedShelfBooks.mapTo(mutableSetOf()) { it.id })
                showRemoveBooks = false
            },
        )
    }
    if (showRenameShelf) {
        SharedMobileCreateShelfDialog(
            title = readerString("dialog_rename_shelf", "Rename shelf"),
            initialName = shelf.name,
            confirmLabel = readerString("action_rename", "Rename"),
            onDismiss = { showRenameShelf = false },
            onCreate = { name ->
                onRenameShelf(name)
                showRenameShelf = false
            },
        )
    }
    if (showDeleteShelf) {
        SharedMobileDeleteConfirmationDialog(
            title = readerString("dialog_delete_shelf", "Delete shelf?"),
            body = readerString(
                "dialog_delete_shelf_desc",
                "Are you sure you want to delete \"%1\$s\"? All books will be moved to Unshelved.",
                shelf.name,
            ),
            confirmLabel = readerString("action_delete", "Delete"),
            onDismiss = { showDeleteShelf = false },
            onConfirm = {
                onDeleteShelf()
                showDeleteShelf = false
            },
        )
    }
    if (showTagDialog) {
        SharedMobileTagSheet(
            allTags = knownTags,
            selectedBookIds = selectedShelfBooks.mapTo(mutableSetOf()) { it.id },
            books = selectedShelfBooks,
            onCreateAndAssign = { name ->
                onCreateAndAssignTag(selectedShelfBooks.mapTo(mutableSetOf()) { it.id }, name)
            },
            onToggleTag = { tagId, assign ->
                onToggleTagForBooks(
                    selectedShelfBooks.mapTo(mutableSetOf()) { it.id },
                    tagId,
                    assign,
                )
            },
            onDeleteTag = onDeleteTag,
            onDismiss = { showTagDialog = false },
        )
    }
    infoBook?.let { book ->
        SharedBookInfoDialog(
            book = book,
            knownTags = knownTags,
            formattedAddedDate = formatSharedMobileBookInfoDateTime(book.timestamp),
            formattedModifiedDate = book.fileContentModifiedTimestamp
                .takeIf { it > 0L }
                ?.let(::formatSharedMobileBookInfoDateTime),
            displayLocation = mobileBookInfoDisplayLocation(
                book,
                opdsLabel = readerString("source_opds", "Source: OPDS Stream"),
                inAppLabel = readerString("source_in_app", "In-App Storage"),
            ),
            onRequestCover = onImportCover,
            externallySelectedCoverPath = importedCoverPath,
            onDismiss = { infoBook = null },
            onSave = {
                onUpdateBook(it)
                infoBook = null
            },
            onRestore = {
                onUpdateBook(it)
                infoBook = null
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedMobileAddBooksToShelfScreen(
    shelf: Shelf,
    libraryBooks: List<BookItem>,
    shelves: List<Shelf>,
    source: AddBooksSource,
    sortOrder: SortOrder,
    selectedBookIds: Set<String>,
    downloadingBookIds: Set<String>,
    onSourceChange: (AddBooksSource) -> Unit,
    onSortOrderChange: (SortOrder) -> Unit,
    onToggleBook: (String) -> Unit,
    onBack: () -> Unit,
    onAddSelectedBooks: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSortMenu by remember { mutableStateOf(false) }
    val availableBooks = remember(libraryBooks, shelves, shelf.id, source, sortOrder) {
        sortBooks(
            booksAvailableForShelfAddition(libraryBooks, shelves, shelf.id, source),
            sortOrder,
        )
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(readerString("add_to_shelf", "Add to %1\$s", shelf.name)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = readerString("action_back", "Back"))
                        }
                    },
                    actions = {
                        Box {
                            TextButton(onClick = { showSortMenu = true }) {
                                Icon(Icons.Default.Sort, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(sortOrder.sharedMobileLabel())
                            }
                            SharedDropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                            ) {
                                SortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = { Text(order.sharedMobileLabel()) },
                                        onClick = {
                                            onSortOrderChange(order)
                                            showSortMenu = false
                                        },
                                        trailingIcon = if (order == sortOrder) {
                                            { Icon(Icons.Default.Check, contentDescription = null) }
                                        } else {
                                            null
                                        },
                                    )
                                }
                            }
                        }
                    },
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AddBooksSource.entries.forEach { candidate ->
                        FilterChip(
                            selected = candidate == source,
                            onClick = { onSourceChange(candidate) },
                            label = {
                                Text(
                                    when (candidate) {
                                        AddBooksSource.UNSHELVED -> readerString("add_books_source_unshelved", "Unshelved")
                                        AddBooksSource.ALL_BOOKS -> readerString("add_books_source_all_books", "All books")
                                    }
                                )
                            },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (selectedBookIds.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onAddSelectedBooks,
                    icon = { Icon(Icons.Default.Check, contentDescription = null) },
                    text = { Text(readerString("fab_add_count", "Add (%1\$d)", selectedBookIds.size)) },
                )
            }
        },
    ) { padding ->
        if (availableBooks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (source == AddBooksSource.UNSHELVED) {
                        readerString("no_unshelved_books", "No unshelved books")
                    } else {
                        readerString("all_books_in_shelf", "All books are already in this shelf")
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        } else {
            SharedMobileBookList(
                books = availableBooks,
                selectedBookIds = selectedBookIds,
                pinnedBookIds = emptySet(),
                downloadingBookIds = downloadingBookIds,
                onOpenBook = { onToggleBook(it.id) },
                onLongPressBook = { onToggleBook(it.id) },
                onTogglePinned = {},
                empty = {},
                modifier = Modifier.fillMaxSize().padding(padding),
            )
        }
    }
}

internal fun <T> Set<T>.toggleMember(value: T): Set<T> = if (value in this) this - value else this + value

@Composable
private fun SharedMobileCreateShelfDialog(
    title: String,
    initialName: String = "",
    fieldLabel: String = "Shelf name",
    confirmLabel: String = "Create",
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(fieldLabel) },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name) }, enabled = name.isNotBlank()) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(readerString("action_cancel", "Cancel")) } }
    )
}

@Composable
private fun SharedMobileDeleteConfirmationDialog(
    title: String,
    body: String,
    confirmLabel: String = "Remove",
    emphasizeConfirm: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (emphasizeConfirm) {
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.textButtonColors()
                },
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(readerString("action_cancel", "Cancel")) } }
    )
}

enum class SharedMobileLibraryTab {
    BOOKS,
    SHELVES,
    FOLDERS,
    CATALOGS,
}

@Composable
private fun SharedMobileLibraryTab.sharedMobileLabel(): String = when (this) {
    SharedMobileLibraryTab.BOOKS -> readerString("tab_all_books", "All Books")
    SharedMobileLibraryTab.SHELVES -> readerString("tab_shelves", "Shelves")
    SharedMobileLibraryTab.FOLDERS -> readerString("tab_folders", "Folders")
    SharedMobileLibraryTab.CATALOGS -> readerString("tab_catalogs", "Catalogs")
}

/** Default English labels for the shared library filter dialog. */
@Composable
private fun sharedMobileLibraryFilterLabels(): SharedMobileLibraryFilterLabels {
    return SharedMobileLibraryFilterLabels(
        title = readerString("filter_library", "Filter library"),
        fileType = readerString("filter_file_type", "File type"),
        sourceFolder = readerString("filter_source_folder", "Source folder"),
        inAppStorage = readerString("filter_in_app_storage", "In-app storage"),
        readStatus = readerString("filter_read_status", "Reading status"),
        tags = readerString("section_tags", "Tags"),
        clearAll = readerString("clear_all", "Clear all"),
        apply = readerString("action_apply", "Apply"),
    )
}
