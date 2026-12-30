package io.github.fpqc.doxa

import android.app.Activity
import android.content.ActivityNotFoundException
import android.net.Uri
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.AudiobookImporter
import io.github.fpqc.doxa.audiobook.AudiobookController
import io.github.fpqc.doxa.audiobook.BookTtsAudiobookController
import io.github.fpqc.doxa.audiobook.ListenOverlayHost
import io.github.fpqc.doxa.shared.ui.readerString
import io.github.fpqc.doxa.shared.AnnotationExportFormat
import io.github.fpqc.doxa.shared.CloudFolderSyncSelection
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchBookResult
import io.github.fpqc.doxa.shared.ui.AppIcon
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerAppearance
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy
import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerDestination
import io.github.fpqc.doxa.shared.ui.SharedAnnotationExportFormatDialog
import io.github.fpqc.doxa.shared.ui.sharedAnnotationExportFormatOptions
import io.github.fpqc.doxa.shared.ui.activeFilterCount
import io.github.fpqc.doxa.shared.ui.matchesMobileUnifiedLibraryFilter
import io.github.fpqc.doxa.shared.ui.mobileUnifiedContinueReadingBook
import io.github.fpqc.doxa.shared.withPinnedFirst
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import timber.log.Timber

internal typealias UnifiedLibrarySection = io.github.fpqc.doxa.shared.ui.MobileUnifiedLibrarySection
internal typealias UnifiedLibraryFilter = io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryFilter

// Document providers disagree about MP4 containers with artwork or chapter tracks.
// Keep the filename gate in the importer even when the picker allows any MIME type.
internal fun libraryImportMimeTypes(strict: Boolean, audiobooksOnly: Boolean): Array<String> {
    if (!strict) return arrayOf("*/*")
    val audio = arrayOf("audio/*", "video/mp4", "application/mp4", "application/x-m4b", "application/octet-stream")
    return if (audiobooksOnly) audio else (MainViewModel.SUPPORTED_MIME_TYPES + audio).distinct().toTypedArray()
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun shouldAutoStartTtsAudiobook(
    requestedBookId: String?,
    playback: io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
): Boolean = requestedBookId == null ||
    playback.playbackSource != "AUDIOBOOK_TTS" ||
    playback.bookId != requestedBookId

/** Android-only successor experiment for the separate Home and Library destinations. */
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun UnifiedLibraryScreen(
    viewModel: MainViewModel,
    navController: NavHostController,
    widthSizeClass: WindowWidthSizeClass,
    /**
     * The app-scoped controller, when there is one. Passing it in keeps a single poller for the
     * process and ensures leaving the library does not drop the session the reader is using.
     * Null falls back to a screen-scoped controller for previews and tests.
     */
    audiobookController: AudiobookController? = null,
    /** The app-wide Listen TTS controller, so a session started from a sheet stays observable. */
    listenTtsController: BookTtsAudiobookController? = null,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val accountDrawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val cloudLibraryDemo = remember(scope) { CloudLibraryDemo(scope) }
    val sftp = viewModel.sftp
    val catalog = sftp?.catalog?.collectAsStateWithLifecycle()?.value
    val downloadedBookIds = remember(catalog) { catalog?.downloadedIds().orEmpty() }
    var storage by rememberSaveable { mutableStateOf<LibraryTransfer?>(null) }
    if (sftp != null) SftpDialogs(sftp)
    val audiobookImporter = remember(context) { AudiobookImporter(context.applicationContext) }
    val importedAudiobooks by remember(context) { AppDatabase.getDatabase(context).audiobookDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val bookTtsProgress by remember(context) { AppDatabase.getDatabase(context).bookTtsListeningProgressDao().observeAll() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    // Only build a fallback when no host supplied one; the host's controller must be the only
    // extra MediaController the library opens, or two pollers disagree for half a second after
    // every command.
    val screenAudiobookController = remember(context, audiobookController) {
        audiobookController ?: AudiobookController(context)
    }
    val globalAudiobookController = screenAudiobookController
    val importedPlayback by globalAudiobookController.state.collectAsStateWithLifecycle()
    val ttsPlayback by viewModel.ttsController.ttsState.collectAsStateWithLifecycle()
    // Publisher narration outlives the player sheet by design (ListenOverlayHost
    // is process-wide), so the mini player observes it directly: collapsing the
    // sheet must leave a way back, exactly like the TTS service state above.
    val listenOverlayHost = remember(context) { ListenOverlayHost.get(context.applicationContext) }
    val overlayPlayback by listenOverlayHost.playback.collectAsStateWithLifecycle()
    val overlayBook by listenOverlayHost.book.collectAsStateWithLifecycle()
    val overlayChapter by listenOverlayHost.chapterIndex.collectAsStateWithLifecycle()
    val overlayProgress by listenOverlayHost.progress.collectAsStateWithLifecycle()
    LaunchedEffect(importedAudiobooks.isNotEmpty()) {
        if (importedAudiobooks.isNotEmpty()) globalAudiobookController.connectSession()
    }
    // Only release what this screen created. The app-scoped controller outlives the route.
    DisposableEffect(screenAudiobookController) {
        onDispose {
            if (audiobookController == null) screenAudiobookController.release()
        }
    }
    val activeListeningItemId = when {
        ttsPlayback.playbackSource == "AUDIOBOOK_TTS" ->
            ttsPlayback.bookId?.let { "tts-$it" }

        importedPlayback.bookId != null ->
            importedPlayback.bookId

        else -> null
    }
    var selectedShelfId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTagId by rememberSaveable { mutableStateOf<String?>(null) }
    val section = UnifiedLibrarySection.fromPersisted(uiState.unifiedLibrarySection)
    val homeScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val collectionScroll = rememberCollectionScroll()
    val filter = uiState.libraryFilters.readStatus.toUnifiedLibraryFilter()
    val setFilter: (UnifiedLibraryFilter) -> Unit = {
        viewModel.updateLibraryFilters(uiState.libraryFilters.copy(readStatus = it.readStatus()))
    }
    var query by rememberSaveable { mutableStateOf("") }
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

    var showThemeSheet by rememberSaveable { mutableStateOf(false) }
    var showAboutDialog by rememberSaveable { mutableStateOf(false) }
    var showPermanentDeleteConfirmation by rememberSaveable { mutableStateOf(false) }
    var showSelectedBookInfo by rememberSaveable { mutableStateOf(false) }
    var selectedBookForInfo by remember { mutableStateOf<RecentFileItem?>(null) }
    var pendingSaveOriginalItem by remember { mutableStateOf<RecentFileItem?>(null) }
    var pendingAnnotationExportText by remember { mutableStateOf<String?>(null) }
    var showAnnotationExportFormatDialogFor by remember { mutableStateOf<RecentFileItem?>(null) }
    var showAudiobookAddSheet by rememberSaveable { mutableStateOf(false) }
    var audiobookPlayerItem by remember { mutableStateOf<AudiobookUiItem?>(null) }
    // Shelf CRUD moved here from the retired Library screen: rename, delete, add books,
    // and remove-from-shelf are driven off the ViewModel's shelf dialogs so both the
    // section and its dialogs share one source of truth.
    var shelfIdPendingRename by remember { mutableStateOf<String?>(null) }
    var shelfIdPendingDelete by remember { mutableStateOf<String?>(null) }
    var showRemoveSelectedFromShelfConfirmation by remember { mutableStateOf(false) }
    var shelfIdAddingBooks by remember { mutableStateOf<String?>(null) }
    var showCloseAllTabsDialog by remember { mutableStateOf(false) }
    // The top-bar tab switcher replaces the Home tabs row and covers both readers, which that
    // row never did. Keyed on the two projected lists so closing or switching a tab re-reads them.
    val openTabs = remember(
        uiState.textOpenTabs,
        uiState.openTabs,
        uiState.tabState,
        uiState.usePdfFileNameAsDisplayName,
    ) {
        // Disabling multi-tab reading parks each reader on one tab; the button would then
        // advertise a single "tab" and open an empty panel, so it follows the toggle.
        if (uiState.isTabsEnabled) uiState.homeOpenTabs() else emptyList()
    }
    val canUseCloudFolderSync = uiState.canUseCloudFolderSync()
    val canPullToSync = io.github.fpqc.doxa.shared.ui.canPullToSyncLibrary(
        cloudSyncEnabled = uiState.isSyncEnabled,
        foldersWithLocalSyncEnabled = uiState.syncedFolders.map { it.localSyncEnabled },
    )
    var cloudFolderSelection by remember(uiState.currentUser?.uid) {
        mutableStateOf(viewModel.cloudFolderSyncSelection())
    }

    LaunchedEffect(uiState.currentUser?.uid) {
        cloudFolderSelection = viewModel.cloudFolderSyncSelection()
    }
    LaunchedEffect(Unit) {
        CloudFolderSyncEvents.stateChanged.collect {
            cloudFolderSelection = viewModel.cloudFolderSyncSelection()
        }
    }

    // Drive consent is requested by the ViewModel but the intent must be launched by
    // whichever host screen is mounted, so this observer follows Home into Library Beta.
    val drivePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onDrivePermissionResult(result.data)
        } else {
            Timber.w("Google Sign In for Drive failed with result code: ${result.resultCode}")
            viewModel.onDrivePermissionFlowCancelled()
        }
    }
    LaunchedEffect(uiState.isRequestingDrivePermission) {
        if (uiState.isRequestingDrivePermission) {
            drivePermissionLauncher.launch(viewModel.getDriveSignInIntent(context))
        }
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::addSyncedFolder)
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
        val audioUris = uris.filter { isAudiobookImportUri(context, it) }
        val readerUris = uris.filterNot { it in audioUris }
        if (audioUris.isNotEmpty()) importAudiobooks(audioUris)
        if (readerUris.isNotEmpty()) viewModel.onFilesSelected(readerUris)
    }
    val saveOriginalLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { destination ->
        val item = pendingSaveOriginalItem
        pendingSaveOriginalItem = null
        if (destination != null && item?.uriString != null) {
            viewModel.saveOriginalFile(item.uriString.toUri(), destination)
        } else if (destination != null && item != null) {
            sftp?.client?.export(item, destination)
        }
    }
    val saveMarkdownAnnotationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(AnnotationExportFormat.MARKDOWN.mimeType)
    ) { destination ->
        val contents = pendingAnnotationExportText
        pendingAnnotationExportText = null
        if (destination != null && contents != null) viewModel.saveAnnotationExport(contents, destination)
    }
    val saveTextAnnotationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(AnnotationExportFormat.TEXT.mimeType)
    ) { destination ->
        val contents = pendingAnnotationExportText
        pendingAnnotationExportText = null
        if (destination != null && contents != null) viewModel.saveAnnotationExport(contents, destination)
    }
    val saveJsonAnnotationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(AnnotationExportFormat.JSON.mimeType)
    ) { destination ->
        val contents = pendingAnnotationExportText
        pendingAnnotationExportText = null
        if (destination != null && contents != null) viewModel.saveAnnotationExport(contents, destination)
    }
    val saveCsvAnnotationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(AnnotationExportFormat.CSV.mimeType)
    ) { destination ->
        val contents = pendingAnnotationExportText
        pendingAnnotationExportText = null
        if (destination != null && contents != null) viewModel.saveAnnotationExport(contents, destination)
    }

    fun launchDocumentPicker(onUnavailable: () -> Unit = {}, launch: () -> Unit) {
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            onUnavailable()
            viewModel.showBanner(context.getString(R.string.document_picker_unavailable), isError = true)
        }
    }

    fun exportAnnotations(item: RecentFileItem, format: AnnotationExportFormat) {
        viewModel.prepareAnnotationExport(item, format) { prepared ->
            pendingAnnotationExportText = prepared.contents
            when (format) {
                AnnotationExportFormat.MARKDOWN -> launchDocumentPicker(
                    onUnavailable = { pendingAnnotationExportText = null }
                ) { saveMarkdownAnnotationsLauncher.launch(prepared.fileName) }
                AnnotationExportFormat.TEXT -> launchDocumentPicker(
                    onUnavailable = { pendingAnnotationExportText = null }
                ) { saveTextAnnotationsLauncher.launch(prepared.fileName) }
                AnnotationExportFormat.JSON -> launchDocumentPicker(
                    onUnavailable = { pendingAnnotationExportText = null }
                ) { saveJsonAnnotationsLauncher.launch(prepared.fileName) }
                AnnotationExportFormat.CSV -> launchDocumentPicker(
                    onUnavailable = { pendingAnnotationExportText = null }
                ) { saveCsvAnnotationsLauncher.launch(prepared.fileName) }
            }
        }
    }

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
    var authorFilter by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val marks = remember(context) { LibraryMarks(context) }
    LaunchedEffect(uiState.rawLibraryFiles, marks.values) { marks.resumeReading(uiState.rawLibraryFiles) }
    val options = CollectionOptions(uiState.libraryFilters, authorFilter.toSet(), uiState.sortOrder, uiState.libraryLayout, marks.values, storage, downloadedBookIds)
    val searchedBooks = if (section == UnifiedLibrarySection.LIBRARY) {
        visibleLibraryBooks(uiState, debouncedQuery)
    } else emptyList()
    val collectionBooks = remember(searchedBooks, options) { searchedBooks.filter(options::matches) }
    val advancedFilterCount = uiState.libraryFilters.activeFilterCount() + options.authors.size
    val selectedItems = uiState.contextualActionItems.toList()
    val cloudActions = sftp?.takeIf {
        !cloudLibraryDemo.enabled && !uiState.isSyncEnabled && it.canRemove(selectedItems)
    }
    val openIds = (uiState.openTabs + uiState.textOpenTabs).mapTo(mutableSetOf()) { it.bookId }
    var pendingDownloads by remember(selectedItems.map { it.bookId }, catalog?.libraryId) {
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
    val copyBook = selectedItems.singleOrNull()
    val canCopy = remember(context, copyBook) { copyBook != null && PropertySource(context, copyBook).eligible }
    var transfer by remember(copyBook) { mutableStateOf<PropertySource?>(null) }
    transfer?.let { source ->
        CopyLibraryProperties(source, uiState.rawLibraryFiles, uiState.shelves) { transfer = null }
    }
    LaunchedEffect(selectedItems.lastOrNull()?.bookId, section) {
        if (section != UnifiedLibrarySection.LIBRARY || selectedItems.isEmpty()) return@LaunchedEffect
        val index = collectionBooks.indexOfFirst { it.bookId == selectedItems.last().bookId }
        if (index >= 0) {
            // Wait for the selection sheet to reduce the collection viewport.
            androidx.compose.runtime.withFrameNanos { }
            collectionScroll.reveal(index, options.layout, uiState.libraryState.searchInsideFiles && debouncedQuery.isNotBlank())
        }
    }
    // Selection actions are shelf-scoped while a shelf is open in the Shelves section: delete
    // removes from that shelf instead of deleting the book.
    val isViewingShelf = section == UnifiedLibrarySection.SHELVES && selectedShelfId != null

    fun navigateShelfUp() {
        val parentId = selectedShelfId?.let { id -> uiState.shelves.find { it.id == id } }?.parentShelfId
        selectedShelfId = parentId
    }

    val inTagDetail = section == UnifiedLibrarySection.TAGS && selectedTagId != null
    val navigateBack = {
        if (inTagDetail) selectedTagId = null else navigateShelfUp()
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
        hasSelection = selectedItems.isNotEmpty(),
        isKeyboardOpen = isKeyboardOpen,
        isSearchActive = section == UnifiedLibrarySection.LIBRARY && query.isNotBlank(),
        inShelf = isViewingShelf || inTagDetail,
    )
    BackHandler(enabled = backAction != LibraryBackAction.NONE) {
        when (nextLibraryBackAction(
            hasSelection = selectedItems.isNotEmpty(),
            isKeyboardOpen = isKeyboardOpen,
            isSearchActive = section == UnifiedLibrarySection.LIBRARY && query.isNotBlank(),
            inShelf = isViewingShelf || inTagDetail,
        )) {
            LibraryBackAction.CLEAR_SELECTION -> viewModel.clearContextualAction()
            LibraryBackAction.HIDE_KEYBOARD -> focusManager.clearFocus()
            LibraryBackAction.CLEAR_SEARCH -> {
                query = ""
                focusManager.clearFocus()
            }
            LibraryBackAction.SHELF_UP -> navigateBack()
            LibraryBackAction.NONE -> Unit
        }
    }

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
                            showAboutDialog = true
                        },
                        showFonts = false,
                        showAiSettings = false,
                    )
                }
            }
        ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                val sectionStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                val importBooks: () -> Unit = {
                    launchDocumentPicker {
                        homeImportPicker.launch(
                            libraryImportMimeTypes(uiState.useStrictFileFilter, audiobooksOnly = false)
                        )
                    }
                }
                io.github.fpqc.doxa.shared.ui.SharedAndroidUnifiedScaffold(
                    section = section,
                    showingShelf = isViewingShelf,
                    importDescription = stringResource(R.string.unified_library_import),
                    addAudiobookDescription = stringResource(R.string.listen_add),
                    newShelfLabel = stringResource(R.string.fab_new_shelf),
                    showFloatingActionButton = selectedItems.isEmpty(),
                    onImport = importBooks,
                    onAddAudiobook = { showAudiobookAddSheet = true },
                    onNewShelf = viewModel::showCreateShelfDialog,
                    canPullToSync = (canPullToSync || sftp?.remote?.state != null) && !cloudLibraryDemo.enabled,
                    isRefreshing = uiState.isRefreshing || sftp?.client?.refreshing == true,
                    onRefresh = {
                        if (sftp?.connected == true) sftp.client.pullInventory()
                        else if (sftp?.remote?.state != null) sftp.requireSignIn()
                        if (canPullToSync) viewModel.refreshLibrary()
                    },
                    reduceMotion = rememberReaderMotionPolicy().reduceMotion,
                    bottomBar = {
                        LibraryBottomArea(miniPlayer = {
                            val activeTtsBook = ttsPlayback.bookId
                                ?.takeIf { ttsPlayback.playbackSource == "AUDIOBOOK_TTS" }
                                ?.let { id -> uiState.rawLibraryFiles.firstOrNull { it.bookId == id } }
                            val activeImported = importedPlayback.bookId
                                ?.let { id -> importedAudiobooks.firstOrNull { it.audiobook.bookId == id } }
                            // Narration continues with no TTS service session, so it gets
                            // the first slot: the other branches are necessarily idle then.
                            val activeOverlayBook = overlayBook
                                ?.takeIf { overlayPlayback.hasBook }
                                ?.let { listenBook ->
                                    uiState.rawLibraryFiles.firstOrNull { it.bookId == listenBook.bookId }
                                        ?.toTtsAudiobookUiItem(
                                            overlayProgress?.takeIf { it.bookId == listenBook.bookId }
                                                ?: bookTtsProgress.firstOrNull { it.bookId == listenBook.bookId }
                                        )
                                        ?.copy(
                                            chapter = "Narration · Chapter ${(overlayChapter.takeIf { it >= 0 } ?: 0) + 1}",
                                            narrator = listenBook.mediaOverlay.narrator ?: "Publisher narration",
                                        )
                                }
                            when {
                                activeOverlayBook != null -> {
                                    AudiobookMiniPlayer(
                                        item = activeOverlayBook,
                                        isPlaying = overlayPlayback.isPlaying,
                                        progress = activeOverlayBook.progress,
                                        onTogglePlay = { listenOverlayHost.toggle() },
                                        onExpand = {
                                            audiobookPlayerItem = activeOverlayBook
                                        },
                                        onStop = { listenOverlayHost.stop() }
                                    )
                                }
                                activeTtsBook != null -> {
                                    val item = activeTtsBook.toTtsAudiobookUiItem(bookTtsProgress.firstOrNull { it.bookId == activeTtsBook.bookId })
                                        .copy(chapter = ttsPlayback.chapterTitle ?: "Listening with TTS")
                                    AudiobookMiniPlayer(
                                        item = item,
                                        isPlaying = ttsPlayback.isPlaying,
                                        progress = item.progress,
                                        onTogglePlay = {
                                            if (
                                                ttsPlayback.isPlaying ||
                                                ttsPlayback.isLoading
                                            ) {
                                                viewModel.ttsController.pause()
                                            } else {
                                                viewModel.ttsController.resume()
                                            }
                                        },
                                        onExpand = {
                                            audiobookPlayerItem = item
                                        },
                                        onStop = viewModel.ttsController::stop
                                    )
                                }
                                activeImported != null -> {
                                    val item = activeImported.toUiItem()
                                    val liveProgress = if (importedPlayback.durationMs > 0L) {
                                        importedPlayback.positionMs.toFloat() /
                                                importedPlayback.durationMs.toFloat()
                                    } else {
                                        item.progress
                                    }
                                    AudiobookMiniPlayer(
                                        item = item,
                                        isPlaying = importedPlayback.isPlaying,
                                        progress = liveProgress,
                                        onTogglePlay = {
                                            globalAudiobookController.togglePlay(
                                                onBeforePlay = {
                                                    viewModel.ttsController.stop()
                                                    listenOverlayHost.stop()
                                                }
                                            )
                                        },
                                        onExpand = {
                                            audiobookPlayerItem = item
                                        },
                                        onStop = globalAudiobookController::stop
                                    )
                                }
                            }
                        }) {
                            if (selectedItems.isEmpty()) {
                                LibraryBottomNavigation(
                                    section = section,
                                    onSelect = {
                                        focusManager.clearFocus()
                                        viewModel.setUnifiedLibrarySection(it.persistedValue)
                                    },
                                    onAppearance = { appearance ->
                                        when (appearance) {
                                            io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerAppearance.THEME ->
                                                showThemeSheet = true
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
                                LibrarySelectionSheet(
                                    selected = selectedItems,
                                    onTransferred = viewModel::clearContextualAction,
                                    onRemoveDownloads = cloudActions?.let { { group -> removeCloudBooks(group, false) } },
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
                                    inShelf = isViewingShelf,
                                    onCreateShelf = {
                                        viewModel.showCreateShelfDialogForSelectedBooks(selectedItems.map { it.bookId }.toSet())
                                    },
                                    onShelf = { id ->
                                        viewModel.addSelectedBooksToShelves(setOf(id), selectedItems.map { it.bookId }.toSet())
                                    },
                                    onSelectAll = {
                                        if (section == UnifiedLibrarySection.LIBRARY) viewModel.selectAllLibraryFiles(collectionBooks)
                                        else viewModel.selectAllLibraryFiles()
                                    },
                                    onPin = { viewModel.togglePinForContextualItems(isHome = false) },
                                    onAddToShelf = { viewModel.openAddSelectedToShelf(selectedItems.map { it.bookId }.toSet()) },
                                    onTag = { viewModel.openTagSelection(selectedItems.map { it.bookId }.toSet()) },
                                    onInfo = selectedItems.singleOrNull()?.let { item ->
                                        {
                                            selectedBookForInfo = item
                                            showSelectedBookInfo = true
                                        }
                                    },
                                    onSave = selectedItems.singleOrNull()
                                        ?.takeIf { it.canExportOriginalFile() || sftp?.client?.record(it.bookId) != null }
                                        ?.let { item ->
                                            {
                                                pendingSaveOriginalItem = item
                                                launchDocumentPicker(
                                                    onUnavailable = { pendingSaveOriginalItem = null }
                                                ) { saveOriginalLauncher.launch(item.suggestedOriginalFileName()) }
                                            }
                                        },
                                    onShare = selectedItems.singleOrNull()
                                        ?.takeIf { it.canExportOriginalFile() }
                                        ?.let { item -> { shareOriginal(item) } },
                                    onExportAnnotations = selectedItems.singleOrNull()
                                        ?.let { item -> { showAnnotationExportFormatDialogFor = item } },
                                    // Inside a shelf, "delete" means remove from that shelf; on the
                                    // library surface it stays a destructive permanent delete.
                                    onDelete = {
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
                                )
                            }
                        }
                    },
                    topBar = {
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
                                selectedShelf = selectedShelfId?.takeIf { isViewingShelf }?.let { id -> uiState.shelves.find { it.id == id } },
                                onBackFromShelf = navigateBack,
                                titleOverride = if (section == UnifiedLibrarySection.TAGS) {
                                    selectedTagId?.let { id -> uiState.allTags.find { it.id == id }?.name }
                                } else null,
                                uiState = uiState,
                                onAccountClick = { scope.launch { accountDrawerState.open() } },
                                searchQuery = if (section == UnifiedLibrarySection.LIBRARY) query else null,
                                onSearchQueryChange = { query = it },
                                searchInsideFiles = uiState.libraryState.searchInsideFiles,
                                onSearchInsideFilesChange = viewModel::setSearchInsideFiles,
                                openTabs = openTabs,
                                onOpenTabSelected = viewModel::switchTab,
                                onOpenTabClosed = viewModel::closeTabFromLibrary,
                                onTabOrderCommitted = viewModel::reorderTabs,
                                onCloseAllTabs = if (openTabs.size > 1) {
                                    { showCloseAllTabsDialog = true }
                                } else {
                                    null
                                },
                            )
                        }
                    },
                    sectionContent = { displayedSection, padding ->
                        sectionStates.SaveableStateProvider(displayedSection.name) {
                            when (displayedSection) {
                                UnifiedLibrarySection.HOME -> ReadingHome(
                                    uiState = uiState,
                                    state = homeScroll,
                                    onLibrary = { viewModel.setUnifiedLibrarySection(UnifiedLibrarySection.LIBRARY.persistedValue) },
                                    onBookClick = { viewModel.onRecentFileClicked(it) },
                                    onBookLongClick = viewModel::onRecentItemLongPress,
                                    modifier = Modifier.padding(padding),
                                )
                                UnifiedLibrarySection.LIBRARY -> LibraryCollection(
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
                                UnifiedLibrarySection.AUDIOBOOKS -> AudiobooksLibrarySection(
                                    modifier = Modifier.padding(padding),
                                    audiobooks = importedAudiobooks,
                                    libraryBooks = uiState.rawLibraryFiles,
                                    ttsProgress = bookTtsProgress,
                                    playback = importedPlayback,
                                    ttsPlayback = io.github.fpqc.doxa.shared.SharedBookTtsListenState(
                                        connected = ttsPlayback.playbackSource == "AUDIOBOOK_TTS",
                                        bookId = ttsPlayback.bookId,
                                        isPlaying = ttsPlayback.isPlaying,
                                        isLoading = ttsPlayback.isLoading,
                                    ),
                                    activeItemId = activeListeningItemId,
                                    onAudiobookClick = { item ->
                                        val shouldStart = item.isTts &&
                                                shouldAutoStartTtsAudiobook(item.sourceBook?.bookId, ttsPlayback)

                                        if (shouldStart) {
                                            viewModel.ttsController.connect()
                                        }

                                        audiobookPlayerItem =
                                            if (item.isTts && !shouldStart) item.copy(autoStart = false)
                                            else item
                                    },
                                    onListenWithTtsClick = { book ->
                                        // Card tap only opens the player. Playback starts from
                                        // a play button (row or sheet), never from opening.
                                        audiobookPlayerItem = book
                                            .toTtsAudiobookUiItem(
                                                bookTtsProgress.firstOrNull { it.bookId == book.bookId }
                                            )
                                            .copy(autoStart = false)
                                    },
                                    onPlayTtsClick = { book ->
                                        viewModel.ttsController.connect()
                                        audiobookPlayerItem = book
                                            .toTtsAudiobookUiItem(
                                                bookTtsProgress.firstOrNull { it.bookId == book.bookId }
                                            )
                                            .copy(autoStart = true)
                                    },
                                    onPlayAudiobookClick = { item ->
                                        audiobookPlayerItem = item.copy(autoStart = true)
                                    },
                                    onAddAudiobookClick = {
                                        showAudiobookAddSheet = true
                                    }
                                )
                                UnifiedLibrarySection.SHELVES -> {
                                    val shelfBeingAddedTo = shelfIdAddingBooks?.let { id -> uiState.shelves.find { it.id == id } }
                                    if (shelfBeingAddedTo != null) {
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
                                            selectedBookIds = uiState.booksSelectedForAdding,
                                            addBooksSource = uiState.addBooksSource,
                                            sortOrder = uiState.sortOrder,
                                            downloadingBookIds = uiState.downloadingBookIds,
                                            usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
                                            onSortOrderChange = viewModel::setSortOrder,
                                            onSourceChange = viewModel::setAddBooksSource,
                                            onBookClick = { viewModel.toggleBookSelectionForAdding(it.bookId) },
                                            onAddSelectedBooks = { viewModel.addBooksToShelf(shelfBeingAddedTo.id) },
                                            onBack = { shelfIdAddingBooks = null }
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
                                            onShelfSelected = { selectedShelfId = it.id },
                                            onBreadcrumbNavigate = { shelfId -> selectedShelfId = shelfId },
                                            onSortOrderChange = viewModel::setSortOrder,
                                            onRenameShelf = { shelfId -> shelfIdPendingRename = shelfId },
                                            onDeleteShelf = { shelfId -> shelfIdPendingDelete = shelfId },
                                            onAddBooks = { shelfId -> shelfIdAddingBooks = shelfId },
                                            onBookClick = viewModel::onRecentFileClicked,
                                            onBookLongClick = viewModel::onRecentItemLongPress,
                                            )
                                    }
                                }
                                UnifiedLibrarySection.TAGS -> UnifiedTagsSection(
                                    modifier = Modifier.padding(padding),
                                    tags = uiState.allTags,
                                    books = uiState.rawLibraryFiles,
                                    selectedTagId = selectedTagId,
                                    selectedBookIds = uiState.contextualActionItems.mapTo(mutableSetOf()) { it.bookId },
                                    downloadingBookIds = uiState.downloadingBookIds,
                                    usePdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
                                    useListView = uiState.unifiedShelfListView,
                                    widthSizeClass = widthSizeClass,
                                    sortOrder = uiState.sortOrder,
                                    onTagSelected = { selectedTagId = it },
                                    onListViewChange = viewModel::setUnifiedShelfListView,
                                    onSortOrderChange = viewModel::setSortOrder,
                                    onBookClick = viewModel::onRecentFileClicked,
                                    onBookLongClick = viewModel::onRecentItemLongPress,
                                )
                                UnifiedLibrarySection.FOLDERS -> UnifiedFoldersSection(
                                    modifier = Modifier.padding(padding),
                                    folders = uiState.syncedFolders,
                                    allRecentFiles = uiState.rawLibraryFiles,
                                    isLoading = uiState.isLoading,
                                    onAddFolder = { launchDocumentPicker { folderPicker.launch(null) } },
                                    onScan = viewModel::scanSyncedFolder,
                                    onSyncMetadata = viewModel::syncFolderMetadata,
                                    onToggleLocalSync = viewModel::setFolderLocalSyncEnabled,
                                    onEditFolderFilters = viewModel::updateFolderFilters,
                                    onRemove = viewModel::removeSyncedFolder,
                                    cloudFolderSelection = cloudFolderSelection.takeIf { canUseCloudFolderSync },
                                    cloudSyncEnabled = uiState.isSyncEnabled,
                                    isProUser = canUseCloudFolderSync,
                                    onCloudFolderSettings = if (canUseCloudFolderSync) {
                                        {
                                            navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.FOLDER_SYNC_SETTINGS)
                                        }
                                    } else null,
                                    onIncomingCloudFolder = if (canUseCloudFolderSync) {
                                        { rootId -> viewModel.showIncomingCloudFolderPrompt(rootId) }
                                    } else null,
                                )
                                UnifiedLibrarySection.CATALOGS -> if (!BuildConfig.IS_OFFLINE) {
                                    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                                        OpdsTab(
                                            localLibraryFiles = uiState.rawLibraryFiles,
                                            onBookDownloaded = { uri: Uri, title: String ->
                                                viewModel.showBanner(context.getString(R.string.banner_downloaded, title))
                                                viewModel.onFileSelected(uri, isFromRecent = false)
                                            },
                                            onReadBook = viewModel::onRecentFileClicked,
                                            onStreamBook = { entry, catalog ->
                                                viewModel.streamOpdsBook(entry.id, entry.title, entry.pseUrlTemplate!!, entry.pseCount!!, catalog?.id)
                                            },
                                            onDeleteCatalogStreams = viewModel::deleteStreamedBooksForCatalog,
                                            onShowBanner = viewModel::showBanner,
                                            syncedFolders = uiState.syncedFolders
                                        )
                                    }
                                }
                            }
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

    if (showAudiobookAddSheet) {
        AudiobookAddSheet(
            onChooseFiles = {
                showAudiobookAddSheet = false
                launchDocumentPicker {
                    audiobookMultiplePicker.launch(
                        libraryImportMimeTypes(uiState.useStrictFileFilter, audiobooksOnly = true)
                    )
                }
            },
            onChooseFolder = {
                showAudiobookAddSheet = false
                launchDocumentPicker { audiobookFolderPicker.launch(null) }
            },
            onDismiss = {
                showAudiobookAddSheet = false
            }
        )
    }
    audiobookPlayerItem?.let { item ->
        AudiobookPlayerSheet(
            item = item,
            onBeforePlay = {
                when (
                    io.github.fpqc.doxa.shared.sharedListeningHandoff(
                        io.github.fpqc.doxa.shared.SharedListeningTarget.IMPORTED_AUDIOBOOK,
                    )
                ) {
                    // An imported audiobook wins over generated listening of
                    // either kind: TTS synthesis and publisher narration both
                    // stop, so two real-audio sources never play at once.
                    io.github.fpqc.doxa.shared.SharedListeningHandoff.STOP_TTS -> {
                        viewModel.ttsController.stop()
                        listenOverlayHost.stop()
                    }
                    io.github.fpqc.doxa.shared.SharedListeningHandoff.STOP_AUDIOBOOK -> Unit
                }
            },
            onDismiss = { audiobookPlayerItem = null },
            getAuthToken = viewModel::getAuthToken,
            listenTtsController = listenTtsController,
        )
    }
    if (showThemeSheet) {
        AppThemeBottomSheet(
            uiState = uiState,
            onThemeModeChanged = viewModel::setAppThemeMode,
            onContrastOptionChanged = viewModel::setAppContrastOption,
            onTextDimFactorLightChanged = viewModel::setAppTextDimFactorLight,
            onTextDimFactorDarkChanged = viewModel::setAppTextDimFactorDark,
            onSeedColorChanged = viewModel::setAppSeedColor,
            onCustomThemeAdded = viewModel::addCustomAppTheme,
            onCustomThemeDeleted = viewModel::deleteCustomAppTheme,
            onDismiss = { showThemeSheet = false }
        )
    }
    if (showAboutDialog) {
        AboutDialog(onDismiss = { showAboutDialog = false })
    }
    if (showPermanentDeleteConfirmation) {
        LibraryDeletionWarning(
            books = selectedItems,
            cloudHost = cloudActions?.catalog?.value?.destination?.host,
            hasCloudCopies = cloudLibraryDemo.enabled || uiState.isSyncEnabled ||
                selectedItems.any { it.bookId in downloadedBookIds || it.bookId in catalog?.books.orEmpty() } ||
                (uiState.isFolderSyncEnabled && selectedItems.any { it.sourceFolderUri != null }),
            dismiss = { showPermanentDeleteConfirmation = false },
            confirm = {
                if (cloudActions != null) removeCloudBooks(selectedItems, true)
                else viewModel.deleteContextualItemsPermanently()
                showPermanentDeleteConfirmation = false
            },
        )
    }
    shelfIdPendingRename?.let { shelfId ->
        val shelf = uiState.shelves.find { it.id == shelfId }
        if (shelf != null) {
            ShelfRenameDialog(
                initialName = shelf.name,
                onConfirm = { newName ->
                    viewModel.renameShelf(shelfId, newName)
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
                viewModel.deleteShelf(shelfId)
                shelfIdPendingDelete = null
                if (selectedShelfId == shelfId) selectedShelfId = null
            },
            onDismiss = { shelfIdPendingDelete = null }
        )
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
    if (showRemoveSelectedFromShelfConfirmation) {
        val shelf = selectedShelfId?.let { id -> uiState.shelves.find { it.id == id } }
        ShelfRemoveSelectedDialog(
            count = selectedItems.size,
            shelfName = shelf?.name ?: "",
            onConfirm = {
                viewModel.removeContextualItemsFromShelf()
                showRemoveSelectedFromShelfConfirmation = false
            },
            onDismiss = { showRemoveSelectedFromShelfConfirmation = false }
        )
    }
    showAnnotationExportFormatDialogFor?.let { item ->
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
            onDismiss = { showAnnotationExportFormatDialogFor = null },
            onExport = { format ->
                showAnnotationExportFormatDialogFor = null
                exportAnnotations(item, format)
            }
        )
    }
    HydratedFileInfoDialog(
        item = selectedBookForInfo,
        isVisible = showSelectedBookInfo,
        uiState = uiState,
        viewModel = viewModel,
        onDismiss = {
            showSelectedBookInfo = false
            selectedBookForInfo = null
        },
        onOpenTags = { bookId -> viewModel.openTagSelection(setOf(bookId)) }
    )
    if (uiState.showCreateShelfDialog) {
        UnifiedCreateShelfDialog(viewModel::createShelf, viewModel::dismissCreateShelfDialog)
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

/** Home import routes audio to Listen even when a provider hides the file extension. */
private fun isAudiobookImportUri(context: android.content.Context, uri: Uri): Boolean {
    if (context.contentResolver.getType(uri)?.startsWith("audio/") == true) return true
    val name = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
    return AudiobookImporter.isSupportedAudiobookFileName(name)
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
