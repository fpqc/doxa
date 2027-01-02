package io.github.fpqc.doxa

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel as libraryViewModel
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.AudiobookImporter
import io.github.fpqc.doxa.audiobook.AudiobookController
import io.github.fpqc.doxa.audiobook.BookTtsAudiobookController
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchBookResult
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerAppearance
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerDestination
import io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination
import io.github.fpqc.doxa.shared.ui.SharedAnnotationExportFormatDialog
import io.github.fpqc.doxa.shared.ui.sharedAnnotationExportFormatOptions
import io.github.fpqc.doxa.shared.ui.activeFilterCount
import io.github.fpqc.doxa.shared.ui.matchesMobileUnifiedLibraryFilter
import io.github.fpqc.doxa.shared.ui.mobileUnifiedContinueReadingBook
import io.github.fpqc.doxa.shared.withPinnedFirst
import kotlinx.coroutines.launch

internal typealias UnifiedLibrarySection = io.github.fpqc.doxa.shared.ui.MobileUnifiedLibrarySection
internal typealias UnifiedLibraryFilter = io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryFilter

// Document providers disagree about MP4 containers with artwork or chapter tracks.
// Keep the filename gate in the importer even when the picker allows any MIME type.
internal fun libraryImportMimeTypes(strict: Boolean, audiobooksOnly: Boolean): Array<String> {
    if (!strict) return arrayOf("*/*")
    val audio = arrayOf("audio/*", "video/mp4", "application/mp4", "application/x-m4b", "application/octet-stream")
    return if (audiobooksOnly) audio else (MainViewModel.SUPPORTED_MIME_TYPES + audio).distinct().toTypedArray()
}

@Composable
internal fun ShelfDraftLifetime(
    navController: NavHostController,
    draft: LibraryShelves.AddDraft,
    targetVisible: Boolean,
    onCancel: (LibraryShelves.AddDraft) -> Unit,
) {
    if (!targetVisible) {
        LaunchedEffect(draft.session) { onCancel(draft) }
        return
    }
    // Recreating the composition removes the listener without dismissing the picker.
    DisposableEffect(navController, draft.session) {
        val listener = androidx.navigation.NavController.OnDestinationChangedListener { _, destination, _ ->
            if (SharedMobileAppDestination.fromRoute(destination.route) != SharedMobileAppDestination.MAIN) {
                onCancel(draft)
            }
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    if (draft.failed) {
        val context = LocalContext.current
        LaunchedEffect(draft.session) {
            android.widget.Toast.makeText(context, R.string.error_shelf_add_books, android.widget.Toast.LENGTH_LONG).show()
        }
    }
}

/** Android library, shelves, listening and import destinations. */
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun UnifiedLibraryScreen(
    viewModel: MainViewModel,
    navController: NavHostController,
    widthSizeClass: WindowWidthSizeClass,
    audiobookController: AudiobookController,
    listenTtsController: BookTtsAudiobookController,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val accountDrawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val cloudLibraryDemo = remember(scope) { CloudLibraryDemo(scope) }
    val sftp = viewModel.sftp
    val catalog = sftp?.catalog?.collectAsStateWithLifecycle()?.value
    val downloadedBookIds = remember(catalog) { catalog?.downloadedIds().orEmpty() }
    if (sftp != null) SftpDialogs(sftp)
    val listening = rememberLibraryListening(viewModel, audiobookController)
    val section = UnifiedLibrarySection.fromPersisted(uiState.unifiedLibrarySection)
    val homeScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val collection = rememberCollectionQuery()
    val dialogs = rememberLibraryDialogs()
    val canPullToSync = io.github.fpqc.doxa.shared.ui.canPullToSyncLibrary(
        cloudSyncEnabled = false,
        foldersWithLocalSyncEnabled = uiState.syncedFolders.map { it.localSyncEnabled },
    )
    val imports = rememberLibraryImportPickers(viewModel, uiState.useStrictFileFilter)
    val originals = libraryViewModel<LibraryOriginalPicker>()
    LibraryExports(viewModel, originals)
    val marks = remember(context) { LibraryMarks(context) }
    LaunchedEffect(uiState.rawLibraryFiles, marks.values) { marks.resumeReading(uiState.rawLibraryFiles) }
    val selectedItems = uiState.contextualActionItems.toList()
    val projection = collection.project(viewModel, uiState, section, marks, downloadedBookIds)
    val path = rememberLibraryPath(viewModel, navController, uiState, section, collection)

    // Material drawers are leading by default. Mirroring only the outer drawer
    // makes this account surface open from the right while the app content stays LTR.
    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalCloudLibraryDemo provides cloudLibraryDemo,
        LocalSftp provides sftp,
        LocalDownloadedIds provides downloadedBookIds,
    ) {
        ModalNavigationDrawer(
            drawerState = accountDrawerState,
            drawerContent = {
                LibraryDrawer(navController, accountDrawerState) { dialogs.showAboutDialog = true }
            }
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                val sectionStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                io.github.fpqc.doxa.shared.ui.SharedAndroidUnifiedScaffold(
                    section = section,
                    showingShelf = path.isViewingShelf,
                    importDescription = stringResource(R.string.unified_library_import),
                    addAudiobookDescription = stringResource(R.string.listen_add),
                    newShelfLabel = stringResource(R.string.fab_new_shelf),
                    showFloatingActionButton = selectedItems.isEmpty(),
                    onImport = imports::books,
                    onAddAudiobook = { dialogs.showAudiobookAddSheet = true },
                    onNewShelf = viewModel.shelves::showCreateShelfDialog,
                    canPullToSync = (canPullToSync || sftp?.remote?.state != null) && !cloudLibraryDemo.enabled,
                    isRefreshing = uiState.isRefreshing || sftp?.client?.refreshing == true,
                    onRefresh = {
                        if (sftp?.connected == true) sftp.client.pullInventory()
                        else if (sftp?.remote?.state != null) sftp.requireSignIn()
                        if (canPullToSync) viewModel.refreshLibrary()
                    },
                    reduceMotion = rememberReaderMotionPolicy().reduceMotion,
                    bottomBar = {
                        LibraryBottomControls(viewModel, navController, uiState, selectedItems, section,
                            dialogs, path, projection, listening, originals, marks)
                    },
                    topBar = {
                        LibraryTopControls(viewModel, uiState, selectedItems, section, dialogs, path, collection) {
                            scope.launch { accountDrawerState.open() }
                        }
                    },
                    sectionContent = { displayedSection, padding ->
                        sectionStates.SaveableStateProvider(displayedSection.name) {
                            LibraryDestination(viewModel, widthSizeClass, displayedSection, padding, uiState, dialogs,
                                path, collection, projection, imports, listening, homeScroll)
                        }
                    },
                )
            }
        }
    }

    // Register after section handlers so Back closes the menu before changing the screen beneath it.
    BackHandler(enabled = accountDrawerState.isOpen || accountDrawerState.targetValue == DrawerValue.Open) {
        scope.launch { accountDrawerState.close() }
    }

    dialogs.Show(viewModel, uiState, imports, listening, audiobookController, listenTtsController)
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun LibraryBottomControls(
    viewModel: MainViewModel,
    navController: NavHostController,
    uiState: ReaderScreenState,
    selectedItems: List<RecentFileItem>,
    section: UnifiedLibrarySection,
    dialogs: LibraryDialogs,
    path: LibraryPath,
    projection: LibraryProjection,
    listening: LibraryListening,
    originals: LibraryOriginalPicker,
    marks: LibraryMarks,
) {
    val focusManager = LocalFocusManager.current
    LibraryBottomArea(miniPlayer = {
        listening.MiniPlayer(uiState)
    }) {
        if (selectedItems.isEmpty()) {
            LibraryBottomNavigation(
                section = section,
                onSelect = {
                    focusManager.clearFocus()
                    if (section != it && path.draft != null) viewModel.shelves.cancelAdding(path.draft)
                    viewModel.setUnifiedLibrarySection(it.persistedValue)
                },
                onAppearance = { appearance ->
                    when (appearance) {
                        io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerAppearance.THEME ->
                            dialogs.showThemeSheet = true
                        io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerAppearance.SETTINGS ->
                            navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.SETTINGS)
                        io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerAppearance.FONTS ->
                            navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.FONTS)
                        io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerAppearance.AI ->
                            navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.AI_SETTINGS)
                    }
                },
            )
        } else {
            LibrarySelectionBar(
                viewModel, uiState, selectedItems, path.selectedShelfId.takeIf { path.isViewingShelf },
                originals, marks,
                selectAll = {
                    val visible = when (section) {
                        UnifiedLibrarySection.LIBRARY -> projection.books
                        UnifiedLibrarySection.SHELVES -> uiState.visibleShelfBooks(path.selectedShelfId)
                        UnifiedLibrarySection.TAGS -> path.tagShelf?.directBooks.orEmpty()
                        else -> null
                    }
                    viewModel.selectAllLibraryFiles(visible)
                },
                showInfo = { dialogs.selectedBookForInfo = it },
                export = { dialogs.showAnnotationExportFormatDialogFor = it },
            )
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun LibraryTopControls(
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    selectedItems: List<RecentFileItem>,
    section: UnifiedLibrarySection,
    dialogs: LibraryDialogs,
    path: LibraryPath,
    collection: CollectionQuery,
    openDrawer: () -> Unit,
) {
    val openTabs = rememberLibraryTabs(uiState)
    if (selectedItems.isNotEmpty()) {
        // The count and the way out stay up here; everything that acts on the
        // selection is within thumb reach at the bottom of the screen.
        io.github.fpqc.doxa.shared.ui.SharedSelectionTopBar(
            selectedCount = selectedItems.size,
            onClose = viewModel::clearContextualAction,
        )
    } else {
        UnifiedLibraryTopBar(
            section = section,
            selectedShelf = path.selectedShelfId?.takeIf { path.isViewingShelf }?.let { id -> uiState.shelves.find { it.id == id } },
            onBackFromShelf = path.navigateBack,
            titleOverride = if (section == UnifiedLibrarySection.TAGS) path.tagShelf?.name else null,
            uiState = uiState,
            onAccountClick = openDrawer,
            searchQuery = if (section == UnifiedLibrarySection.LIBRARY) collection.query else null,
            onSearchQueryChange = { collection.query = it },
            searchInsideFiles = uiState.libraryState.searchInsideFiles,
            onSearchInsideFilesChange = viewModel::setSearchInsideFiles,
            openTabs = openTabs,
            onOpenTabSelected = viewModel::switchTab,
            onOpenTabClosed = viewModel::closeTabFromLibrary,
            onTabOrderCommitted = viewModel::reorderTabs,
            onCloseAllTabs = if (openTabs.size > 1) {
                { dialogs.showCloseAllTabsDialog = true }
            } else {
                null
            },
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun LibraryDestination(
    viewModel: MainViewModel,
    widthSizeClass: WindowWidthSizeClass,
    displayedSection: UnifiedLibrarySection,
    padding: androidx.compose.foundation.layout.PaddingValues,
    uiState: ReaderScreenState,
    dialogs: LibraryDialogs,
    path: LibraryPath,
    collection: CollectionQuery,
    projection: LibraryProjection,
    imports: LibraryImportPickers,
    listening: LibraryListening,
    homeScroll: androidx.compose.foundation.lazy.LazyListState,
) {
    when (displayedSection) {
        UnifiedLibrarySection.HOME -> ReadingHome(
            uiState = uiState,
            state = homeScroll,
            onLibrary = { viewModel.setUnifiedLibrarySection(UnifiedLibrarySection.LIBRARY.persistedValue) },
            onBookClick = { viewModel.onRecentFileClicked(it) },
            onBookLongClick = viewModel::onRecentItemLongPress,
            modifier = Modifier.padding(padding),
        )
        UnifiedLibrarySection.LIBRARY -> collection.Content(projection, viewModel, uiState, padding, widthSizeClass)
        UnifiedLibrarySection.AUDIOBOOKS -> listening.Section(uiState, padding) {
            dialogs.showAudiobookAddSheet = true
        }
        UnifiedLibrarySection.SHELVES -> LibraryShelfPanel(
            viewModel, uiState, padding, widthSizeClass, path.draft, path.shelfBeingAddedTo,
            path.selectedShelfId, { path.selectedShelfId = it }, path.navigateBack,
        )
        UnifiedLibrarySection.TAGS -> LibraryTags(viewModel, uiState, padding, path.tagShelf, widthSizeClass) { path.selectedTagId = it }
        UnifiedLibrarySection.FOLDERS -> UnifiedFoldersSection(
            modifier = Modifier.padding(padding),
            folders = uiState.syncedFolders,
            allRecentFiles = uiState.rawLibraryFiles,
            isLoading = uiState.isLoading,
            onAddFolder = imports::folder,
            onScan = viewModel.folders::scanSyncedFolder,
            onSyncMetadata = viewModel.folders::syncFolderMetadata,
            onToggleLocalSync = viewModel.folders::setFolderLocalSyncEnabled,
            onEditFolderFilters = viewModel.folders::updateFolderFilters,
            onRemove = viewModel.folders::removeSyncedFolder,
        )
        UnifiedLibrarySection.CATALOGS -> if (!BuildConfig.IS_OFFLINE) LibraryCatalogs(viewModel, uiState, padding)
    }
}

@Composable
private fun rememberLibraryTabs(uiState: ReaderScreenState) = remember(
    uiState.textOpenTabs,
    uiState.openTabs,
    uiState.tabState,
    uiState.usePdfFileNameAsDisplayName,
) {
    uiState.homeOpenTabs()
}

private class LibraryPath(
    shelf: androidx.compose.runtime.MutableState<String?>,
    tag: androidx.compose.runtime.MutableState<String?>,
    val isViewingShelf: Boolean,
    val tagShelf: Shelf?,
    val draft: LibraryShelves.AddDraft?,
    val shelfBeingAddedTo: Shelf?,
    val navigateBack: () -> Unit,
) {
    var selectedShelfId by shelf
    var selectedTagId by tag
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun rememberLibraryPath(
    viewModel: MainViewModel,
    navController: NavHostController,
    uiState: ReaderScreenState,
    section: UnifiedLibrarySection,
    collection: CollectionQuery,
): LibraryPath {
    val shelf = rememberSaveable { mutableStateOf<String?>(null) }
    val tag = rememberSaveable { mutableStateOf<String?>(null) }
    var selectedShelfId by shelf
    var selectedTagId by tag
    // Selection actions are shelf-scoped while a shelf is open in the Shelves section: delete
    // removes from that shelf instead of deleting the book.
    val isViewingShelf = section == UnifiedLibrarySection.SHELVES && selectedShelfId != null

    fun navigateShelfUp() {
        val parentId = selectedShelfId?.let { id -> uiState.shelves.find { it.id == id } }?.parentShelfId
        selectedShelfId = parentId
    }

    val inTagDetail = section == UnifiedLibrarySection.TAGS && selectedTagId != null
    val tagShelf by remember(selectedTagId, uiState.allTags, uiState.rawLibraryFiles, uiState.sortOrder) {
        visibleTagShelf(selectedTagId, uiState.allTags, uiState.rawLibraryFiles, uiState.sortOrder)
    }
    val draft = viewModel.shelves.addDraft
    val shelfBeingAddedTo = draft?.let { active ->
        if (isViewingShelf) uiState.shelves.firstOrNull { it.id == selectedShelfId && it.id == active.shelfId } else null
    }
    if (draft != null) {
        ShelfDraftLifetime(navController, draft, shelfBeingAddedTo != null, viewModel.shelves::cancelAdding)
    }
    val navigateBack = {
        when {
            draft != null -> viewModel.shelves.cancelAdding(draft)
            inTagDetail -> selectedTagId = null
            else -> navigateShelfUp()
        }
    }

    val focusManager = LocalFocusManager.current
    // Keyboard visibility as state: back dismisses the IME first (keeping
    // the query + results) so there is a way to hide the keyboard without
    // leaving search. Reads the IME inset directly so no shared-API change
    // is needed; dialogs still win because they register back later (LIFO).
    val isKeyboardOpen = WindowInsets.isImeVisible
    // System back unwinds library layers innermost-first: selection, then an
    // open keyboard, then an active Library search (query + results), then shelf
    // navigation. Search must clear before shelf-up so a filtered shelf view
    // doesn't pop away with the query still applied underneath.
    val backAction = nextLibraryBackAction(
        hasSelection = uiState.contextualActionItems.isNotEmpty(),
        isKeyboardOpen = isKeyboardOpen,
        isSearchActive = section == UnifiedLibrarySection.LIBRARY && collection.query.isNotBlank(),
        inShelf = isViewingShelf || inTagDetail,
    )
    BackHandler(enabled = backAction != LibraryBackAction.NONE) {
        when (backAction) {
            LibraryBackAction.CLEAR_SELECTION -> viewModel.clearContextualAction()
            LibraryBackAction.HIDE_KEYBOARD -> focusManager.clearFocus()
            LibraryBackAction.CLEAR_SEARCH -> {
                collection.query = ""
                focusManager.clearFocus()
            }
            LibraryBackAction.SHELF_UP -> navigateBack()
            LibraryBackAction.NONE -> Unit
        }
    }
    return LibraryPath(shelf, tag, isViewingShelf, if (inTagDetail) tagShelf else null, draft, shelfBeingAddedTo, navigateBack)
}

private class LibraryDialogs(
    theme: androidx.compose.runtime.MutableState<Boolean>,
    about: androidx.compose.runtime.MutableState<Boolean>,
    audio: androidx.compose.runtime.MutableState<Boolean>,
) {
    var showThemeSheet by theme
    var showAboutDialog by about
    var showAudiobookAddSheet by audio
    var selectedBookForInfo by mutableStateOf<RecentFileItem?>(null)
    var showAnnotationExportFormatDialogFor by mutableStateOf<RecentFileItem?>(null)
    var showCloseAllTabsDialog by mutableStateOf(false)
}

@Composable
private fun rememberLibraryDialogs(): LibraryDialogs {
    val theme = rememberSaveable { mutableStateOf(false) }
    val about = rememberSaveable { mutableStateOf(false) }
    val audio = rememberSaveable { mutableStateOf(false) }
    return remember { LibraryDialogs(theme, about, audio) }
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun LibraryDialogs.Show(
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    imports: LibraryImportPickers,
    listening: LibraryListening,
    audiobookController: AudiobookController,
    listenTtsController: BookTtsAudiobookController,
) {
    if (showAudiobookAddSheet) {
        AudiobookAddSheet(
            onChooseFiles = {
                showAudiobookAddSheet = false
                imports.audioFiles()
            },
            onChooseFolder = {
                showAudiobookAddSheet = false
                imports.audioFolder()
            },
            onDismiss = {
                showAudiobookAddSheet = false
            }
        )
    }
    listening.item?.let { item ->
        AudiobookPlayerSheet(
            item = item,
            onDismiss = { listening.item = null },
            controller = audiobookController,
            listenTtsController = listenTtsController,
        )
    }
    if (showThemeSheet) {
        LibraryAppearance(viewModel, uiState) { showThemeSheet = false }
    }
    if (showAboutDialog) {
        AboutDialog(onDismiss = { showAboutDialog = false })
    }
    if (showCloseAllTabsDialog) {
        LibraryCloseAllTabsDialog(
            onConfirm = {
                viewModel.closeAllTabs(kind = null)
                showCloseAllTabsDialog = false
            },
            onDismiss = { showCloseAllTabsDialog = false }
        )
    }
    showAnnotationExportFormatDialogFor?.let { item ->
        LibraryExportFormat(viewModel, item) { showAnnotationExportFormatDialogFor = null }
    }
    HydratedFileInfoDialog(
        item = selectedBookForInfo,
        isVisible = selectedBookForInfo != null,
        uiState = uiState,
        viewModel = viewModel,
        onDismiss = {
            selectedBookForInfo = null
        },
        onOpenTags = { bookId -> viewModel.openTagSelection(setOf(bookId)) }
    )
    if (uiState.showCreateShelfDialog) {
        UnifiedCreateShelfDialog(viewModel.shelves::createShelf, viewModel.shelves::dismissCreateShelfDialog)
    }
    CustomTopBanner(bannerMessage = uiState.bannerMessage)
}

internal fun MobileUnifiedLibraryDrawerDestination.drawerLabelRes(): Int = when (this) {
    MobileUnifiedLibraryDrawerDestination.HOME -> R.string.unified_library_home
    MobileUnifiedLibraryDrawerDestination.LIBRARY -> R.string.nav_library
    MobileUnifiedLibraryDrawerDestination.AUDIOBOOKS -> R.string.listen_title
    MobileUnifiedLibraryDrawerDestination.SHELVES -> R.string.tab_shelves
    MobileUnifiedLibraryDrawerDestination.TAGS -> R.string.section_tags
    MobileUnifiedLibraryDrawerDestination.FOLDERS -> R.string.tab_folders
    MobileUnifiedLibraryDrawerDestination.CATALOGS -> R.string.tab_catalogs
}

internal fun MobileUnifiedLibraryDrawerDestination.drawerIcon(): ImageVector = when (this) {
    MobileUnifiedLibraryDrawerDestination.HOME -> Icons.Default.Home
    MobileUnifiedLibraryDrawerDestination.LIBRARY -> io.github.fpqc.doxa.shared.ui.SharedLibraryIcons.GridView
    MobileUnifiedLibraryDrawerDestination.AUDIOBOOKS -> Icons.AutoMirrored.Filled.VolumeUp
    MobileUnifiedLibraryDrawerDestination.SHELVES -> Icons.AutoMirrored.Filled.LibraryBooks
    MobileUnifiedLibraryDrawerDestination.TAGS -> Icons.Default.Tag
    MobileUnifiedLibraryDrawerDestination.FOLDERS -> Icons.Default.Folder
    MobileUnifiedLibraryDrawerDestination.CATALOGS -> Icons.Default.Cloud
}

internal fun MobileUnifiedLibraryDrawerAppearance.drawerLabelRes(): Int = when (this) {
    MobileUnifiedLibraryDrawerAppearance.THEME -> R.string.app_theme_title
    MobileUnifiedLibraryDrawerAppearance.SETTINGS -> R.string.settings
    MobileUnifiedLibraryDrawerAppearance.FONTS -> R.string.drawer_custom_fonts
    MobileUnifiedLibraryDrawerAppearance.AI -> R.string.ai_settings_title
}

/** Drawable-backed icons keep the brand marks the app already ships; the rest use Material glyphs. */
internal fun MobileUnifiedLibraryDrawerAppearance.drawerIconRes(): Int? = when (this) {
    MobileUnifiedLibraryDrawerAppearance.FONTS -> R.drawable.fonts
    MobileUnifiedLibraryDrawerAppearance.AI -> R.drawable.ai
    else -> null
}

internal fun MobileUnifiedLibraryDrawerAppearance.drawerVector(): ImageVector = when (this) {
    MobileUnifiedLibraryDrawerAppearance.THEME -> Icons.Default.Palette
    else -> Icons.Default.Settings
}

internal val UnifiedLibraryFilter.labelRes: Int
    get() = when (this) {
        UnifiedLibraryFilter.ALL -> R.string.unified_library_all
        UnifiedLibraryFilter.READING -> R.string.unified_library_reading
        UnifiedLibraryFilter.FINISHED -> R.string.unified_library_finished
        UnifiedLibraryFilter.UNREAD -> R.string.unified_library_unread
    }

internal fun ReadStatusFilter.toUnifiedLibraryFilter(): UnifiedLibraryFilter = when (this) {
    ReadStatusFilter.ALL -> UnifiedLibraryFilter.ALL
    ReadStatusFilter.UNREAD -> UnifiedLibraryFilter.UNREAD
    ReadStatusFilter.IN_PROGRESS -> UnifiedLibraryFilter.READING
    ReadStatusFilter.COMPLETED -> UnifiedLibraryFilter.FINISHED
}

internal fun findContinueReadingBook(books: List<RecentFileItem>): RecentFileItem? {
    if (books.isEmpty()) return null
    val mapper = SharedProjectionBookItemCache(maxEntries = books.size)
    val picked = mobileUnifiedContinueReadingBook(mapper.map(books)) ?: return null
    return books.firstOrNull { it.bookId == picked.id }
}

/** Innermost-first system-back priority for the unified library. */
internal enum class LibraryBackAction {
    CLEAR_SELECTION,
    HIDE_KEYBOARD,
    CLEAR_SEARCH,
    SHELF_UP,
    NONE,
}

internal fun nextLibraryBackAction(
    hasSelection: Boolean,
    isSearchActive: Boolean,
    inShelf: Boolean,
    isKeyboardOpen: Boolean = false,
): LibraryBackAction = when {
    hasSelection -> LibraryBackAction.CLEAR_SELECTION
    isKeyboardOpen -> LibraryBackAction.HIDE_KEYBOARD
    isSearchActive -> LibraryBackAction.CLEAR_SEARCH
    inShelf -> LibraryBackAction.SHELF_UP
    else -> LibraryBackAction.NONE
}

internal fun filterUnifiedLibraryBooks(
    books: List<RecentFileItem>,
    filter: UnifiedLibraryFilter,
    query: String,
    searchInsideFiles: Boolean = false,
    contentSearchResults: List<SharedGlobalSearchBookResult> = emptyList(),
    sortOrder: SortOrder = SortOrder.RECENT,
    pinnedBookIds: Set<String> = emptySet(),
    mapper: SharedProjectionBookItemCache = projectionCacheFor(books),
): List<RecentFileItem> {
    if (books.isEmpty()) return emptyList()
    val normalizedQuery = query.trim()
    val byId = books.associateBy { it.bookId }
    val sharedBooks = mapper.map(books)
    val metadataBooks = sharedBooks
        .filter { it.matchesMobileUnifiedLibraryFilter(filter, normalizedQuery) }
        .mapNotNull { byId[it.id] }
    val ordered = if (!searchInsideFiles || normalizedQuery.isBlank() || contentSearchResults.isEmpty()) {
        sortFiles(metadataBooks, sortOrder, mapper, byId)
    } else {
        // Content-only books follow metadata hits but still respect the active
        // status filter (blank query = filter check without text matching).
        // Relevance wins inside this group: best content match first, otherwise a
        // strong hit sits below a book the user merely opened last.
        val metadataIds = metadataBooks.mapTo(HashSet()) { it.bookId }
        val contentScores = contentSearchResults.associate { it.bookId to it.score }
        val contentOnly = sharedBooks
            .filter { it.id in contentScores && it.id !in metadataIds && it.matchesMobileUnifiedLibraryFilter(filter, "") }
            .sortedByDescending { contentScores[it.id] ?: Double.NEGATIVE_INFINITY }
            .mapNotNull { byId[it.id] }
        sortFiles(metadataBooks, sortOrder, mapper, byId) + contentOnly
    }
    // Android benchmark: pinned books lead the home/library list. Applied here
    // because Library Beta re-derives the list from raw books instead of using
    // the projector's already ordered `libraryBooks`.
    return ordered.withPinnedFirst(pinnedBookIds) { it.bookId }
}

private class LibraryImportPickers(
    private val viewModel: MainViewModel, private val context: android.content.Context, private val strict: Boolean,
    private val documents: androidx.activity.result.ActivityResultLauncher<Array<String>>,
    private val directory: androidx.activity.result.ActivityResultLauncher<Uri?>,
    private val audio: androidx.activity.result.ActivityResultLauncher<Array<String>>,
    private val audioDirectory: androidx.activity.result.ActivityResultLauncher<Uri?>,
) {
    private fun launchDocumentPicker(launch: () -> Unit) {
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            viewModel.showBanner(context.getString(R.string.document_picker_unavailable), isError = true)
        }
    }
    fun books() = launchDocumentPicker { documents.launch(libraryImportMimeTypes(strict, false)) }
    fun folder() = launchDocumentPicker { directory.launch(null) }
    fun audioFiles() = launchDocumentPicker { audio.launch(libraryImportMimeTypes(strict, true)) }
    fun audioFolder() = launchDocumentPicker { audioDirectory.launch(null) }
}

@Composable
private fun rememberLibraryImportPickers(viewModel: MainViewModel, strict: Boolean): LibraryImportPickers {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val audiobookImporter = remember(context) { AudiobookImporter(context.applicationContext) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel.folders::addSyncedFolder)
    }

    fun importAudiobooks(uris: List<Uri> = emptyList(), folder: Uri? = null) {
        if (uris.isEmpty() && folder == null) return
        scope.launch {
            val results = runCatching {
                if (folder != null) {
                    audiobookImporter.importFolder(
                        treeUri = folder,
                        roleConvention = io.github.fpqc.doxa.shared.SharedAudiobookTagRoleConvention.STANDARD,
                    )
                } else {
                    audiobookImporter.importAll(
                        uris = uris,
                        roleConvention = io.github.fpqc.doxa.shared.SharedAudiobookTagRoleConvention.STANDARD,
                    )
                }
            }.getOrElse { listOf(Result.failure(it)) }
            val imported = results.count { it.isSuccess }
            val failures = results.count { it.isFailure }
            when {
                imported > 0 && failures > 0 -> viewModel.showBanner(
                    context.resources.getQuantityString(
                        R.plurals.listen_audiobooks_imported_partial,
                        imported,
                        imported,
                        failures,
                    )
                )
                imported > 0 -> viewModel.showBanner(
                    context.resources.getQuantityString(
                        R.plurals.listen_audiobooks_imported,
                        imported,
                        imported,
                    )
                )
                results.isEmpty() -> viewModel.showBanner(
                    context.getString(R.string.audiobooks_no_files_found)
                )
                else -> {
                    val error = results.firstNotNullOfOrNull { it.exceptionOrNull() }
                    val duplicateOnly = results.all { result ->
                        result.exceptionOrNull()?.message
                            ?.contains("already in Listen", ignoreCase = true) == true
                    }
                    viewModel.showBanner(
                        message = error?.message?.takeIf(String::isNotBlank)
                            ?: context.getString(R.string.audiobooks_import_failed),
                        isError = !duplicateOnly,
                    )
                }
            }
        }
    }

    val audiobookMultiplePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        importAudiobooks(uris)
    }
    val audiobookFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { importAudiobooks(folder = it) }
    }
    val homeImportPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val (audioUris, readerUris) = classifyHomeDocuments(uris) { isAudiobookImportUri(context, it) }
            if (audioUris.isNotEmpty()) importAudiobooks(audioUris)
            if (readerUris.isNotEmpty()) viewModel.onFilesSelected(readerUris)
        }
    }
    return LibraryImportPickers(viewModel, context, strict, homeImportPicker, folderPicker, audiobookMultiplePicker, audiobookFolderPicker)
}

@Composable
private fun LibraryExports(viewModel: MainViewModel, originals: LibraryOriginalPicker) {
    val context = LocalContext.current
    originals.pending?.let { request ->
        val registry = checkNotNull(LocalActivityResultRegistryOwner.current).activityResultRegistry
        DisposableEffect(registry, originals, request) {
            val launcher = originals.bind(registry, request, save = { source, destination ->
                val uri = source.item.uriString
                val client = viewModel.sftp?.client
                when {
                    uri != null -> viewModel.saveOriginalFile(uri.toUri(), destination)
                    client != null && source.stillMatches(client.record(source.item.bookId)?.scope) ->
                        client.export(source.item, destination)
                    else -> viewModel.showBanner(
                        context.getString(R.string.cl_lib_library_access_changed_review_the_current_permission_and),
                        isError = true,
                    )
                }
            }, failed = { error ->
                val message = if (error is ActivityNotFoundException) {
                    context.getString(R.string.document_picker_unavailable)
                } else {
                    context.getString(R.string.error_saving_file, error.localizedMessage.orEmpty())
                }
                viewModel.showBanner(message, isError = true)
            })
            onDispose { launcher.unregister() }
        }
    }
    LibraryAnnotationPicker(viewModel)
}

@Composable
private fun LibrarySelectionBar(
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    selectedItems: List<RecentFileItem>,
    selectedShelfId: String?,
    originals: LibraryOriginalPicker,
    marks: LibraryMarks,
    selectAll: () -> Unit,
    showInfo: (RecentFileItem) -> Unit,
    export: (RecentFileItem) -> Unit,
) {
    val context = LocalContext.current
    val sftp = viewModel.sftp
    val removal = selectionRemoval(viewModel, uiState, selectedItems, selectedShelfId)
    val selectedIds = selectedItems.mapTo(linkedSetOf()) { it.bookId }
    val shareOriginal = rememberOriginalShare(viewModel)
    val copyBook = selectedItems.singleOrNull()
    val canCopy = remember(context, copyBook) { copyBook != null && PropertySource(context, copyBook).eligible }
    var transfer by remember(copyBook) { mutableStateOf<PropertySource?>(null) }
    transfer?.let { source ->
        CopyLibraryProperties(source, uiState.rawLibraryFiles, uiState.shelves) { transfer = null }
    }
    LibrarySelectionSheet(
        selected = selectedItems,
        onTransferred = viewModel::clearContextualAction,
        onRemoveDownloads = removal.removeDownloads,
        shelves = uiState.shelves,
        marks = marks.values,
        onCopy = if (canCopy && copyBook != null) {
            {
                transfer = uiState.rawLibraryFiles.find { it.bookId == copyBook.bookId }
                    ?.let { PropertySource(context, it) }?.takeIf { it.eligible }
            }
        } else null,
        onFinish = { items, finished ->
            marks.mark(items, finished)
            viewModel.clearContextualAction()
        },
        inShelf = selectedShelfId != null,
        onCreateShelf = {
            viewModel.shelves.showCreateShelfDialogForSelectedBooks(selectedIds)
        },
        onShelf = { id ->
            viewModel.shelves.addSelectedBooksToShelves(setOf(id), selectedIds)
        },
        onSelectAll = selectAll,
        onPin = { viewModel.togglePinForContextualItems(isHome = false) },
        onAddToShelf = { viewModel.shelves.openAddSelectedToShelf(selectedIds) },
        onTag = { viewModel.openTagSelection(selectedIds) },
        onInfo = selectedItems.singleOrNull()?.let { item ->
            {
                showInfo(item)
            }
        },
        onSave = selectedItems.singleOrNull()
            ?.takeIf { it.canExportOriginalFile() || sftp?.client?.record(it.bookId) != null }
            ?.let { item ->
                {
                    originals.start(item, sftp?.client?.record(item.bookId)?.scope)
                }
            },
        onShare = selectedItems.singleOrNull()
            ?.takeIf { it.canExportOriginalFile() }
            ?.let { item -> { shareOriginal(item) } },
        onExportAnnotations = selectedItems.singleOrNull()
            ?.let { item -> { export(item) } },
        // Inside a shelf, "delete" means remove from that shelf; on the
        // library surface it stays a destructive permanent delete.
        onDelete = removal.delete,
    )
}

private class SelectionRemoval(
    val delete: () -> Unit,
    val removeDownloads: ((List<RecentFileItem>) -> Unit)?,
)

@Composable
private fun selectionRemoval(
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    selectedItems: List<RecentFileItem>,
    selectedShelfId: String?,
): SelectionRemoval {
    val sftp = viewModel.sftp
    val catalog = sftp?.catalog?.collectAsStateWithLifecycle()?.value
    val cloudLibraryDemo = checkNotNull(LocalCloudLibraryDemo.current)
    val isViewingShelf = selectedShelfId != null
    val selection = selectedItems.map { it.bookId }
    // A confirmation belongs to the exact selection and library the reader reviewed.
    var showPermanentDeleteConfirmation by remember(selection, selectedShelfId, catalog?.libraryId) { mutableStateOf(false) }
    var showRemoveSelectedFromShelfConfirmation by remember(selection, selectedShelfId) { mutableStateOf(false) }
    val cloudActions = sftp?.takeIf {
        !cloudLibraryDemo.enabled && it.canRemove(selectedItems)
    }
    val openIds = (uiState.openTabs + uiState.textOpenTabs).mapTo(mutableSetOf()) { it.bookId }
    var pendingDownloads by remember(selection, catalog?.libraryId) {
        mutableStateOf<List<RecentFileItem>?>(null)
    }
    fun removeCloudBooks(items: List<RecentFileItem>, permanent: Boolean) {
        val service = cloudActions ?: return
        if (!permanent && items.any { it.bookId in openIds }) {
            pendingDownloads = items
        } else if (permanent && items.any { it.bookId in openIds }) {
            service.message = "Close the selected books before permanently deleting them."
        } else if (!service.busy) {
            service.remove(items, permanent)
            viewModel.clearContextualAction()
        }
    }
    pendingDownloads?.let { downloads ->
        if (cloudActions != null && cloudActions.client.liveCatalog && cloudActions.canRemove(downloads)) {
            CloseDownloadsDialog(downloads, openIds, { pendingDownloads = null }, viewModel::closeTabFromLibrary) {
                cloudActions.remove(it, false)
                viewModel.clearContextualAction()
            }
        } else LaunchedEffect(Unit) { pendingDownloads = null }
    }
    if (showPermanentDeleteConfirmation) {
        val downloadedBookIds = LocalDownloadedIds.current
        LibraryDeletionWarning(
            books = selectedItems,
            cloudHost = cloudActions?.catalog?.value?.destination?.host,
            hasCloudCopies = cloudLibraryDemo.enabled ||
                selectedItems.any { it.bookId in downloadedBookIds || it.bookId in catalog?.books.orEmpty() },
            dismiss = { showPermanentDeleteConfirmation = false },
            confirm = {
                if (cloudActions != null) removeCloudBooks(selectedItems, true)
                else viewModel.removals.deleteSelected(selectedItems)
                showPermanentDeleteConfirmation = false
            },
        )
    }
    if (showRemoveSelectedFromShelfConfirmation) {
        ConfirmShelfRemoval(viewModel, uiState, selectedItems.size, selectedShelfId) {
            showRemoveSelectedFromShelfConfirmation = false
        }
    }
    return SelectionRemoval(
        delete = {
            when {
                isViewingShelf -> showRemoveSelectedFromShelfConfirmation = true
                cloudActions != null -> removeCloudBooks(selectedItems, true)
                sftp != null && !cloudLibraryDemo.enabled &&
                    selectedItems.any { it.bookId in catalog?.books.orEmpty() } &&
                    selectedItems.any { it.bookId !in catalog?.books.orEmpty() } ->
                    sftp.message = cloudText(R.string.cl_lib_delete_mixed)
                else -> showPermanentDeleteConfirmation = true
            }
        },
        removeDownloads = cloudActions?.let { { group -> removeCloudBooks(group, false) } },
    )
}

@Composable
private fun rememberOriginalShare(viewModel: MainViewModel): (RecentFileItem) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun shareOriginal(item: RecentFileItem) {
        val sourceUri = item.uriString?.toUri() ?: return
        if (!item.canExportOriginalFile()) return
        scope.launch {
            viewModel.shareOriginalFile(
                activityContext = context,
                sourceUri = sourceUri,
                fileType = item.type,
                filename = item.suggestedOriginalFileName()
            )
        }
    }
    return ::shareOriginal
}

@Composable
private fun ConfirmShelfRemoval(
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    count: Int,
    selectedShelfId: String?,
    dismiss: () -> Unit,
) {
    val shelf = selectedShelfId?.let { id -> uiState.shelves.find { it.id == id } }
    ShelfRemoveSelectedDialog(
        count = count,
        shelfName = shelf?.name ?: "",
        onConfirm = {
            viewModel.shelves.removeContextualItemsFromShelf()
            dismiss()
        },
        onDismiss = dismiss
    )
}

@Composable
private fun LibraryShelfPanel(
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    padding: androidx.compose.foundation.layout.PaddingValues,
    widthSizeClass: WindowWidthSizeClass,
    draft: LibraryShelves.AddDraft?,
    shelfBeingAddedTo: Shelf?,
    selectedShelfId: String?,
    openShelf: (String?) -> Unit,
    navigateBack: () -> Unit,
) {
    var shelfIdPendingRename by remember { mutableStateOf<String?>(null) }
    var shelfIdPendingDelete by remember { mutableStateOf<String?>(null) }
    if (draft != null && shelfBeingAddedTo != null) {
        UnifiedAddBooksSection(
            modifier = Modifier.padding(padding),
            shelf = shelfBeingAddedTo,
            availableBooks = remember(
                uiState.rawLibraryFiles,
                uiState.shelves,
                shelfBeingAddedTo.id,
                uiState.addBooksSource,
            ) {
                androidBooksAvailableForShelfAddition(
                    allLibraryBooks = uiState.rawLibraryFiles,
                    shelves = uiState.shelves,
                    shelfId = shelfBeingAddedTo.id,
                    source = uiState.addBooksSource,
                )
            },
            selectedBookIds = draft.ids,
            addBooksSource = uiState.addBooksSource,
            sortOrder = uiState.sortOrder,
            downloadingBookIds = uiState.downloadingBookIds,
            usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
            onSortOrderChange = viewModel::setSortOrder,
            onSourceChange = { viewModel.shelves.setAddBooksSource(draft, it) },
            onBookClick = { viewModel.shelves.toggleBookSelectionForAdding(draft, it.bookId) },
            onAddSelectedBooks = { viewModel.shelves.addBooksToShelf(draft) },
            onBack = navigateBack
        )
    } else {
        UnifiedShelvesSection(
            styleBooks = uiState.rawLibraryFiles.ifEmpty { uiState.allRecentFiles },
            modifier = Modifier.padding(padding),
            shelves = uiState.shelves,
            selectedShelfId = selectedShelfId,
            selectedBookIds = uiState.contextualActionItems.mapTo(mutableSetOf()) { it.bookId },
            downloadingBookIds = uiState.downloadingBookIds,
            usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
            widthSizeClass = widthSizeClass,
            sortOrder = uiState.sortOrder,
            useListView = uiState.unifiedShelfListView,
            onListViewChange = viewModel::setUnifiedShelfListView,
            onShelfSelected = { openShelf(it.id) },
            onBreadcrumbNavigate = openShelf,
            onSortOrderChange = viewModel::setSortOrder,
            onRenameShelf = { shelfId -> shelfIdPendingRename = shelfId },
            onDeleteShelf = { shelfId -> shelfIdPendingDelete = shelfId },
            onAddBooks = viewModel.shelves::startAdding,
            onBookClick = viewModel::onRecentFileClicked,
            onBookLongClick = viewModel::onRecentItemLongPress,
            )
    }
    shelfIdPendingRename?.let { shelfId ->
        val shelf = uiState.shelves.find { it.id == shelfId }
        if (shelf != null) {
            ShelfRenameDialog(
                initialName = shelf.name,
                onConfirm = { newName ->
                    viewModel.shelves.renameShelf(shelfId, newName)
                    shelfIdPendingRename = null
                },
                onDismiss = { shelfIdPendingRename = null }
            )
        }
    }
    shelfIdPendingDelete?.let { shelfId ->
        ShelfDeleteDialog(
            shelfName = uiState.shelves.find { it.id == shelfId }?.name ?: "",
            onConfirm = {
                viewModel.shelves.deleteShelf(shelfId)
                shelfIdPendingDelete = null
                if (selectedShelfId == shelfId) openShelf(null)
            },
            onDismiss = { shelfIdPendingDelete = null }
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private class LibraryListening(
    private val viewModel: MainViewModel,
    private val audiobookController: AudiobookController,
    private val importedAudiobooks: List<io.github.fpqc.doxa.data.AudiobookWithParts>,
    private val bookTtsProgress: List<io.github.fpqc.doxa.audiobook.BookTtsListeningProgressEntity>,
    private val importedPlayback: androidx.compose.runtime.State<io.github.fpqc.doxa.audiobook.AudiobookPlaybackState>,
    private val speechPlayback: androidx.compose.runtime.State<io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState>,
    private val player: androidx.compose.runtime.MutableState<AudiobookUiItem?>,
) {
    var item by player


    @Composable
    fun Section(uiState: ReaderScreenState, padding: androidx.compose.foundation.layout.PaddingValues, add: () -> Unit) {
        val imported = importedPlayback.value
        val speech = speechPlayback.value
        val generated = speech.playbackSource == "AUDIOBOOK_TTS"
        AudiobooksLibrarySection(
            modifier = Modifier.padding(padding),
            audiobooks = importedAudiobooks,
            libraryBooks = uiState.rawLibraryFiles,
            ttsProgress = bookTtsProgress,
            playback = imported,
            ttsPlayback = io.github.fpqc.doxa.shared.SharedBookTtsListenState(
                connected = generated,
                bookId = speech.bookId,
                isPlaying = speech.isPlaying,
                isLoading = speech.isLoading,
            ),
            activeItemId = if (generated) {
                speech.bookId?.let { "tts-$it" }
            } else imported.bookId,
            onListenWithTtsClick = { book ->
                // Card tap only opens the player. Playback starts from
                // a play button (row or sheet), never from opening.
                item = book
                    .toTtsAudiobookUiItem(
                        bookTtsProgress.firstOrNull { it.bookId == book.bookId }
                    )
                    .copy(autoStart = false)
            },
            onPlayTtsClick = { book ->
                viewModel.ttsController.connect()
                item = book
                    .toTtsAudiobookUiItem(
                        bookTtsProgress.firstOrNull { it.bookId == book.bookId }
                    )
                    .copy(autoStart = true)
            },
            onPlayAudiobookClick = { item ->
                item.playbackRequest?.let { request ->
                    audiobookController.connect(request, autoStart = true)
                    this.item = item
                }
            },
            onAddAudiobookClick = {
                add()
            }
        )
    }

    @Composable
    fun MiniPlayer(uiState: ReaderScreenState) {
        LibraryMiniPlayer(
            books = uiState.rawLibraryFiles,
            checkpoints = bookTtsProgress,
            audiobooks = importedAudiobooks,
            audiobookController = audiobookController,
            speechController = viewModel.ttsController,
            imported = importedPlayback,
            speech = speechPlayback,
            onExpand = { item = it },
        )
    }
}


@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun rememberLibraryListening(viewModel: MainViewModel, audiobookController: AudiobookController): LibraryListening {
    val context = LocalContext.current
    val importedAudiobooks by remember(context) { AppDatabase.getDatabase(context).audiobookDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val bookTtsProgress by remember(context) { AppDatabase.getDatabase(context).bookTtsListeningProgressDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    // Read playback only in the mini-player and Listen section. A progress tick
    // should not recompose the rest of the library.
    val importedPlayback = audiobookController.state.collectAsStateWithLifecycle()
    val speechPlayback = viewModel.ttsController.ttsState.readerPlayback()
    LaunchedEffect(audiobookController, importedAudiobooks.isNotEmpty()) {
        if (importedAudiobooks.isNotEmpty()) audiobookController.connectSession()
    }
    val player = remember { mutableStateOf<AudiobookUiItem?>(null) }
    return remember(viewModel, audiobookController, importedAudiobooks, bookTtsProgress, importedPlayback, speechPlayback) {
        LibraryListening(viewModel, audiobookController, importedAudiobooks, bookTtsProgress, importedPlayback, speechPlayback, player)
    }
}

@Composable
private fun LibraryCatalogs(
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    padding: androidx.compose.foundation.layout.PaddingValues,
) {
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
        OpdsTab(
            localLibraryFiles = uiState.rawLibraryFiles,
            onBookDownloaded = { uri: Uri, title: String ->
                viewModel.showBanner(context.getString(R.string.banner_downloaded, title))
                viewModel.onFileSelected(uri)
            },
            onReadBook = viewModel::onRecentFileClicked,
            onStreamBook = { entry, catalog ->
                viewModel.streamOpdsBook(entry.id, entry.title, entry.pseUrlTemplate!!, entry.pseCount!!, catalog?.id)
            },
            onDeleteCatalogStreams = viewModel.removals::deleteStreamedBooksForCatalog,
            onShowBanner = viewModel::showBanner,
            syncedFolders = uiState.syncedFolders
        )
    }
}

@Composable
private fun LibraryTags(
    viewModel: MainViewModel,
    uiState: ReaderScreenState,
    padding: androidx.compose.foundation.layout.PaddingValues,
    tagShelf: Shelf?,
    widthSizeClass: WindowWidthSizeClass,
    select: (String?) -> Unit,
) {
    UnifiedTagsSection(
        modifier = Modifier.padding(padding),
        tags = uiState.allTags,
        books = uiState.rawLibraryFiles,
        tagShelf = tagShelf,
        selectedBookIds = uiState.contextualActionItems.mapTo(mutableSetOf()) { it.bookId },
        downloadingBookIds = uiState.downloadingBookIds,
        usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
        useListView = uiState.unifiedShelfListView,
        widthSizeClass = widthSizeClass,
        sortOrder = uiState.sortOrder,
        onTagSelected = { select(it) },
        onListViewChange = viewModel::setUnifiedShelfListView,
        onSortOrderChange = viewModel::setSortOrder,
        onBookClick = viewModel::onRecentFileClicked,
        onBookLongClick = viewModel::onRecentItemLongPress,
    )
}

@Composable
private fun LibraryDrawer(
    navController: NavHostController,
    accountDrawerState: androidx.compose.material3.DrawerState,
    about: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        AppDrawerContent(
            onFontsClick = {
                scope.launch { accountDrawerState.close() }
                navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.FONTS)
            },
            onAiSettingsClick = {
                scope.launch { accountDrawerState.close() }
                navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.AI_SETTINGS)
            },
            onSettingsClick = {
                scope.launch { accountDrawerState.close() }
                navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.SETTINGS)
            },
            navController = navController,
            onAboutClick = {
                scope.launch { accountDrawerState.close() }
                about()
            },
            showFonts = false,
            showAiSettings = false,
        )
    }
}

@Composable
private fun LibraryExportFormat(viewModel: MainViewModel, item: RecentFileItem, dismiss: () -> Unit) {
    SharedAnnotationExportFormatDialog(
        title = stringResource(R.string.dialog_export_annotations_title),
        cancelLabel = stringResource(R.string.action_cancel),
        options = sharedAnnotationExportFormatOptions(
            markdownLabel = stringResource(R.string.export_annotations_markdown),
            markdownDescription = stringResource(R.string.export_annotations_markdown_description),
            textLabel = stringResource(R.string.export_annotations_text),
            textDescription = stringResource(R.string.export_annotations_text_description),
            jsonLabel = stringResource(R.string.export_annotations_json),
            jsonDescription = stringResource(R.string.export_annotations_json_description),
            csvLabel = stringResource(R.string.export_annotations_csv),
            csvDescription = stringResource(R.string.export_annotations_csv_description)
        ),
        onDismiss = { dismiss() },
        onExport = { format ->
            dismiss()
            viewModel.prepareAnnotationExport(item, format)
        }
    )
}

@Composable
private fun LibraryAppearance(viewModel: MainViewModel, uiState: ReaderScreenState, dismiss: () -> Unit) {
    AppThemeBottomSheet(
        uiState = uiState,
        onThemeModeChanged = viewModel::setAppThemeMode,
        onContrastOptionChanged = viewModel::setAppContrastOption,
        onTextDimFactorLightChanged = viewModel::setAppTextDimFactorLight,
        onTextDimFactorDarkChanged = viewModel::setAppTextDimFactorDark,
        onSeedColorChanged = viewModel::setAppSeedColor,
        onCustomThemeAdded = viewModel::addCustomAppTheme,
        onCustomThemeDeleted = viewModel::deleteCustomAppTheme,
        onDismiss = { dismiss() }
    )
}
