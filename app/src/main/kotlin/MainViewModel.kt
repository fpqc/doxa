/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
// MainViewModel.kt
@file:Suppress("DEPRECATION", "ANNOTATION_WILL_BE_APPLIED_ALSO_TO_PROPERTY_OR_FIELD")

package io.github.fpqc.doxa

import io.github.fpqc.doxa.paginatedreader.data.CapturedPosition
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import io.github.fpqc.doxa.audiobook.NowListeningHost
import io.github.fpqc.doxa.tts.TtsController
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import io.github.fpqc.doxa.data.BookMetadataEdit
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFileDao
import io.github.fpqc.doxa.opds.OpdsStreamVault
import io.github.fpqc.doxa.shared.opds.OpdsStreamReference
import io.github.fpqc.doxa.data.LocalSyncUtils
import io.github.fpqc.doxa.data.PERSISTED_URI_GRANT_FLAGS
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.TagEntity
import io.github.fpqc.doxa.data.effectiveReadingPositionModifiedTimestamp
import io.github.fpqc.doxa.data.getUri
import io.github.fpqc.doxa.epub.CalibreBundleExtractor
import io.github.fpqc.doxa.epub.CalibreBundleResult
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.ImportedFileCache
import io.github.fpqc.doxa.epub.MobiParser
import io.github.fpqc.doxa.search.GlobalSearchIndexRequest
import io.github.fpqc.doxa.search.GlobalSearchIndexer
import io.github.fpqc.doxa.search.GlobalSearchLog
import io.github.fpqc.doxa.search.GlobalSearchSession
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchBookResult
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchPolicy
import io.github.fpqc.doxa.shared.search.SharedLibrarySearchDeepLink
import java.util.concurrent.atomic.AtomicInteger
import io.github.fpqc.doxa.epub.hasReadableExtractedContent
import io.github.fpqc.doxa.ml.SpeechBubble
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchHit
import io.github.fpqc.doxa.paginatedreader.data.BookProcessingWorker
import io.github.fpqc.doxa.pdf.PdfCoverGenerator
import io.github.fpqc.doxa.pdf.PDF_BLANK_PAGE_PERSISTENCE_TAG
import io.github.fpqc.doxa.pdf.PdfHighlightColor
import io.github.fpqc.doxa.pdf.PdfUserHighlight
import io.github.fpqc.doxa.pdf.toSharedPdfHighlightAnnotation
import io.github.fpqc.doxa.pdf.PdfiumCoreProvider
import io.github.fpqc.doxa.pdf.PdfiumEngineProvider
import io.github.fpqc.doxa.pdf.PdfiumAnnotationExporter
import io.github.fpqc.doxa.pdf.ReflowWorker
import io.github.fpqc.doxa.pdf.pdfLayoutDebugSummary
import io.github.fpqc.doxa.pdf.remapPdfAnnotationsForLayoutChange
import io.github.fpqc.doxa.pdf.remapPdfBookmarksJsonForLayoutChange
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.pptx.PptxCoverGenerator
import io.github.fpqc.doxa.shared.AnnotationExportDocument
import io.github.fpqc.doxa.shared.AnnotationExportFormat
import io.github.fpqc.doxa.shared.AnnotationExportFormatter
import io.github.fpqc.doxa.shared.AndroidShareArtifactManager
import io.github.fpqc.doxa.shared.keepNonEmptyJson
import io.github.fpqc.doxa.shared.EpubAnnotationSerializer
import io.github.fpqc.doxa.shared.SharedFileCapabilities
import io.github.fpqc.doxa.shared.SharedGoogleFontsDownloadOutcome
import io.github.fpqc.doxa.shared.googleFontCatalogEntry
import io.github.fpqc.doxa.shared.googleFontDownloadExtension
import io.github.fpqc.doxa.shared.googleFontDownloadUrlFromCss
import io.github.fpqc.doxa.shared.SharedLibraryEditor
import io.github.fpqc.doxa.shared.SharedImportOutcomeCounts
import io.github.fpqc.doxa.shared.SharedImportPlanner
import io.github.fpqc.doxa.shared.MobileStartupBehavior
import io.github.fpqc.doxa.shared.mobileStartupBehaviorAllowsReaderRestore
import io.github.fpqc.doxa.shared.MobileImportOutcome
import io.github.fpqc.doxa.shared.record
import io.github.fpqc.doxa.shared.MobileExternalFileCloseAction
import io.github.fpqc.doxa.shared.mobileExternalFileCloseAction
import io.github.fpqc.doxa.shared.MobileReaderSessionRestoreAction
import io.github.fpqc.doxa.shared.MAX_SYNCED_FOLDER_COUNT
import io.github.fpqc.doxa.shared.AppTabGroup
import io.github.fpqc.doxa.shared.MAX_OPEN_TABS_PER_KIND
import io.github.fpqc.doxa.shared.ReaderTabKind
import io.github.fpqc.doxa.shared.canOpenMobileTab
import io.github.fpqc.doxa.shared.isDerivedReflowBookId
import io.github.fpqc.doxa.shared.readerTabKind
import io.github.fpqc.doxa.shared.SyncedFolderAddDecision
import io.github.fpqc.doxa.shared.AppShelfAction
import io.github.fpqc.doxa.shared.AppReaderSessionAction
import io.github.fpqc.doxa.shared.PdfSplitOrientation
import io.github.fpqc.doxa.shared.PdfSplitPane
import io.github.fpqc.doxa.shared.PdfSplitPaneState
import io.github.fpqc.doxa.shared.PdfSplitWorkspaceAction
import io.github.fpqc.doxa.shared.PdfSplitWorkspaceJson
import io.github.fpqc.doxa.shared.PdfSplitWorkspaceState
import io.github.fpqc.doxa.shared.recoverMissingPanes
import io.github.fpqc.doxa.shared.samePdfDocument
import io.github.fpqc.doxa.shared.cloudFolderRootId
import io.github.fpqc.doxa.shared.syncedFolderAddDecision
import io.github.fpqc.doxa.shared.withSyncedFolder
import io.github.fpqc.doxa.shared.withoutSyncedFolder
import io.github.fpqc.doxa.shared.withSyncedFolderFileTypes
import io.github.fpqc.doxa.shared.withSyncedFolderLocalSync
import io.github.fpqc.doxa.shared.DoxaThemeSeed
import io.github.fpqc.doxa.shared.AppAction as SharedAppAction
import io.github.fpqc.doxa.shared.LibraryAction as SharedLibraryAction
import io.github.fpqc.doxa.shared.LibraryTagPolicy
import io.github.fpqc.doxa.shared.NavigationEvent
import io.github.fpqc.doxa.shared.reduce
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.ExperimentalSerializationApi
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.util.UUID
import android.os.Bundle
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Result of checking a folder-backed book before opening it. A malformed or
 * unregistered app-private URI is deliberately not treated as a missing file:
 * deleting the library row would hide an account/path-integrity problem.
 */
private data class FolderBookLocation(
    val uri: Uri?,
    val canConfirmMissing: Boolean,
)

private const val BANNER_AUTO_DISMISS_MILLIS = 3_000L
internal fun shouldFlushBookMetadataToCloud(isFolderBook: Boolean, isSyncEnabled: Boolean): Boolean =
    isFolderBook || isSyncEnabled

/**
 * Captures a remote read failure so the caller's `try`/`catch` still sees it.
 *
 * `async` children that fail cancel their `coroutineScope`, and that failure is
 * then rethrown at the scope boundary - after a `try`/`catch` placed inside the
 * scope body. A rejected Firestore read (for example PERMISSION_DENIED while a
 * sign-out races a running sync) therefore escaped as an uncaught
 * `FirebaseFirestoreException` and crashed the process. Keeping the failure in
 * a `Result` leaves the throw on the caller's stack, where normal error handling
 * applies. Cancellation is never captured.
 */
internal suspend fun <T> captureRemoteFailure(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        Result.failure(error)
    }

@kotlin.OptIn(ExperimentalSerializationApi::class)
@UnstableApi
open class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext: Context = application.applicationContext
    private val appGraph = AndroidAppGraph(appContext)
    private val bookStore = appGraph.bookStore
    private val folderMirrorStore = appGraph.folderMirrorStore
    private val bookArtifactStore = appGraph.bookArtifactStore
    private val legacyMigrationStore = appGraph.legacyMigrationStore
    private val libraryStore = appGraph.libraryStore
    private val pdfTextRepository get() = appGraph.pdfTextRepository
    private val bookCacheDao get() = appGraph.bookCacheDao
    private val epubParser get() = appGraph.epubParser
    private val mobiParser get() = appGraph.mobiParser
    private val fb2Parser get() = appGraph.fb2Parser
    private val odtParser get() = appGraph.odtParser
    private val singleFileImporter get() = appGraph.singleFileImporter
    private val bookImporter get() = appGraph.bookImporter
    private val pageLayoutRepository get() = appGraph.pageLayoutRepository
    private val pdfRichTextRepository get() = appGraph.pdfRichTextRepository
    private val pdfTextBoxRepository get() = appGraph.pdfTextBoxRepository
    private val pdfHighlightRepository get() = appGraph.pdfHighlightRepository
    private val pdfAnnotationRepository get() = appGraph.pdfAnnotationRepository

    private val prefs: SharedPreferences =
        application.getSharedPreferences("reader_user_prefs", Context.MODE_PRIVATE)
    private val restoredPdfSplitWorkspace = PdfSplitWorkspaceJson.decodeOrEmpty(
        prefs.getString(KEY_PDF_SPLIT_WORKSPACE, null),
    )
    private val _prefsUpdateFlow = MutableStateFlow(0L)
    private val prefsListener: SharedPreferences.OnSharedPreferenceChangeListener
    private val libraryStateProjector = LibraryStateProjector(AndroidFolderPathResolver())
    private val libraryMutationController by lazy {
        appGraph.libraryMutationController()
    }
    private val importMutex = Mutex()
    private val epubRecoveryMutex = Mutex()
    /** In-memory content index for library-wide inside-files search. */
    private val globalSearchSession = GlobalSearchSession(appContext.filesDir)
    private val globalSearchQueryGeneration = AtomicInteger(0)

    /** (bookId, hash) set the index was last reconciled against; null = dirty. */
    @Volatile
    private var globalSearchLibrarySignature: String? = null
    private val _navigationEvent = Channel<NavigationEvent>(Channel.BUFFERED)
    @Suppress("unused")
    val navigationEvent = _navigationEvent.receiveAsFlow()
    private val _temporaryExternalOpenFinished = Channel<Unit>(Channel.BUFFERED)
    val temporaryExternalOpenFinished = _temporaryExternalOpenFinished.receiveAsFlow()
    private var bannerDismissJob: Job? = null
    private var bannerDismissGeneration = 0L
    private var pendingSwitchDeferred: CompletableDeferred<Boolean>? = null
    private var externalOpenedBookId: String? = null
    private var temporaryExternalSessionBookId: String? = null
    private var startedActivityCountForFlush = 0
    private val readerWrites = ReaderStateWrites(viewModelScope)
    private val readerMetadata = ReaderMetadataFlushes(
        viewModelScope, { sftp?.client?.dirty(it) }, ::flushFolderMetadata
    )
    private val bookmarkPersistence = ReaderBookmarkPersistence(
        viewModelScope, bookStore, readerWrites, readerMetadata::schedule
    )
    private val positions = ReaderPositionPersistence(
        bookStore, readerWrites, ::selectedBookRowForManagedFile, readerMetadata::schedule
    )
    internal val annotationWrites = io.github.fpqc.doxa.epubreader.AnnotationWrites(viewModelScope)

    /**
     * Cold-start gate: set once the library DB emits, so the splash can stay
     * until the first projected library is available instead of flashing an
     * empty Home. A timeout in init flips [startupGatePassed] regardless, so
     * a slow DB can never pin the splash.
     */
    private val _libraryReady = MutableStateFlow(false)
    val isLibraryReady: StateFlow<Boolean> = _libraryReady.asStateFlow()
    private val _startupGatePassed = MutableStateFlow(false)
    val startupGatePassed: StateFlow<Boolean> = _startupGatePassed.asStateFlow()

    /**
     * Runs [block] on IO after the library DB emits plus [delayMillis].
     * Keeps folder scans and session restore off the
     * first-frame critical path. Timing only — no work is skipped.
     */
    private fun launchPostLibraryReady(
        delayMillis: Long = 2000,
        block: suspend () -> Unit,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                withTimeoutOrNull(10_000) {
                    libraryFlow.map { it.first }.first()
                }
            }
            delay(delayMillis)
            runCatching { block() }
                .onFailure { Timber.e(it, "Post-startup task failed") }
        }
    }

    private val comics = ComicDetection(
        viewModelScope,
        testBook = {
            uiState.value.contextualActionItems.firstOrNull { it.type == FileType.CBZ }
                ?: uiState.value.allRecentFiles.firstOrNull { it.type == FileType.CBZ }
        },
        banner = { text, error -> showBanner(text, isError = error) },
    )
    val speechBubbleModelDownloadProgress = comics.speechBubbleModelDownloadProgress

    fun hasCachedSpeechBubbles(documentId: String, pageIndex: Int) =
        comics.hasCachedSpeechBubbles(documentId, pageIndex)

    fun testSpeechBubbleDetection(context: Context) = comics.testSpeechBubbleDetection(context)
    fun testPanelDetection(context: Context) = comics.testPanelDetection(context)
    fun isSpeechBubbleModelAvailable(context: Context) = comics.isSpeechBubbleModelAvailable(context)
    fun downloadSpeechBubbleModel(context: Context) = comics.downloadSpeechBubbleModel(context)

    data class PageModificationResult(
        val layout: List<VirtualPage>,
        val annotations: Map<Int, List<PdfAnnotation>>,
        val bookmarksJson: String
    )

    // Connecting creates TtsService. Keep it lazy so browsing the app never starts
    // the user's system TTS engine; TtsController.start() connects on demand.
    private val ttsControllerDelegate = lazy { TtsController(appContext) }
    val ttsController by ttsControllerDelegate

    // The listen surfaces the reader has to keep audible and quiet read-aloud around. Owned by the
    // ViewModel, not a composable: a configuration change (theme, locale, font scale) recreates the
    // activity, and a remembered host would come back with a disconnected controller while the
    // media service keeps playing, leaving the reader with no bar and no gate.
    private val nowListeningHostDelegate = lazy {
        NowListeningHost(appContext)
    }
    val nowListeningHost by nowListeningHostDelegate

    private val _internalState = MutableStateFlow(
        ReaderScreenState(
            renderMode = try {
                val defaultMode = if (isModBuild) RenderMode.PAGINATED else RenderMode.VERTICAL_SCROLL
                val savedRenderModeName = prefs.getString(
                    KEY_RENDER_MODE, defaultMode.name
                )
                RenderMode.valueOf(
                    savedRenderModeName ?: defaultMode.name
                )
            } catch (_: IllegalArgumentException) {
                RenderMode.VERTICAL_SCROLL
            },
            libraryState = LibraryState(
                sortOrder = try {
                    val savedSortOrderName = prefs.getString(
                        KEY_SORT_ORDER, SortOrder.RECENT.name
                    )
                    when (savedSortOrderName) {
                        null -> SortOrder.RECENT
                        else -> SortOrder.valueOf(savedSortOrderName)
                    }
                } catch (_: IllegalArgumentException) {
                    SortOrder.RECENT
                },
                filters = LibraryFilters(
                    fileTypes = prefs.getStringSet(KEY_FILTER_FILE_TYPES, emptySet())?.mapNotNull {
                        runCatching { FileType.valueOf(it) }.getOrNull()
                    }?.filterTo(mutableSetOf()) { it in ANDROID_READABLE_FILE_TYPES } ?: emptySet(),
                    sourceFolders = prefs.getStringSet(KEY_FILTER_FOLDERS, emptySet()) ?: emptySet(),
                    readStatus = runCatching {
                        ReadStatusFilter.valueOf(prefs.getString(KEY_FILTER_READ_STATUS, ReadStatusFilter.ALL.name) ?: ReadStatusFilter.ALL.name)
                    }.getOrDefault(ReadStatusFilter.ALL),
                    tagIds = prefs.getStringSet(KEY_FILTER_TAG_IDS, emptySet()) ?: emptySet(),
                ),
                libraryPage = prefs.getInt(
                    KEY_LIBRARY_SCREEN_START_PAGE,
                    0,
                ).coerceIn(0, if (BuildConfig.IS_OFFLINE) 2 else 3),
                searchInsideFiles = prefs.getBoolean(KEY_SEARCH_INSIDE_FILES, false),
            ),
            shelfState = AppShelfState(
                // Library Beta navigates shelves inside its own section, so a shelf id
                // persisted by a release that still had the standalone Library screen
                // must not be restored — there is no longer a screen to restore it into.
                viewingShelfId = null,
                isAddingBooks = prefs.getBoolean(KEY_LAST_ADDING_BOOKS_TO_SHELF, false),
                addBooksSource = try {
                    val savedSourceName = prefs.getString(
                        KEY_ADD_BOOKS_SOURCE, AddBooksSource.UNSHELVED.name
                    )
                    AddBooksSource.valueOf(savedSourceName ?: AddBooksSource.UNSHELVED.name)
                } catch (_: IllegalArgumentException) {
                    AddBooksSource.UNSHELVED
                },
            ),
            mainScreenStartPage = prefs.getInt(KEY_MAIN_SCREEN_START_PAGE, 0).coerceIn(0, 2),
            unifiedLibrarySection = prefs.getInt(KEY_UNIFIED_LIBRARY_SECTION, 0)
                .coerceIn(0, io.github.fpqc.doxa.shared.ui.MobileUnifiedLibrarySection.MAX_PERSISTED_VALUE),
            libraryLayout = prefs.readLibraryLayout(),
            unifiedShelfListView = prefs.getBoolean(KEY_UNIFIED_LIBRARY_SHELF_LIST_VIEW, true),
            pdfSplitWorkspace = restoredPdfSplitWorkspace,
            syncedFolders = loadSyncedFoldersFromPrefs(),
            lastFolderScanTime = if (prefs.contains(KEY_LAST_FOLDER_SCAN_TIME)) prefs.getLong(
                KEY_LAST_FOLDER_SCAN_TIME, 0L
            )
            else null,
            pinState = AppPinState(
                homeBookIds = prefs.getStringSet(KEY_PINNED_HOME, emptySet()) ?: emptySet(),
                libraryBookIds = prefs.getStringSet(KEY_PINNED_LIBRARY, emptySet()) ?: emptySet(),
            ),
            tabState = prefs.readTabState(appContext.resources.configuration.smallestScreenWidthDp),
            externalFileBehavior = prefs.getString(KEY_EXTERNAL_FILE_BEHAVIOR, "ASK") ?: "ASK",
            startupBehavior = MobileStartupBehavior.fromPersisted(
                prefs.getString(KEY_STARTUP_BEHAVIOR, null),
            ),
            useStrictFileFilter = prefs.getBoolean(KEY_USE_STRICT_FILE_FILTER, false),
            usePdfFileNameAsDisplayName = prefs.getBoolean(KEY_USE_PDF_FILE_NAME_AS_DISPLAY_NAME, false),
            isScreenCaptureProtectionEnabled = prefs.getBoolean(KEY_SCREEN_CAPTURE_PROTECTION, false),
            appAppearance = AppAppearanceState(
                themeMode = try {
                    AppThemeMode.valueOf(prefs.getString(KEY_APP_THEME_MODE, AppThemeMode.SYSTEM.name) ?: AppThemeMode.SYSTEM.name)
                } catch (_: Exception) { AppThemeMode.SYSTEM },
                contrastOption = try {
                    AppContrastOption.valueOf(prefs.getString(KEY_APP_CONTRAST_OPTION, AppContrastOption.STANDARD.name) ?: AppContrastOption.STANDARD.name)
                } catch (_: Exception) { AppContrastOption.STANDARD },
                textDimFactorLight = prefs.getFloat(KEY_APP_TEXT_DIM_FACTOR_LIGHT, prefs.getFloat(KEY_APP_TEXT_DIM_FACTOR, 1.0f)),
                textDimFactorDark = prefs.getFloat(KEY_APP_TEXT_DIM_FACTOR_DARK, prefs.getFloat(KEY_APP_TEXT_DIM_FACTOR, 1.0f)),
                seedColor = when {
                    prefs.contains(KEY_APP_SEED_COLOR) -> androidx.compose.ui.graphics.Color(prefs.getInt(KEY_APP_SEED_COLOR, 0))
                    prefs.getBoolean(KEY_APP_DYNAMIC_COLOR, false) -> null
                    else -> DoxaThemeSeed
                },
                fontPreference = loadAppFontPreference(prefs),
                customThemes = loadCustomAppThemes(prefs),
            )
        )
    )

    private suspend fun prepareBookForImport(externalUri: Uri): AndroidPreparedImport? = withContext(Dispatchers.IO) {
        val displayName = getFileNameFromUri(externalUri, appContext)
        var type = getFileTypeFromUri(externalUri, appContext)

        val hash = FileHasher.calculateSha256 {
            appContext.contentResolver.openInputStream(externalUri)
        }
        if (hash == null) {
            Timber.e("Failed to process file hash for $externalUri")
            return@withContext null
        }

        val existingItem = bookStore.getFileByBookId(hash)
        if (existingItem != null) {
            val pendingRemoval = pendingExternalFileRemovals()
                .firstOrNull { it.bookId == hash }
            if (pendingRemoval != null) {
                deletePendingExternalFileRemoval(
                    pendingRemoval.copy(uriString = pendingRemoval.uriString ?: existingItem.uriString)
                )
            } else {
                val restored = bookImporter.restoreOriginal(existingItem, externalUri, type, bookStore)
                if (restored != null) {
                    val uri = requireNotNull(restored.uriString)
                    return@withContext AndroidPreparedImport(
                        internalUri = uri.toUri(),
                        result = io.github.fpqc.doxa.shared.ImportResult(uri, hash, restored.type),
                        restoredBook = restored
                    )
                }
                Timber.i("Book with ID: $hash already exists. Skipping import.")
                return@withContext null
            }
        }

        val fileName = displayName ?: ""
        if (fileName.endsWith(".zip", ignoreCase = true) || type == FileType.CBZ) {
            val bundleResult = CalibreBundleExtractor.processZip(appContext, externalUri, hash, bookImporter, bookArtifactStore)

            Timber.d("MainViewModel: Calibre processZip returned: $bundleResult")

            if (bundleResult != null) {
                return@withContext AndroidPreparedImport(
                    internalUri = bundleResult.internalBookUri,
                    result = io.github.fpqc.doxa.shared.ImportResult(
                        uriString = bundleResult.internalBookUri.toString(),
                        bookId = hash,
                        type = bundleResult.type,
                    ),
                    bundleResult = bundleResult
                )
            }
            if (type == null) type = FileType.CBZ
        }

        if (type == null) return@withContext null

        Timber.i("Importing new book with ID: $hash")
        val internalFile = bookImporter.importBook(externalUri) ?: return@withContext null
        val internalUri = internalFile.toUri()
        return@withContext AndroidPreparedImport(
            internalUri = internalUri,
            result = io.github.fpqc.doxa.shared.ImportResult(internalUri.toString(), hash, type),
        )
    }

    internal val sftp = if (BuildConfig.IS_OFFLINE) null else LibrarySftp(appContext, bookStore, viewModelScope, appGraph.cloudCatalog, ::onRecentFileClicked)
    val libraryFlow = combine(
        bookStore.libraryBooks(sftp),
        libraryStore.activeShelvesFlow,
        libraryStore.shelfCrossRefsFlow,
        ::Triple
    )

    val tagFlow = combine(libraryStore.tagsFlow, libraryStore.tagCrossRefsFlow, ::Pair)

    open val uiState: StateFlow<ReaderScreenState> = combine(
        _internalState, libraryFlow, tagFlow
    ) { internalState, (recentFilesFromDb, dbShelves, shelfRefs), (dbTags, tagRefs) ->
        withContext(Dispatchers.Default) {
            libraryStateProjector.project(
                LibraryProjectionInput(
                    state = internalState,
                    recentFilesFromDb = recentFilesFromDb,
                    dbShelves = dbShelves,
                    shelfRefs = shelfRefs,
                    dbTags = dbTags,
                    tagRefs = tagRefs
                )
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = _internalState.value
    )

    private fun ReaderScreenState.withSharedLibraryAction(action: SharedLibraryAction): ReaderScreenState {
        return reduceLibraryAction(
            current = this,
            projectedState = uiState.value,
            action = action
        )
    }

    private fun ReaderScreenState.withClearedLibraryBookSelection(): ReaderScreenState {
        return copy(
            libraryState = libraryState.reduce(SharedLibraryAction.SelectionCleared),
            contextualActionItems = emptySet(),
        )
    }

    private fun ReaderScreenState.withSharedAppAction(action: SharedAppAction): ReaderScreenState {
        return copy(appAppearance = appAppearance.reduce(action))
    }

    fun setTabsEnabled(enabled: Boolean) {
        val tabs = setTabsEnabled(current = _internalState.value, enabled = enabled).tabState
        applyTabState(tabs, saveChoice = true)
    }

    /**
     * The tab set a book belongs to, resolved from the library row. Callers that only know a book id
     * (Home rows, the library strip, a tab strip close button) do not need to know which reader owns it.
     */
    private fun resolveTabKind(state: ReaderScreenState, bookId: String): ReaderTabKind? {
        val fromLibrary = state.rawLibraryFiles.firstOrNull { it.bookId == bookId }?.type?.readerTabKind()
        if (fromLibrary != null) return fromLibrary
        return ReaderTabKind.entries.firstOrNull { bookId in state.tabState.group(it).openBookIds }
    }

    private fun applyTabState(state: AppTabState, saveChoice: Boolean = false) {
        prefs.persistTabState(state, saveChoice)
        _internalState.update { it.copy(tabState = state) }
    }

    /**
     * Applies the tab order a finished drag in the library switcher produced. The order is shared
     * tab state, so the reader's own tab strip lists the same sequence.
     */
    fun reorderTabs(kind: ReaderTabKind, orderedBookIds: List<String>) {
        val current = _internalState.value.tabState
        val reordered = current.reduce(SharedAppAction.BookTabsReordered(kind, orderedBookIds))
        if (reordered == current) return
        applyTabState(reordered)
    }

    fun switchTab(bookId: String) {
        if (!_internalState.value.isTabsEnabled) return
        Timber.tag("PdfTabSync").i("ViewModel: switchTab called for bookId: $bookId")
        val item = uiState.value.rawLibraryFiles.find { it.bookId == bookId } ?: run {
            Timber.tag("PdfTabSync").e("ViewModel: switchTab FAILED - BookId $bookId not found in library")
            return
        }
        val kind = item.type.readerTabKind() ?: return

        val projectedState = uiState.value
        val availableBookIds = projectedState.rawLibraryFiles.mapTo(mutableSetOf()) { it.bookId }
        val currentState = reconcileTabState(_internalState.value, availableBookIds)
        if (!canOpenMobileTab(currentState.tabState.openBookIdsFor(kind), bookId)) {
            viewModelScope.launch(Dispatchers.Main) {
                showBanner("Maximum of $MAX_OPEN_TABS_PER_KIND tabs allowed. Please close a tab first.", isError = true)
            }
            return
        }
        val tabState = openBookTab(
            current = currentState,
            availableBookIds = availableBookIds,
            kind = kind,
            bookId = bookId
        )

        val uri = item.getUri()
        Timber.tag("PdfTabSync").d("ViewModel: ActiveTab updated to $bookId ($kind). URI found: ${uri != null}")

        if (uri == null) {
            applyTabState(tabState.tabState)
            return
        }

        prefs.persistTabState(tabState.tabState)
        persistReaderSession(bookId, item.type)
        Timber.tag(PDF_RENAME_TRACE_TAG).i(
            "viewModel.switchTab bookId=$bookId type=${item.type} kind=$kind uri=$uri " +
                "displayName=${item.displayName} title=${item.title} customName=${item.customName} " +
                "usePdfFileName=${_internalState.value.usePdfFileNameAsDisplayName}"
        )

        when (kind) {
            ReaderTabKind.FIXED_LAYOUT -> switchFixedLayoutTab(uri, bookId, item, tabState.tabState)
            // The reflow renderer reloads its document, so its tab switch is a reopen at the
            // persisted position through the normal open path: extraction is cached per book, so
            // this is the cheap operation, and the locator/Cfi restore is the library-open one.
            ReaderTabKind.TEXT -> viewModelScope.launch {
                // Page saves touch only reading_progress. A text tab reopens from recent_files,
                // so publish the outgoing position once, after the queued capture has landed.
                annotationWrites.drain()
                readerWrites.awaitAll()
                if (projectedState.selectedEpubBook != null) {
                    projectedState.selectedBookId?.let { bookStore.mirrorReadingProgressToRecentFiles(it) }
                }
                // openBook uses the latest tab setting. A disable during capture must
                // never bring back the tab groups from before that suspension.
                _internalState.update { it.copy(selectedEpubBook = null) }
                openBook(
                    uri = uri,
                    bookId = bookId,
                    type = item.type,
                    originalDisplayName = item.displayName,
                    suppressNavigation = true,
                )
            }
        }
    }

    /**
     * A fixed-layout tab switch swaps the page renderer's document in place: the summary row already
     * carries the saved page, so this deliberately skips the metadata/extraction path a library open
     * takes and keeps the switch frame-cheap.
     */
    private fun switchFixedLayoutTab(
        uri: Uri,
        bookId: String,
        item: RecentFileItem,
        tabState: AppTabState,
    ) {
        _internalState.update { state ->
            markReaderSessionReady(
                startReaderSession(state, bookId, item.type),
                bookId,
            ).copy(
                tabState = tabState,
                selectedPdfUri = uri,
                initialPageInBook = item.lastPage,
                initialPageInBookIsExplicit = false,
                isOpeningFromTtsNotification = false,
                // Summary-projected items never carry bookmarks/highlights;
                // the backfill below fills them from the full row.
                initialBookmarksJson = null,
                initialHighlightsJson = null,
            )
        }
        backfillReaderSidecarSnapshot(bookId, expectedUriString = uri.toString())

        viewModelScope.launch {
            addFileToRecent(
                uri,
                item.type,
                bookId,
                customDisplayName = item.displayName,
                isRecent = true,
                sourceFolderUri = item.sourceFolderUri
            )
        }
    }

    /**
     * Full row for [bookId], including the heavy bookmarks/highlights JSON
     * columns that the summary projection omits. Used by readers and split
     * panes that were opened from a summary-projected item and need the real
     * snapshot. Returns null when the book is unknown.
     */
    suspend fun getRecentFileSnapshot(bookId: String): RecentFileItem? =
        runCatching { bookStore.getFileByBookId(bookId) }.getOrNull()

    /**
     * Patches reader state with the full row's bookmarks/highlights after an
     * open that only had a summary-projected item (tab switch, split-pane
     * activation). The summary deliberately omits the heavy JSON columns, so
     * those opens set `initialBookmarksJson`/`initialHighlightsJson` to null;
     * this fetches the full row and patches state, and the reader applies
     * the late snapshot guarded against user edits (#556). No-op when the
     * requested book is no longer the selected one (another open raced us).
     *
     * The fetched values replace the state unconditionally: this state was just
     * reset to null for the requested book, so a null column ("this book has no
     * bookmarks/highlights") must clear any value left over from a previously
     * selected book rather than be masked by it.
     */
    private fun backfillReaderSidecarSnapshot(bookId: String, expectedUriString: String? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val full = runCatching { bookStore.getFileByBookId(bookId) }.getOrNull() ?: return@launch
            _internalState.update { state ->
                val stillActive = state.selectedBookId == bookId &&
                    (expectedUriString == null ||
                        state.selectedPdfUri?.toString() == expectedUriString ||
                        state.selectedEpubUri?.toString() == expectedUriString)
                if (!stillActive) {
                    state
                } else {
                    state.copy(
                        initialBookmarksJson = full.bookmarksJson,
                        initialHighlightsJson = full.highlightsJson,
                    )
                }
            }
        }
    }

    private fun reconcilePdfSplitWorkspace(libraryFiles: List<RecentFileItem>) {
        val snapshot = _internalState.value.pdfSplitWorkspace
        if (!snapshot.isOpen) return
        val cleanSnapshot = snapshot.sanitized()

        val recovery = cleanSnapshot.recoverMissingPanes(
            primaryAvailable = cleanSnapshot.primary?.let {
                resolveAvailablePdfSplitPane(it, libraryFiles) != null
            } ?: false,
            secondaryAvailable = cleanSnapshot.secondary?.let {
                resolveAvailablePdfSplitPane(it, libraryFiles) != null
            } ?: false,
        )
        if (!recovery.hasMissingPanes) return

        val repairedWorkspace = recovery.workspace.copy(
            primary = recovery.workspace.primary?.let { document ->
                resolveAvailablePdfSplitPane(document, libraryFiles)?.let { item ->
                    PdfSplitPaneState(item.bookId, item.uriString.orEmpty(), document.sessionId)
                } ?: document
            },
            secondary = recovery.workspace.secondary?.let { document ->
                resolveAvailablePdfSplitPane(document, libraryFiles)?.let { item ->
                    PdfSplitPaneState(item.bookId, item.uriString.orEmpty(), document.sessionId)
                } ?: document
            },
        ).sanitized()
        val repairedRecovery = recovery.copy(workspace = repairedWorkspace)

        var applied = false
        _internalState.update { state ->
            if (state.pdfSplitWorkspace != snapshot) {
                state
            } else {
                applied = true
                state.copy(pdfSplitWorkspace = repairedRecovery.workspace)
            }
        }
        if (!applied) return
        persistPdfSplitWorkspace(repairedRecovery.workspace)

        viewModelScope.launch(Dispatchers.Main.immediate) {
            val current = _internalState.value
            if (current.pdfSplitWorkspace != repairedRecovery.workspace) return@launch

            repairedRecovery.survivingDocument?.let { survivor ->
                if (current.selectedBookId != survivor.bookId) {
                    activatePdfPane(survivor, libraryFiles)
                }
            } ?: run {
                // Closing the workspace must not delete an external file or
                // clear caches owned by another reader. Only clear this
                // reader session when it still points at one of the missing
                // split documents.
                val selectedBookId = current.selectedBookId
                val missingBookIds = snapshot.primary
                    ?.let { primary -> setOfNotNull(primary.bookId, snapshot.secondary?.bookId) }
                    .orEmpty()
                if (selectedBookId != null && selectedBookId in missingBookIds) {
                    closeUnavailablePdfReaderSession()
                }
            }
            showBanner(
                appContext.getString(
                    if (repairedRecovery.survivingDocument != null) {
                        R.string.pdf_split_reader_missing_document
                    } else {
                        R.string.pdf_split_reader_all_documents_missing
                    },
                ),
            )
        }
    }

    private fun resolveAvailablePdfSplitPane(
        document: PdfSplitPaneState,
        libraryFiles: Collection<RecentFileItem>,
    ): RecentFileItem? {
        val item = libraryFiles.firstOrNull { candidate ->
            candidate.type == FileType.PDF &&
                !candidate.isDeleted &&
                candidate.isAvailable &&
                candidate.uriString != null &&
                PdfSplitPaneState(candidate.bookId, candidate.uriString).samePdfDocument(document)
        } ?: return null
        val uri = item.getUri() ?: return null
        val isReadable = runCatching {
            appContext.contentResolver.openFileDescriptor(uri, "r")?.use { true } == true
        }.getOrDefault(false)
        return item.takeIf { isReadable }
    }

    private fun closeUnavailablePdfReaderSession() {
        _internalState.update { current ->
            closeReaderSession(current).copy(
                selectedPdfUri = null,
                selectedEpubUri = null,
                selectedEpubBook = null,
                isTemporaryExternalOpen = false,
                initialLocator = null,
                initialPageInBook = null,
                initialPageInBookIsExplicit = false,
                isOpeningFromTtsNotification = false,
            )
        }
        clearPersistedReaderSession()
    }

    /** Opens a second library PDF beside the currently selected PDF. */
    fun openPdfSplit(
        secondaryBookId: String,
    ): Boolean {
        val current = _internalState.value
        val primaryUri = current.selectedPdfUri ?: return false
        if (current.selectedFileType != FileType.PDF) return false

        val secondaryItem = uiState.value.rawLibraryFiles.firstOrNull {
            it.bookId == secondaryBookId && it.type == FileType.PDF && !it.isDeleted && it.isAvailable
        } ?: return false
        val secondaryUri = secondaryItem.getUri() ?: return false
        val primaryBookId = current.selectedBookId ?: primaryUri.toString()
        val primaryDocument = PdfSplitPaneState(primaryBookId, primaryUri.toString())
        val secondaryDocument = PdfSplitPaneState(secondaryItem.bookId, secondaryUri.toString())
        if (primaryDocument.samePdfDocument(secondaryDocument)) return false

        _internalState.update { state ->
            val workspace = state.pdfSplitWorkspace
            val next = if (workspace.isOpen) {
                workspace.reduce(
                    PdfSplitWorkspaceAction.PaneOpened(
                        pane = PdfSplitPane.SECONDARY,
                        document = PdfSplitPaneState(
                            bookId = secondaryItem.bookId,
                            uriString = secondaryUri.toString(),
                        ),
                    )
                )
            } else {
                workspace.reduce(
                    PdfSplitWorkspaceAction.Open(
                        primary = PdfSplitPaneState(
                            bookId = primaryBookId,
                            uriString = primaryUri.toString(),
                        ),
                        secondary = PdfSplitPaneState(
                            bookId = secondaryItem.bookId,
                            uriString = secondaryUri.toString(),
                        ),
                    )
                )
            }
            persistPdfSplitWorkspace(next)
            state.copy(pdfSplitWorkspace = next)
        }
        return true
    }

    fun openPdfSplitPane(
        bookId: String,
        targetPane: PdfSplitPane = PdfSplitPane.SECONDARY,
        expectedRevision: Long? = null,
        expectedSessionId: Long? = null,
    ): Boolean {
        val current = _internalState.value
        val item = uiState.value.rawLibraryFiles.firstOrNull {
            it.bookId == bookId && it.type == FileType.PDF && !it.isDeleted && it.isAvailable
        } ?: return false
        val uri = item.getUri() ?: return false
        val workspace = current.pdfSplitWorkspace
        if (!workspace.isOpen) return false
        val document = PdfSplitPaneState(item.bookId, uri.toString())
        val otherPane = when (targetPane) {
            PdfSplitPane.PRIMARY -> workspace.secondary
            PdfSplitPane.SECONDARY -> workspace.primary
        }
        if (otherPane?.samePdfDocument(document) == true) return false

        var didOpen = false
        _internalState.update { state ->
            val next = state.pdfSplitWorkspace.reduce(
                PdfSplitWorkspaceAction.PaneOpened(
                    pane = targetPane,
                    document = PdfSplitPaneState(item.bookId, uri.toString()),
                    expectedRevision = expectedRevision,
                    expectedSessionId = expectedSessionId,
                ),
            )
            if (next == state.pdfSplitWorkspace) {
                state
            } else {
                didOpen = true
                persistPdfSplitWorkspace(next)
                state.copy(pdfSplitWorkspace = next)
            }
        }
        return didOpen
    }

    fun focusPdfSplitPane(
        pane: PdfSplitPane,
        expectedRevision: Long? = null,
        expectedSessionId: Long? = null,
    ) {
        _internalState.update { state ->
            val next = state.pdfSplitWorkspace.reduce(
                PdfSplitWorkspaceAction.FocusChanged(
                    pane = pane,
                    expectedRevision = expectedRevision,
                    expectedSessionId = expectedSessionId,
                ),
            )
            persistPdfSplitWorkspace(next)
            state.copy(pdfSplitWorkspace = next)
        }
    }

    fun setPdfSplitDividerFraction(
        fraction: Float,
        orientation: PdfSplitOrientation? = null,
        expectedRevision: Long? = null,
    ) {
        _internalState.update { state ->
            val next = state.pdfSplitWorkspace.reduce(
                PdfSplitWorkspaceAction.DividerChanged(
                    fraction = fraction,
                    orientation = orientation,
                    expectedRevision = expectedRevision,
                ),
            )
            persistPdfSplitWorkspace(next)
            state.copy(pdfSplitWorkspace = next)
        }
    }

    fun swapPdfSplitPanes() {
        _internalState.update { state ->
            val next = state.pdfSplitWorkspace.reduce(PdfSplitWorkspaceAction.PanesSwapped)
            persistPdfSplitWorkspace(next)
            state.copy(pdfSplitWorkspace = next)
        }
    }

    /**
     * Closes one pane. The remaining pane stays in the workspace so it can be
     * expanded naturally or receive another document. Returns whether the
     * workspace still has a reader pane.
     */
    fun closePdfSplitPane(
        pane: PdfSplitPane,
        expectedRevision: Long? = null,
        expectedSessionId: Long? = null,
    ): Boolean {
        val action = PdfSplitWorkspaceAction.PaneClosed(
            pane = pane,
            expectedRevision = expectedRevision,
            expectedSessionId = expectedSessionId,
        )
        _internalState.update { state ->
            val next = state.pdfSplitWorkspace.reduce(action)
            persistPdfSplitWorkspace(next)
            state.copy(pdfSplitWorkspace = next)
        }
        return _internalState.value.pdfSplitWorkspace.isOpen
    }

    /** Leaves split mode while keeping the focused workspace document selected. */
    fun closePdfSplitWorkspace() {
        val current = _internalState.value
        val exitDocument = current.pdfSplitWorkspace.exitTargetDocument
        val selectedBookId = current.selectedBookId
        _internalState.update { state ->
            val next = state.pdfSplitWorkspace.reduce(PdfSplitWorkspaceAction.Closed)
            persistPdfSplitWorkspace(next)
            state.copy(pdfSplitWorkspace = next)
        }
        if (exitDocument != null && exitDocument.bookId != selectedBookId) {
            activatePdfPane(exitDocument, uiState.value.rawLibraryFiles)
        }
    }

    private fun activatePdfPane(
        bookId: String,
        libraryFiles: Collection<RecentFileItem>? = null,
    ) {
        val item = (libraryFiles ?: uiState.value.rawLibraryFiles).firstOrNull {
            it.bookId == bookId && it.type == FileType.PDF && !it.isDeleted && it.isAvailable
        } ?: return
        activatePdfPane(item)
    }

    private fun activatePdfPane(
        document: PdfSplitPaneState,
        libraryFiles: Collection<RecentFileItem>,
    ) {
        val item = libraryFiles.firstOrNull {
            it.bookId == document.bookId && it.type == FileType.PDF && !it.isDeleted && it.isAvailable
        } ?: libraryFiles.firstOrNull {
            it.type == FileType.PDF && !it.isDeleted && it.isAvailable &&
                it.uriString?.let { uri -> PdfSplitPaneState(it.bookId, uri).samePdfDocument(document) } == true
        } ?: return
        activatePdfPane(item)
    }

    private fun activatePdfPane(item: RecentFileItem) {
        val uri = item.getUri() ?: return
        persistReaderSession(item.bookId, item.type)
        _internalState.update { state ->
            val prepared = state.copy(
                selectedPdfUri = uri,
                selectedEpubUri = null,
                selectedEpubBook = null,
            )
            markReaderSessionReady(
                startReaderSession(prepared, item.bookId, item.type),
                item.bookId,
            ).copy(
                selectedPdfUri = uri,
                selectedEpubUri = null,
                selectedEpubBook = null,
                initialPageInBook = item.lastPage,
                initialPageInBookIsExplicit = false,
                // Summary-projected items never carry bookmarks/highlights;
                // the backfill below fills them from the full row.
                initialBookmarksJson = null,
                initialHighlightsJson = null,
                isOpeningFromTtsNotification = false,
            )
        }
        backfillReaderSidecarSnapshot(item.bookId, expectedUriString = uri.toString())
    }

    private fun persistPdfSplitWorkspace(workspace: PdfSplitWorkspaceState) {
        prefs.edit {
            if (workspace.isOpen) {
                putString(KEY_PDF_SPLIT_WORKSPACE, PdfSplitWorkspaceJson.encode(workspace))
            } else {
                remove(KEY_PDF_SPLIT_WORKSPACE)
            }
        }
    }

    fun openTagSelection(bookIds: Set<String>) {
        if (bookIds.isEmpty()) return
        _internalState.update { it.copy(showTagSelectionDialogFor = bookIds) }
    }

    fun closeTagSelection() {
        _internalState.update { it.copy(showTagSelectionDialogFor = emptySet()) }
    }

    fun openAddSelectedToShelf(bookIds: Set<String>) {
        val sanitizedBookIds = SharedLibraryEditor.cleanBookIds(bookIds)
        if (sanitizedBookIds.isEmpty()) return
        _internalState.update { it.copy(showAddSelectedToShelfDialogFor = sanitizedBookIds) }
    }

    fun closeAddSelectedToShelf() {
        _internalState.update { it.copy(showAddSelectedToShelfDialogFor = emptySet()) }
    }

    fun addSelectedBooksToShelves(shelfIds: Set<String>, bookIds: Set<String>) {
        val sanitizedBookIds = SharedLibraryEditor.cleanBookIds(bookIds)
        val mutableManualShelfIds = uiState.value.shelves
            .filter { shelf -> shelf.type == ShelfType.MANUAL && SharedLibraryEditor.canMutateShelf(shelf.id) }
            .mapTo(mutableSetOf()) { shelf -> shelf.id }
        val sanitizedShelfIds = shelfIds
            .mapNotNullTo(linkedSetOf()) { shelfId ->
                shelfId.trim().takeIf { it in mutableManualShelfIds }
            }
        if (sanitizedBookIds.isEmpty() || sanitizedShelfIds.isEmpty()) {
            closeAddSelectedToShelf()
            return
        }

        viewModelScope.launch {
            libraryMutationController.addBooksToShelves(sanitizedBookIds, sanitizedShelfIds)
            _internalState.update {
                it.copy(
                    showAddSelectedToShelfDialogFor = emptySet(),
                ).withClearedLibraryBookSelection()
            }
        }
    }

    suspend fun getFileInfoItem(bookId: String): RecentFileItem? {
        return bookStore.getFileByBookId(bookId)
    }

    fun createAndAssignTag(name: String, bookIds: Set<String>) {
        val sanitizedBookIds = SharedLibraryEditor.cleanBookIds(bookIds)
        if (sanitizedBookIds.isEmpty()) return

        viewModelScope.launch {
            libraryMutationController.createAndAssignTag(name, sanitizedBookIds)
        }
    }

    fun toggleTagForBooks(tagId: String, bookIds: Set<String>, assign: Boolean) {
        val sanitizedBookIds = SharedLibraryEditor.cleanBookIds(bookIds)
        if (tagId.isBlank() || sanitizedBookIds.isEmpty()) return
        viewModelScope.launch {
            libraryMutationController.setTagAssigned(tagId, sanitizedBookIds, assign)
        }
    }

    fun deleteTag(tagId: String) {
        val cleanTagId = tagId.trim().takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            libraryMutationController.deleteTag(cleanTagId)
            val projectedFilters = uiState.value.libraryFilters
            val currentFilters = _internalState.value.libraryFilters
            val filtersToUpdate = if (cleanTagId in projectedFilters.tagIds) projectedFilters else currentFilters
            if (cleanTagId in filtersToUpdate.tagIds) {
                updateLibraryFilters(filtersToUpdate.copy(tagIds = filtersToUpdate.tagIds - cleanTagId))
            }
        }
    }
    private fun buildDefaultTags(): List<TagEntity> {
        val now = System.currentTimeMillis()
        // Shared with iOS (`LibraryTagPolicy.DEFAULT_TAGS`) so a fresh install seeds the
        // same ids, names and colours on both platforms.
        return LibraryTagPolicy.DEFAULT_TAGS.mapIndexed { index, tag ->
            tag.toTagEntity(createdAt = now + index)
        }
    }

    private var googleFontsCache: List<String> = emptyList()

    fun loadGoogleFontsList(context: Context): List<String> {
        if (googleFontsCache.isEmpty()) {
            try {
                val jsonString = context.assets.open("google_fonts.json").bufferedReader().use { it.readText() }
                val jsonArray = org.json.JSONArray(jsonString)
                val list = mutableListOf<String>()
                for (i in 0 until jsonArray.length()) {
                    list.add(jsonArray.getString(i))
                }
                googleFontsCache = list
                Timber.d("Loaded ${list.size} Google Fonts from assets.")
            } catch (e: Exception) {
                Timber.e(e, "Failed to load google_fonts.json from assets")
            }
        }
        return googleFontsCache
    }

    fun downloadGoogleFont(
        fontName: String,
        onComplete: (SharedGoogleFontsDownloadOutcome) -> Unit,
    ) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) { downloadGoogleFontFile(fontName) }
            onComplete(outcome)
        }
    }

    /** Fetches one family from Google Fonts and imports the returned face. */
    private suspend fun downloadGoogleFontFile(fontName: String): SharedGoogleFontsDownloadOutcome {
        return try {
            // Bundled catalog entries may carry a `:face` suffix for families
            // without a Regular 400 face (e.g. "Buda:300").
            val catalog = googleFontsCache.ifEmpty { loadGoogleFontsList(appContext) }
            val cssFamily = googleFontCatalogEntry(fontName, catalog)
            val encodedName = java.net.URLEncoder.encode(cssFamily, "UTF-8")
            val connection = java.net.URL("https://fonts.googleapis.com/css?family=$encodedName")
                .openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000

            // CRITICAL: We spoof an old Safari User-Agent. This forces Google to return the raw .ttf file instead of .woff2
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Macintosh; U; Intel Mac OS X 10_6_8; en-us) AppleWebKit/533.21.1 (KHTML, like Gecko) Version/5.0.5 Safari/533.21.1")

            if (connection.responseCode != 200) {
                return SharedGoogleFontsDownloadOutcome(
                    errorMessage = "'$fontName' is not available on Google Fonts."
                )
            }

            val css = connection.inputStream.bufferedReader().readText()
            val fontUrl = googleFontDownloadUrlFromCss(css)
                ?: return SharedGoogleFontsDownloadOutcome(
                    errorMessage = "Could not find a download link for '$fontName'."
                )

            val ext = googleFontDownloadExtension(fontUrl)
            if (ext != "ttf" && ext != "otf") {
                return SharedGoogleFontsDownloadOutcome(
                    errorMessage = "Google Fonts returned an unsupported format ($ext) for '$fontName'."
                )
            }

            val fontConnection = java.net.URL(fontUrl).openConnection() as java.net.HttpURLConnection
            fontConnection.connectTimeout = 15_000
            fontConnection.readTimeout = 30_000
            val tempFile = File(appContext.cacheDir, "$fontName.$ext")
            try {
                fontConnection.inputStream.use { input ->
                    tempFile.outputStream().use { output -> input.copyTo(output) }
                }
                val imported = fontsRepository.importFont(Uri.fromFile(tempFile))
                imported.fold(
                    onSuccess = {
                        SharedGoogleFontsDownloadOutcome()
                    },
                    onFailure = { error ->
                        SharedGoogleFontsDownloadOutcome(
                            errorMessage = appContext.getString(R.string.error_import_font, error.message)
                        )
                    },
                )
            } finally {
                tempFile.delete()
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to download Google Font: $fontName")
            SharedGoogleFontsDownloadOutcome(
                errorMessage = "Failed to download '$fontName': ${e.localizedMessage}"
            )
        }
    }

    fun closeTab(bookId: String) = closeTab(bookId, openReplacement = true)

    /**
     * Closes a tab from the library's tab switcher. The library is what is on screen, so the next
     * tab is promoted in state and nothing is opened; switching readers from the panel goes
     * through [switchTab] instead.
     */
    fun closeTabFromLibrary(bookId: String) = closeTab(bookId, openReplacement = false)

    /**
     * [openReplacement] reopens the promoted tab in the reader. That is only right when the closed
     * tab belonged to the reader on screen; from the library it would pull the user into a book.
     */
    private fun closeTab(bookId: String, openReplacement: Boolean) {
        sftp?.client?.leave(bookId)
        Timber.tag("PdfTabSync").i("ViewModel: closeTab called for $bookId (openReplacement=$openReplacement)")
        val projectedState = uiState.value
        val availableBookIds = projectedState.rawLibraryFiles.mapTo(mutableSetOf()) { it.bookId }
        val currentState = reconcileTabState(_internalState.value, availableBookIds)
        val kind = resolveTabKind(currentState, bookId) ?: return
        // Closing a tab of one reader never disturbs the other: only the closed tab's own set and,
        // when that set is what is on screen, the reader are touched.
        val readerKind = currentState.selectedFileType?.readerTabKind()
        val kindTabs = closeBookTab(
            current = currentState,
            availableBookIds = availableBookIds,
            kind = kind,
            bookId = bookId,
        ).tabState.group(kind)

        if (kindTabs.openBookIds.isEmpty()) {
            applyTabState(currentState.tabState.withGroup(kind, kindTabs))
            if (readerKind == kind) clearSelectedFile()
            return
        }

        if (openReplacement && readerKind == kind && currentState.selectedBookId == bookId) {
            val nextTabId = kindTabs.activeBookId ?: kindTabs.openBookIds.last()
            applyTabState(currentState.tabState.withGroup(kind, kindTabs.copy(activeBookId = nextTabId)))
            switchTab(nextTabId)
        } else {
            applyTabState(currentState.tabState.withGroup(kind, kindTabs))
        }
    }

    fun onSearchQueryChange(newQuery: String) {
        _internalState.update {
            if (it.isSearchActive) {
                it.withSharedLibraryAction(SharedLibraryAction.SearchChanged(newQuery))
            } else {
                it
            }
        }
    }

    fun setSearchActive(active: Boolean) {
        _internalState.update {
            if (active) {
                it.copy(isSearchActive = true)
            } else {
                it.copy(
                    isSearchActive = false,
                    libraryState = it.libraryState.reduce(SharedLibraryAction.SearchChanged("")),
                )
            }
        }
    }

    fun streamOpdsBook(
        bookId: String,
        title: String,
        urlTemplate: String,
        pageCount: Int,
        catalogId: String?
    ) {
        prepareStream({ vault, dao ->
            vault.fromCatalog(dao, OpdsStreamReference(bookId, pageCount, urlTemplate, catalogId))
        }) { uri -> openBook(uri, bookId, FileType.CBZ, title) }
    }

    private fun prepareStream(
        prepare: suspend (OpdsStreamVault, RecentFileDao) -> Uri,
        open: (Uri) -> Unit
    ) {
        viewModelScope.launch {
            val secured = try {
                withContext(Dispatchers.IO) {
                    prepare(OpdsStreamVault(appContext), AppDatabase.getDatabase(appContext).recentFileDao())
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                showBanner("Couldn’t save this stream securely. Check device storage and the original OPDS catalog.", true)
                return@launch
            }
            open(secured)
        }
    }

    fun deleteStreamedBooksForCatalog(catalogId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val filesToDelete = bookStore.getAllFilesForSync().filter {
                it.isOpdsStream() && it.getUri()?.getQueryParameter("catalogId") == catalogId
            }
            if (filesToDelete.isNotEmpty()) {
                val ids = filesToDelete.map { it.bookId }
                ids.forEach { bookId ->
                    cleanupBookDataLocally(bookId)
                    try {
                        val cacheDir = File(appContext.cacheDir, "$OPDS_STREAM_CACHE_PREFIX${bookId.hashCode()}")
                        if (cacheDir.exists()) cacheDir.deleteRecursively()
                    } catch (e: Exception) {
                        Timber.e(e, "Failed to clean stream cache for $bookId")
                    }
                }
                bookStore.deleteFilePermanently(ids)
                withContext(Dispatchers.Main) {
                    showBanner(appContext.getString(R.string.banner_removed_streaming_books, filesToDelete.size))
                }
            }
        }
    }

    private val _reviewRequestEvent = Channel<Unit>(Channel.BUFFERED)
    val reviewRequestEvent = _reviewRequestEvent.receiveAsFlow()
    private var hasRequestedReviewInThisSession = false

    suspend fun loadPageLayout(bookId: String, totalPdfPages: Int): List<VirtualPage> {
        return pageLayoutRepository.loadLayout(bookId, totalPdfPages)
    }

    suspend fun addPage(
        bookId: String,
        currentLayout: List<VirtualPage>,
        insertIndex: Int,
        currentAnnotations: Map<Int, List<PdfAnnotation>>,
        currentBookmarksJson: String,
        referenceWidth: Int,
        referenceHeight: Int,
        blankPageId: String? = null,
        wasManuallyAdded: Boolean = false
    ): PageModificationResult = withContext(Dispatchers.Default + NonCancellable) {
        Timber.d("Adding page at index $insertIndex for book $bookId (manual=$wasManuallyAdded)")
        Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).i(
            "vm.addPage.start bookId=$bookId insertIndex=$insertIndex blankPageId=$blankPageId " +
                "manual=$wasManuallyAdded ref=${referenceWidth}x$referenceHeight " +
                "current=${currentLayout.pdfLayoutDebugSummary()} annotationPages=${currentAnnotations.keys.sorted()} " +
                "bookmarksBytes=${currentBookmarksJson.length}"
        )

        val newLayout = currentLayout.toMutableList()
        val safeIndex = insertIndex.coerceIn(0, newLayout.size)

        val newPage = VirtualPage.BlankPage(
            id = blankPageId ?: UUID.randomUUID().toString(),
            width = referenceWidth,
            height = referenceHeight,
            wasManuallyAdded = wasManuallyAdded
        )
        newLayout.add(safeIndex, newPage)

        val newAnnotations = remapPdfAnnotationsForLayoutChange(
            currentLayout = currentLayout,
            updatedLayout = newLayout,
            annotations = currentAnnotations
        )

        // A page operation must remap the persisted bookmarks, not an empty
        // in-memory snapshot: if the reader handed us nothing (the async
        // snapshot never landed), fall back to the DB row so page ops cannot
        // silently drop every bookmark. Deliberate trade-off: if the DB row still
        // holds a delete-all that has not committed yet, the remap can resurrect
        // entries; surviving an accidental wipe is the priority here.
        val persistedBookmarksJson = runCatching {
            bookStore.getFileByBookId(bookId)?.bookmarksJson
        }.getOrNull()
        val remapBookmarksInput =
            keepNonEmptyJson(currentBookmarksJson, persistedBookmarksJson) ?: currentBookmarksJson

        val newBookmarksJson = try {
            remapPdfBookmarksJsonForLayoutChange(
                currentLayout = currentLayout,
                updatedLayout = newLayout,
                currentBookmarksJson = remapBookmarksInput
            )
        } catch (e: Exception) {
            Timber.e(e, "Error shifting bookmarks")
            currentBookmarksJson
        }

        pageLayoutRepository.saveLayout(bookId, newLayout)
        Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).i(
            "vm.addPage.done bookId=$bookId safeIndex=$safeIndex new=${newLayout.pdfLayoutDebugSummary()} " +
                "newAnnotationPages=${newAnnotations.keys.sorted()} bookmarksBytes=${newBookmarksJson.length}"
        )

        PageModificationResult(newLayout, newAnnotations, newBookmarksJson)
    }

    suspend fun removePage(
        bookId: String,
        currentLayout: List<VirtualPage>,
        removeIndex: Int,
        currentAnnotations: Map<Int, List<PdfAnnotation>>,
        currentBookmarksJson: String
    ): PageModificationResult = withContext(Dispatchers.Default + NonCancellable) {
        Timber.d("Removing page at index $removeIndex for book $bookId")
        Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).i(
            "vm.removePage.start bookId=$bookId removeIndex=$removeIndex " +
                "current=${currentLayout.pdfLayoutDebugSummary()} annotationPages=${currentAnnotations.keys.sorted()} " +
                "bookmarksBytes=${currentBookmarksJson.length}"
        )

        val newLayout = currentLayout.toMutableList()
        if (removeIndex in newLayout.indices) {
            newLayout.removeAt(removeIndex)
        } else {
            Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).w(
                "vm.removePage.ignored bookId=$bookId removeIndex=$removeIndex current=${currentLayout.pdfLayoutDebugSummary()}"
            )
            return@withContext PageModificationResult(
                currentLayout, currentAnnotations, currentBookmarksJson
            )
        }

        val newAnnotations = remapPdfAnnotationsForLayoutChange(
            currentLayout = currentLayout,
            updatedLayout = newLayout,
            annotations = currentAnnotations
        )

        // A page operation must remap the persisted bookmarks, not an empty
        // in-memory snapshot: if the reader handed us nothing (the async
        // snapshot never landed), fall back to the DB row so page ops cannot
        // silently drop every bookmark. Deliberate trade-off: if the DB row still
        // holds a delete-all that has not committed yet, the remap can resurrect
        // entries; surviving an accidental wipe is the priority here.
        val persistedBookmarksJson = runCatching {
            bookStore.getFileByBookId(bookId)?.bookmarksJson
        }.getOrNull()
        val remapBookmarksInput =
            keepNonEmptyJson(currentBookmarksJson, persistedBookmarksJson) ?: currentBookmarksJson

        val newBookmarksJson = try {
            remapPdfBookmarksJsonForLayoutChange(
                currentLayout = currentLayout,
                updatedLayout = newLayout,
                currentBookmarksJson = remapBookmarksInput
            )
        } catch (e: Exception) {
            Timber.e(e, "Error shifting bookmarks")
            currentBookmarksJson
        }

        pageLayoutRepository.saveLayout(bookId, newLayout)
        Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).i(
            "vm.removePage.done bookId=$bookId removeIndex=$removeIndex new=${newLayout.pdfLayoutDebugSummary()} " +
                "newAnnotationPages=${newAnnotations.keys.sorted()} bookmarksBytes=${newBookmarksJson.length}"
        )

        PageModificationResult(newLayout, newAnnotations, newBookmarksJson)
    }

    init {
        Timber.d("ViewModel instance created.")

        viewModelScope.launch(Dispatchers.IO) {
            val complete = try {
                OpdsStreamVault(appContext).migrate(AppDatabase.getDatabase(appContext).recentFileDao())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                false
            }
            if (!complete) withContext(Dispatchers.Main) {
                showBanner("Some legacy OPDS links remain in the library database. Check storage and restart Doxa to retry.", true)
            }
        }

        // Library readiness drives the splash gate and defers heavy startup
        // work. Timeout guarantees the gate passes even on a slow DB.
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                withTimeoutOrNull(10_000) {
                    libraryFlow.map { it.first }.first()
                }
            }
            _libraryReady.value = true
            _startupGatePassed.value = true
        }
        viewModelScope.launch {
            delay(3000)
            _startupGatePassed.value = true
        }

        // Durable split identities are only preferences. Reconcile them with
        // the live library and provider as soon as the inventory is available
        // so a deleted or revoked URI cannot remain a broken reader session.
        viewModelScope.launch(Dispatchers.IO) {
            libraryFlow
                .map { it.first }
                .distinctUntilChanged()
                .collectLatest(::reconcilePdfSplitWorkspace)
        }

        // WorkManager init touches its own Room DB + JobScheduler; keep it
        // off the init critical path. Timing only.
        viewModelScope.launch(Dispatchers.IO) {
            SafeWorkManager.cancelUniqueWork(application, FolderSyncWorker.WORK_NAME)
            SafeWorkManager.pruneWork(application)
        }

        viewModelScope.launch(Dispatchers.IO) {
            FolderAnnotationExportWorker.scheduleAllPending(appContext)
        }

        // Content index reconcile: books added while "search inside files"
        // was off, or before the feature existed, have no payload and would
        // stay invisible until something re-indexes them.
        viewModelScope.launch(Dispatchers.IO) {
            libraryFlow
                .map { it.first }
                .distinctUntilChanged()
                .collectLatest {
                    if (_internalState.value.libraryState.searchInsideFiles) {
                        reconcileGlobalSearchIndex()
                    }
                }
        }

        viewModelScope.launch(Dispatchers.IO) {
            libraryStore.migrateLegacyShelves()
            if (!prefs.getBoolean(KEY_DEFAULT_TAGS_SEEDED, false)) {
                libraryStore.seedTagsIfEmpty(buildDefaultTags())
                prefs.edit { putBoolean(KEY_DEFAULT_TAGS_SEEDED, true) }
            }
        }
        val currentOpenCount = prefs.getInt(KEY_APP_OPEN_COUNT, 0)
        prefs.edit { putInt(KEY_APP_OPEN_COUNT, currentOpenCount + 1) }

        prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY_SHELVES || key?.startsWith(KEY_SHELF_CONTENT_PREFIX) == true) {
                Timber.d("Shelf preference changed ($key), triggering UI refresh.")
                _prefsUpdateFlow.value = System.currentTimeMillis()
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)

        viewModelScope.launch {
            _internalState
                .map { it.bannerMessage }
                .distinctUntilChanged()
                .collect { banner ->
                    scheduleBannerAutoDismiss(banner)
                }
        }

        // Flush a pending reading position when the app leaves the foreground.
        // Without this, a process killed from the background would keep the
        // position only in Room until the next startup merge.
        installReadingPositionFlushOnBackground()

        if (_internalState.value.syncedFolders.any { it.localSyncEnabled }) {
            // SAF tree enumeration storms ContentResolver; run after first
            // paint. Sync badges arrive ~2s later; no data loss.
            launchPostLibraryReady { triggerFolderSyncWorker(metadataOnly = false, showFeedback = false) }
        }

        // Cache sweep does a full-table scan + cacheDir walk; pending-removal
        // cleanup touches Room + files. Both wait for first paint.
        launchPostLibraryReady { sweepOrphanedCache() }
        cleanupPendingExternalFileRemovals()
        // Last-book auto-restore does a full book parse (EPUB) and navigates
        // to the reader. Still honored, but after the library is ready so
        // Home paints first. If the splash times out first, Home may be
        // visible briefly before the reader opens.
        launchPostLibraryReady(delayMillis = 500) { restoreReaderSessionIfNeeded() }

    }

    private fun persistReaderSession(bookId: String, type: FileType) {
        prefs.edit {
            putString(KEY_LAST_OPEN_BOOK_ID, bookId)
            putString(KEY_LAST_OPEN_FILE_TYPE, type.name)
        }
    }

    private fun clearPersistedReaderSession() {
        prefs.edit {
            remove(KEY_LAST_OPEN_BOOK_ID)
            remove(KEY_LAST_OPEN_FILE_TYPE)
        }
    }

    private fun pendingExternalFileRemovals(): List<PendingExternalFileRemoval> {
        return prefs.getStringSet(KEY_PENDING_EXTERNAL_FILE_REMOVALS, emptySet())
            .orEmpty()
            .mapNotNull(::decodePendingExternalFileRemoval)
            .distinctBy { it.bookId }
    }

    private fun markPendingExternalFileRemoval(bookId: String, uriString: String?) {
        if (bookId.isBlank()) return
        val removalsByBookId = pendingExternalFileRemovals()
            .associateBy { it.bookId }
            .toMutableMap()
        removalsByBookId[bookId] = PendingExternalFileRemoval(bookId, uriString)
        writePendingExternalFileRemovals(removalsByBookId.values)
    }

    private fun clearPendingExternalFileRemovals(bookIds: Set<String>) {
        if (bookIds.isEmpty()) return
        val remaining = pendingExternalFileRemovals().filterNot { it.bookId in bookIds }
        writePendingExternalFileRemovals(remaining)
    }

    private fun writePendingExternalFileRemovals(removals: Collection<PendingExternalFileRemoval>) {
        val encoded = removals
            .filter { it.bookId.isNotBlank() }
            .mapTo(mutableSetOf(), ::encodePendingExternalFileRemoval)
        prefs.edit(commit = true) {
            if (encoded.isEmpty()) {
                remove(KEY_PENDING_EXTERNAL_FILE_REMOVALS)
            } else {
                putStringSet(KEY_PENDING_EXTERNAL_FILE_REMOVALS, encoded)
            }
        }
    }

    private fun cleanupPendingExternalFileRemovals() {
        val removals = pendingExternalFileRemovals()
        if (removals.isEmpty()) return

        val pendingBookIds = removals.mapTo(mutableSetOf()) { it.bookId }
        if (prefs.getString(KEY_LAST_OPEN_BOOK_ID, null) in pendingBookIds) {
            clearPersistedReaderSession()
        }

        viewModelScope.launch {
            removals.forEach { removal ->
                deletePendingExternalFileRemoval(removal)
            }
        }
    }

    private fun deletePendingExternalFileRemoval(bookId: String, uriString: String?) {
        markPendingExternalFileRemoval(bookId, uriString)
        viewModelScope.launch {
            deletePendingExternalFileRemoval(PendingExternalFileRemoval(bookId, uriString))
        }
    }

    private suspend fun deletePendingExternalFileRemoval(removal: PendingExternalFileRemoval) {
        var shouldRetry = false
        runCatching {
            cleanupBookDataLocally(removal.bookId)
        }.onFailure { error ->
            Timber.w(error, "Failed to clear local caches for pending external file ${removal.bookId}")
        }

        runCatching {
            bookStore.deleteFilePermanently(listOf(removal.bookId))
        }.onFailure { error ->
            shouldRetry = true
            Timber.w(error, "Failed to remove pending external file ${removal.bookId} from library")
        }

        removal.uriString?.let { uriString ->
            runCatching {
                bookImporter.deleteBookByUriString(uriString)
            }.onFailure { error ->
                shouldRetry = true
                Timber.w(error, "Failed to delete pending external file copy for ${removal.bookId}")
            }
        }

        if (!shouldRetry) {
            clearPendingExternalFileRemovals(setOf(removal.bookId))
        }
    }

    private fun restoreReaderSessionIfNeeded() {
        val currentState = _internalState.value
        // The persisted session is left untouched when startup should stop at the library, so
        // choosing "open last book" later still resumes what was being read.
        if (!mobileStartupBehaviorAllowsReaderRestore(currentState.startupBehavior)) {
            return
        }
        val readerSession = readerSessionState(currentState)
        if (!readerSession.canRestorePersistedReader || currentState.selectedPdfUri != null || currentState.selectedEpubUri != null) {
            return
        }

        val persistedTypeName = prefs.getString(KEY_LAST_OPEN_FILE_TYPE, null)
        val restoreBookId = prefs.getString(KEY_LAST_OPEN_BOOK_ID, null) ?: return

        viewModelScope.launch {
            val item = bookStore.getFileForReading(restoreBookId)
            val restoreUri = item?.getUri()
            val restoreAction = androidReaderSessionRestoreAction(
                restoreBookId,
                persistedTypeName,
                pendingExternalFileRemovals().mapTo(mutableSetOf()) { it.bookId },
                item,
                restoreUri,
            )
            when (restoreAction) {
                MobileReaderSessionRestoreAction.NONE -> return@launch
                MobileReaderSessionRestoreAction.CLEAR_PERSISTED_SESSION -> {
                    Timber.tag("ReaderRestore")
                        .w("Skipping stale or unavailable restore for bookId=$restoreBookId.")
                    clearPersistedReaderSession()
                    return@launch
                }
                MobileReaderSessionRestoreAction.RESTORE -> Unit
            }
            checkNotNull(item)
            checkNotNull(restoreUri)

            when {
                item.type in PDF_VIEWER_FILE_TYPES -> {
                    _internalState.update { state ->
                        if (state.selectedBookId != null || state.selectedPdfUri != null || state.selectedEpubUri != null) {
                            state
                        } else {
                            markReaderSessionReady(
                                startReaderSession(state, item.bookId, item.type),
                                item.bookId,
                            ).copy(
                                selectedPdfUri = restoreUri,
                                selectedEpubBook = null,
                                selectedEpubUri = null,
                                initialLocator = null,
                                initialCfi = null,
                                initialBookmarksJson = item.bookmarksJson,
                                initialHighlightsJson = null,
                                initialPageInBook = item.lastPage,
                                initialPageInBookIsExplicit = false,
                                isOpeningFromTtsNotification = false
                            )
                        }
                    }
                    persistReaderSession(item.bookId, item.type)
                    Timber.tag("ReaderRestore").i("Restored reader session for ${item.bookId} (${item.type}).")
                }
                item.type in EPUB_READER_FILE_TYPES -> {
                    val resume = io.github.fpqc.doxa.tts.TaskRemovalResume.take(appContext, item) ?: SourceResume.read(item)

                    _internalState.update { state ->
                        if (state.selectedBookId != null || state.selectedPdfUri != null || state.selectedEpubUri != null) {
                            state
                        } else {
                            startReaderSession(state, item.bookId, item.type).copy(
                                selectedPdfUri = null,
                                selectedEpubBook = null,
                                selectedEpubUri = restoreUri,
                                initialLocator = resume?.locator,
                                initialCfi = resume?.cfi,
                                initialBookmarksJson = item.bookmarksJson,
                                initialHighlightsJson = item.highlightsJson,
                                initialPageInBook = null,
                                initialPageInBookIsExplicit = false,
                                isOpeningFromTtsNotification = false
                            )
                        }
                    }

                    runCatching {
                        restoreEpubReaderBook(item, restoreUri)
                    }.onSuccess { restoredBook ->
                        _internalState.update { state ->
                            if (state.selectedBookId != item.bookId) {
                                state
                            } else {
                                markReaderSessionReady(state, item.bookId)
                                    .copy(selectedEpubBook = restoredBook)
                            }
                        }
                        persistReaderSession(item.bookId, item.type)
                        Timber.tag("ReaderRestore").i("Restored reader session for ${item.bookId} (${item.type}).")
                    }.onFailure { error ->
                        Timber.tag("ReaderRestore").e(error, "Failed to restore EPUB-like session for ${item.bookId}")
                        clearPersistedReaderSession()
                        _internalState.update { state ->
                            if (state.selectedBookId != item.bookId) {
                                state
                            } else {
                                markReaderSessionFailed(
                                    state,
                                    item.bookId,
                                    appContext.getString(R.string.error_load_file, error.message),
                                    closeReader = true,
                                ).copy(
                                    selectedEpubUri = null,
                                    selectedEpubBook = null,
                                )
                            }
                        }
                    }
                }
                else -> {
                    clearPersistedReaderSession()
                }
            }
        }
    }

    private suspend fun restoreEpubReaderBook(item: RecentFileItem, uri: Uri): EpubBook {
        return restoreEpubReaderBook(item.type, item.bookId, item.displayName, uri)
    }

    private suspend fun restoreEpubReaderBook(
        type: FileType,
        bookId: String,
        displayName: String,
        uri: Uri
    ): EpubBook = withContext(Dispatchers.IO) {
        appContext.contentResolver.openInputStream(uri).use { inputStream ->
            if (inputStream == null) {
                throw Exception("Could not open input stream for restore")
            }

            when (type) {
                FileType.EPUB -> epubParser.createEpubBook(
                    inputStream = inputStream,
                    bookId = bookId,
                    originalBookNameHint = displayName,
                    sourceFingerprint = epubSourceFingerprint(uri)
                )

                FileType.MOBI -> mobiParser.createMobiBook(
                    inputStream = inputStream,
                    bookId = bookId,
                    originalBookNameHint = displayName
                ) ?: throw Exception(
                    if (MobiParser.isNativeParserAvailable) {
                        "MobiParser returned null. The file might be DRM-protected or invalid."
                    } else {
                        MobiParser.nativeParserUnavailableMessage()
                    }
                )

                FileType.FB2 -> fb2Parser.createFb2Book(
                    inputStream = inputStream,
                    bookId = bookId,
                    originalBookNameHint = displayName
                )

                FileType.ODT, FileType.FODT -> odtParser.createOdtBook(
                    inputStream = inputStream,
                    bookId = bookId,
                    originalBookNameHint = displayName,
                    isFlat = type == FileType.FODT
                ).forNativeReading()

                FileType.MD, FileType.TXT, FileType.HTML, FileType.DOCX, FileType.DOC -> singleFileImporter.importSingleFile(
                    inputStream = inputStream,
                    type = type,
                    originalBookNameHint = displayName,
                    bookId = bookId
                ).forNativeReading()

                else -> throw IllegalArgumentException("Unsupported reader restore type: $type")
            }
        }
    }

    fun recoverSelectedEpubContent() {
        val state = _internalState.value
        val bookId = state.selectedBookId ?: return
        val uri = state.selectedEpubUri ?: return
        val type = state.selectedFileType ?: return

        if (type !in EPUB_READER_FILE_TYPES) return

        val displayName = state.selectedEpubBook?.fileName
            ?: state.selectedEpubBook?.title
            ?: getFileNameFromUri(uri, appContext)
            ?: "unknown_book"

        viewModelScope.launch {
            epubRecoveryMutex.withLock {
                val latestState = _internalState.value
                if (latestState.selectedBookId != bookId || latestState.selectedEpubUri != uri) {
                    return@withLock
                }
                if (latestState.selectedEpubBook?.hasReadableExtractedContent() == true) {
                    return@withLock
                }

                _internalState.update {
                    if (it.selectedBookId == bookId) {
                        startReaderSession(it, bookId, type)
                    } else {
                        it
                    }
                }

                runCatching {
                    val item = bookStore.getFileByBookId(bookId)
                    restoreEpubReaderBook(
                        type = item?.type ?: type,
                        bookId = bookId,
                        displayName = item?.displayName ?: displayName,
                        uri = uri
                    )
                }.onSuccess { restoredBook ->
                    _internalState.update {
                        if (it.selectedBookId == bookId && it.selectedEpubUri == uri) {
                            markReaderSessionReady(it, bookId)
                                .copy(selectedEpubBook = restoredBook)
                        } else {
                            it
                        }
                    }
                    Timber.tag("EpubRecovery").i("Recovered missing extracted content for $bookId")
                }.onFailure { error ->
                    Timber.tag("EpubRecovery").e(error, "Failed to recover missing extracted content for $bookId")
                    _internalState.update {
                        if (it.selectedBookId == bookId && it.selectedEpubUri == uri) {
                            markReaderSessionFailed(
                                it,
                                bookId,
                                appContext.getString(R.string.error_load_file, error.message),
                            )
                        } else {
                            it
                        }
                    }
                }
            }
        }
    }

    private fun getDisplayPathFromUri(context: Context, uriString: String): String {
        val uri = uriString.toUri()
        val fallbackName = DocumentFile.fromTreeUri(context, uri)?.name ?: "Unknown Folder"
        if (DocumentsContract.isTreeUri(uri) && DocumentsContract.getTreeDocumentId(uri)
                .isNotEmpty()
        ) {
            val documentId = DocumentsContract.getTreeDocumentId(uri)
            val split = documentId.split(":")
            if (split.size > 1) {
                return split[1]
            }
        }
        return fallbackName
    }

    private val fontsRepository = appGraph.fontsRepository

    val customFonts = fontsRepository.getAllFonts().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun importFont(uri: Uri) {
        importFonts(listOf(uri))
    }

    fun importFonts(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _internalState.update { it.copy(isLoading = true) }
            try {
                uris.forEach { uri ->
                    val result = fontsRepository.importFont(uri)
                    result.onFailure {
                        showBanner(appContext.getString(R.string.error_import_font, it.message), isError = true)
                    }
                }
            } finally {
                _internalState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun deleteFont(fontId: String) {
        deleteFonts(listOf(fontId))
    }

    fun deleteFonts(fontIds: Collection<String>) {
        val uniqueFontIds = fontIds.filter { it.isNotBlank() }.toSet()
        if (uniqueFontIds.isEmpty()) return
        viewModelScope.launch {
            uniqueFontIds.forEach { fontId ->
                fontsRepository.deleteFont(fontId)
            }
            if (uniqueFontIds.any { _internalState.value.appFontPreference.referencesCustomFont(it) }) {
                setAppFontPreference(AppFontPreference.System)
            }
        }
    }

    fun deleteBookPermanently(bookId: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            @Suppress("UnusedVariable", "Unused") val item = bookStore.getFileByBookId(bookId) ?: return@launch

            Timber.d("Deleting book permanently from reader: $bookId")

            cleanupBookDataLocally(bookId)
            bookStore.deleteFilePermanently(listOf(bookId))

            withContext(Dispatchers.Main) {
                onDeleted()
            }
        }
    }

    private fun getFastFileId(context: Context, uri: Uri): String {
        var result = uri.toString()
        try {
            if (uri.scheme == "file") {
                uri.path?.let {
                    val file = File(it)
                    result = "${file.name}_${file.length()}"
                }
            } else {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val size = if (sizeIndex != -1) cursor.getLong(sizeIndex) else 0L
                        val name = if (nameIndex != -1) cursor.getString(nameIndex) else "unknown"
                        result = "${name}_${size}"
                    }
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to generate fast file ID")
        }
        return result
    }

    fun savePdfWithAnnotations(
        sourceUri: Uri,
        destUri: Uri,
        annotations: Map<Int, List<PdfAnnotation>>,
        richTextPageLayouts: List<io.github.fpqc.doxa.pdf.PageTextLayout>? = null,
        textBoxes: List<PdfTextBox>? = null,
        highlights: List<PdfUserHighlight>? = null,
        customHighlightColors: Map<PdfHighlightColor, Color> = emptyMap(),
        virtualPages: List<VirtualPage>
    ) {
        viewModelScope.launch {
            _internalState.update {
                it.copy(isLoading = true, bannerMessage = BannerMessage(appContext.getString(R.string.banner_saving_pdf)))
            }
            try {
                withContext(Dispatchers.IO) {
                    PdfiumAnnotationExporter.openNewCopy(appContext, sourceUri, destUri).use { outputStream ->
                        PdfiumAnnotationExporter.exportAnnotatedPdf(
                            context = appContext,
                            sourceUri = sourceUri,
                            destStream = outputStream,
                            virtualPages = virtualPages,
                            inkAnnotations = annotations,
                            richTextPageLayouts = richTextPageLayouts,
                            textBoxes = textBoxes,
                            highlights = highlights,
                            customHighlightColors = customHighlightColors
                        )
                    }
                }
                showBanner(appContext.getString(R.string.banner_pdf_saved))
            } catch (e: Exception) {
                Timber.e(e, "Failed to save annotated PDF")
                showBanner(appContext.getString(R.string.error_saving_pdf, e.localizedMessage), isError = true)
            } finally {
                _internalState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun saveOriginalPdf(sourceUri: Uri, destUri: Uri) {
        viewModelScope.launch {
            _internalState.update {
                it.copy(isLoading = true, bannerMessage = BannerMessage(appContext.getString(R.string.banner_saving_original_pdf)))
            }
            try {
                withContext(Dispatchers.IO) {
                    PdfiumAnnotationExporter.openNewCopy(appContext, sourceUri, destUri).use { out ->
                        requireNotNull(appContext.contentResolver.openInputStream(sourceUri)).use { it.copyTo(out) }
                    }
                }
                showBanner(appContext.getString(R.string.banner_original_pdf_saved))
            } catch (e: Exception) {
                Timber.e(e, "Failed to save original PDF")
                showBanner(appContext.getString(R.string.error_saving_pdf, e.localizedMessage), isError = true)
            } finally {
                _internalState.update { it.copy(isLoading = false) }
            }
        }
    }

    internal fun trackExternalOpenForClose(
        bookId: String,
        importedCopyUriString: String?,
        isTemporaryExternalIntent: Boolean
    ) {
        if (isTemporaryExternalIntent) {
            temporaryExternalSessionBookId = bookId
            if (importedCopyUriString != null) {
                externalOpenedBookId = bookId
                markPendingExternalFileRemoval(bookId, importedCopyUriString)
            }
            return
        }

        externalOpenedBookId = bookId
        if (
            importedCopyUriString != null &&
            prefs.getString(KEY_EXTERNAL_FILE_BEHAVIOR, EXTERNAL_FILE_BEHAVIOR_ASK) == "DELETE"
        ) {
            markPendingExternalFileRemoval(bookId, importedCopyUriString)
        }
    }

    data class PreparedAnnotationExport(
        val fileName: String,
        val contents: String
    )

    fun prepareAnnotationExport(
        item: RecentFileItem,
        format: AnnotationExportFormat,
        onReady: (PreparedAnnotationExport) -> Unit
    ) {
        viewModelScope.launch {
            _internalState.update {
                it.copy(isLoading = true, bannerMessage = BannerMessage(appContext.getString(R.string.banner_exporting_annotations)))
            }
            try {
                val latestItem = bookStore.getFileByBookId(item.bookId) ?: item
                val document = buildAnnotationExportDocument(latestItem)
                val exportText = AnnotationExportFormatter.render(document, format)
                if (exportText.isBlank()) {
                    showBanner(appContext.getString(R.string.banner_no_annotations_to_export), isError = true)
                    return@launch
                }
                onReady(
                    PreparedAnnotationExport(
                        fileName = AnnotationExportFormatter.suggestedFileName(document.bookTitle, format),
                        contents = exportText
                    )
                )
            } catch (e: Exception) {
                Timber.e(e, "Failed to prepare annotation export")
                showBanner(appContext.getString(R.string.error_exporting_annotations, e.localizedMessage ?: e.message.orEmpty()), isError = true)
            } finally {
                _internalState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun saveAnnotationExport(contents: String, destUri: Uri) {
        viewModelScope.launch {
            _internalState.update {
                it.copy(isLoading = true, bannerMessage = BannerMessage(appContext.getString(R.string.banner_exporting_annotations)))
            }
            try {
                if (contents.isBlank()) {
                    showBanner(appContext.getString(R.string.banner_no_annotations_to_export), isError = true)
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(destUri)?.use { output ->
                        output.write(contents.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open destination file.")
                }
                showBanner(appContext.getString(R.string.banner_annotations_exported))
            } catch (e: Exception) {
                Timber.e(e, "Failed to export annotations")
                showBanner(appContext.getString(R.string.error_exporting_annotations, e.localizedMessage ?: e.message.orEmpty()), isError = true)
            } finally {
                _internalState.update { it.copy(isLoading = false) }
            }
        }
    }

    private suspend fun buildAnnotationExportDocument(item: RecentFileItem): AnnotationExportDocument {
        val title = item.cardTitle(uiState.value.usePdfFileNameAsDisplayName)
        return when (item.type) {
            FileType.EPUB,
            FileType.MOBI,
            FileType.MD,
            FileType.TXT,
            FileType.HTML,
            FileType.FB2,
            FileType.DOCX,
            FileType.DOC,
            FileType.ODT,
            FileType.FODT,
            FileType.PPTX -> AnnotationExportFormatter.fromEpubHighlights(
                bookTitle = title,
                sourceType = item.type,
                highlights = EpubAnnotationSerializer.parseHighlightsJson(item.highlightsJson)
            )
            FileType.PDF -> AnnotationExportFormatter.fromPdfAnnotations(
                bookTitle = title,
                annotations = pdfHighlightRepository.loadHighlights(item.bookId).map { it.toSharedPdfHighlightAnnotation() }
            )
            else -> AnnotationExportDocument(title, item.type, emptyList())
        }
    }

    fun saveOriginalFile(sourceUri: Uri, destUri: Uri) {
        viewModelScope.launch {
            _internalState.update {
                it.copy(isLoading = true, bannerMessage = BannerMessage(appContext.getString(R.string.banner_saving_original_file)))
            }
            try {
                withContext(Dispatchers.IO) {
                    require(sourceUri != destUri)
                    copyUriBytes(sourceUri, destUri)
                }
                showBanner(appContext.getString(R.string.banner_original_file_saved))
            } catch (e: Exception) {
                Timber.e(e, "Failed to save original file")
                showBanner(appContext.getString(R.string.error_saving_file, e.localizedMessage ?: e.message.orEmpty()), isError = true)
            } finally {
                _internalState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun togglePinForContextualItems(isHome: Boolean) {
        if (_internalState.value.contextualActionItems.isEmpty()) return

        var pinsToPersist: Set<String> = emptySet()
        _internalState.update { state ->
            val updated = togglePinsForSelectedBooks(
                current = state,
                isHome = isHome
            )
            pinsToPersist = if (isHome) updated.pinnedHomeBookIds else updated.pinnedLibraryBookIds
            updated
        }
        prefs.edit { putStringSet(if (isHome) KEY_PINNED_HOME else KEY_PINNED_LIBRARY, pinsToPersist) }
    }

    fun updateLibraryFilters(filters: LibraryFilters) {
        val sanitizedFilters = filters.copy(
            fileTypes = filters.fileTypes.filterTo(mutableSetOf()) { it in ANDROID_READABLE_FILE_TYPES }
        )
        _internalState.update { it.withSharedLibraryAction(SharedLibraryAction.FiltersChanged(sanitizedFilters)) }

        prefs.edit {
            putStringSet(KEY_FILTER_FILE_TYPES, sanitizedFilters.fileTypes.map { it.name }.toSet())
            putStringSet(KEY_FILTER_FOLDERS, sanitizedFilters.sourceFolders)
            putString(KEY_FILTER_READ_STATUS, sanitizedFilters.readStatus.name)
            putStringSet(KEY_FILTER_TAG_IDS, sanitizedFilters.tagIds)
        }

        Timber.d("Library filters updated and persisted: $sanitizedFilters")
    }

    suspend fun sharePdf(
        activityContext: Context,
        sourceUri: Uri,
        annotations: Map<Int, List<PdfAnnotation>>,
        richTextPageLayouts: List<io.github.fpqc.doxa.pdf.PageTextLayout>? = null,
        textBoxes: List<PdfTextBox>? = null,
        highlights: List<PdfUserHighlight>? = null,
        customHighlightColors: Map<PdfHighlightColor, Color> = emptyMap(),
        includeAnnotations: Boolean,
        filename: String,
        virtualPages: List<VirtualPage>? = null
    ) {
        withContext(Dispatchers.IO) {
            try {
                val artifact = AndroidShareArtifactManager.createSuspending(appContext, filename, write = { outputStream ->
                    if (includeAnnotations) {
                        PdfiumAnnotationExporter.exportAnnotatedPdf(
                            context = appContext,
                            sourceUri = sourceUri,
                            destStream = outputStream,
                            virtualPages = virtualPages,
                            inkAnnotations = annotations,
                            richTextPageLayouts = richTextPageLayouts,
                            textBoxes = textBoxes,
                            highlights = highlights,
                            customHighlightColors = customHighlightColors
                        )
                    } else {
                        appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                            input.copyTo(outputStream)
                        }
                    }
                })

                val shareIntent = AndroidShareArtifactManager.buildShareIntent(
                    artifact = artifact,
                    mimeType = "application/pdf",
                    title = artifact.fileName,
                    subject = appContext.getString(R.string.share_subject, artifact.fileName),
                )

                val chooser = Intent.createChooser(shareIntent, appContext.getString(R.string.share_chooser_title))

                if (activityContext !is android.app.Activity) {
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }

                withContext(Dispatchers.Main) { activityContext.startActivity(chooser) }
            } catch (e: Exception) {
                Timber.e(e, "Share failed")
                showBanner(appContext.getString(R.string.error_share_failed, e.localizedMessage), isError = true)
            }
        }
    }

    suspend fun shareOriginalFile(
        activityContext: Context,
        sourceUri: Uri,
        fileType: FileType,
        filename: String
    ) {
        withContext(Dispatchers.IO) {
            try {
                val artifact = AndroidShareArtifactManager.create(appContext, filename, write = { output ->
                    appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                        input.copyTo(output)
                    } ?: error("Could not open source file.")
                })

                val mimeType = SharedFileCapabilities.mimeTypeFor(fileType) ?: "application/octet-stream"
                val shareIntent = AndroidShareArtifactManager.buildShareIntent(
                    artifact = artifact,
                    mimeType = mimeType,
                    title = artifact.fileName,
                    subject = appContext.getString(R.string.share_subject, artifact.fileName),
                )
                val chooser = Intent.createChooser(shareIntent, appContext.getString(R.string.share_file_chooser_title))
                if (activityContext !is android.app.Activity) {
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                withContext(Dispatchers.Main) { activityContext.startActivity(chooser) }
            } catch (e: Exception) {
                Timber.e(e, "Share original file failed")
                showBanner(appContext.getString(R.string.error_share_failed, e.localizedMessage ?: e.message.orEmpty()), isError = true)
            }
        }
    }

    private fun copyUriBytes(sourceUri: Uri, destUri: Uri) {
        exportOriginal(appContext.contentResolver, sourceUri, destUri)
    }

    private suspend fun flushFolderMetadata(bookId: String, reason: String) {
        if (bookStore.getFileByBookId(bookId)?.sourceFolderUri == null) return
        bookStore.mirrorReadingProgressToRecentFiles(bookId)
        if (bookStore.getFileByBookId(bookId)?.sourceFolderUri == null) return
        val saved = folderMirrorStore.syncLocalMetadataToFolder(bookId, force = true)
        if (!saved) {
            // Re-mark so the next flush retries instead of losing the
            // position for this book entirely.
            readerMetadata.retry(bookId)
            Timber.tag("FolderAnnotationSync").w(
                "Folder metadata sidecar write failed; will retry on next flush: $bookId"
            )
        }
        FolderAnnotationExportWorker.markPending(
            context = appContext,
            bookId = bookId,
            reason = reason,
            immediate = false,
        )
    }

    /** Flush local sidecars when the last activity stops. */
    private fun installReadingPositionFlushOnBackground() {
        val application = getApplication<Application>() as? Application ?: return
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) {
                    startedActivityCountForFlush++
                }

                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) {
                    startedActivityCountForFlush--
                    if (startedActivityCountForFlush > 0) return
                    startedActivityCountForFlush = 0
                    viewModelScope.launch(Dispatchers.IO) {
                        readerMetadata.flush(reason = "app_background")
                        sftp?.client?.leave()
                    }
                }

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            }
        )
    }

    suspend fun onPdfSidecarsCommitted(bookId: String, reason: String, immediate: Boolean) {
        val book = bookStore.getFileByBookId(bookId)
        if (book?.sourceFolderUri != null) {
            FolderAnnotationExportWorker.markPending(
                context = appContext,
                bookId = bookId,
                reason = reason,
                immediate = immediate,
            )
        }
    }

    fun hideItemsFromRecentsView() {
        val itemsToHide = _internalState.value.contextualActionItems
        if (itemsToHide.isNotEmpty()) {
            Timber.d("DeleteDebug: Hiding ${itemsToHide.size} items from recents view.")
            viewModelScope.launch {
                val bookIdsToHide = itemsToHide.map { it.bookId }
                Timber.d("DeleteDebug: Marking book IDs as not recent: $bookIdsToHide")
                bookStore.markAsNotRecent(bookIdsToHide)
                _internalState.update { it.withClearedLibraryBookSelection() }

            }
        } else {
            Timber.w("DeleteDebug: Attempted to hide items, but none were selected.")
        }
    }

    open fun clearSelectedFile() {
        Timber.i("clearSelectedFile called.")

        val appOpenCount = prefs.getInt(KEY_APP_OPEN_COUNT, 0)
        if (!hasRequestedReviewInThisSession && appOpenCount >= 3) {
            viewModelScope.launch {
                _reviewRequestEvent.send(Unit)
                hasRequestedReviewInThisSession = true
            }
        }

        val closingBookId = _internalState.value.selectedBookId
        val closingUri = _internalState.value.run { selectedPdfUri ?: selectedEpubUri }
        val uriString = closingUri?.toString()
        val isTemporaryExternalSession = closingBookId != null && closingBookId == temporaryExternalSessionBookId
        cloudFolderLogD(
            "event=reader_close_start operation=${cloudFolderOperationId("reader-close", closingBookId.orEmpty(), uriString.orEmpty())} " +
                "correlation=${cloudFolderSyncCorrelationId("reader-close", closingBookId.orEmpty(), uriString.orEmpty())} " +
                "book=${cloudFolderSafeId(closingBookId)} source=${cloudFolderSafeUri(closingUri)}",
        )

        _internalState.update { current ->
            closeReaderSession(current).copy(
                selectedPdfUri = null,
                selectedEpubUri = null,
                selectedEpubBook = null,
                isTemporaryExternalOpen = false,
                initialLocator = null,
                initialPageInBook = null,
                initialPageInBookIsExplicit = false,
                isOpeningFromTtsNotification = false,
                librarySearchDeepLink = null
            )
        }
        if (!isTemporaryExternalSession) {
            clearPersistedReaderSession()
        }

        var removesExternalFileOnClose = false
        if (closingBookId != null && (closingBookId == externalOpenedBookId || isTemporaryExternalSession)) {
            val behavior = if (isTemporaryExternalSession) {
                EXTERNAL_FILE_BEHAVIOR_TEMPORARY
            } else {
                prefs.getString(KEY_EXTERNAL_FILE_BEHAVIOR, EXTERNAL_FILE_BEHAVIOR_ASK) ?: EXTERNAL_FILE_BEHAVIOR_ASK
            }
            when (mobileExternalFileCloseAction(behavior, isTemporaryExternalSession)) {
                MobileExternalFileCloseAction.PROMPT -> {
                    _internalState.update { it.copy(showExternalFileSavePromptFor = closingBookId) }
                }
                MobileExternalFileCloseAction.DELETE -> {
                    removesExternalFileOnClose = true
                    if (behavior == EXTERNAL_FILE_BEHAVIOR_TEMPORARY) {
                        val shouldDeleteImportedCopy = closingBookId == externalOpenedBookId
                        if (shouldDeleteImportedCopy) {
                            viewModelScope.launch {
                                deletePendingExternalFileRemoval(PendingExternalFileRemoval(closingBookId, uriString))
                                _temporaryExternalOpenFinished.send(Unit)
                            }
                        } else {
                            viewModelScope.launch {
                                _temporaryExternalOpenFinished.send(Unit)
                            }
                        }
                    } else {
                        deletePendingExternalFileRemoval(closingBookId, uriString)
                    }
                }
                MobileExternalFileCloseAction.KEEP -> {
                    clearPendingExternalFileRemovals(setOf(closingBookId))
                }
            }
            externalOpenedBookId = null
            temporaryExternalSessionBookId = null
        }

        if (uriString != null && !removesExternalFileOnClose) {
            viewModelScope.launch {
                // Reader callbacks save position/bookmarks asynchronously.
                // Await the writes queued before close, then read a fresh
                // Room row for both the main sync payload and the folder
                // sidecar snapshot.
                val closeOperation = cloudFolderOperationId("reader-close", closingBookId.orEmpty(), uriString)
                val closeCorrelation = cloudFolderSyncCorrelationId("reader-close", closingBookId.orEmpty(), uriString)
                cloudFolderLogD(
                    "event=reader_state_wait_start operation=$closeOperation correlation=$closeCorrelation " +
                        "book=${cloudFolderSafeId(closingBookId)} source=${cloudFolderSafeUri(closingUri)}",
                )
                // The close flush drains this book's pending entry, so a
                // position saved moments before closing cannot be re-pushed
                // by the interval ticker afterwards.
                closingBookId?.let { readerMetadata.remove(it) }
                annotationWrites.drain()
                readerWrites.awaitBook(uriString, closingBookId)
                // One library-row write per close, not one per page turn.
                closingBookId?.let { bookStore.mirrorReadingProgressToRecentFiles(it) }
                cloudFolderLogD(
                    "event=reader_state_wait_end operation=$closeOperation correlation=$closeCorrelation " +
                        "book=${cloudFolderSafeId(closingBookId)} result=complete",
                )
                val freshBook = bookStore.getFileByUri(uriString)
                    ?: selectedBookRowForManagedFile(closingUri)
                freshBook?.let {
                    cloudFolderLogD(
                        "event=reader_close_snapshot operation=$closeOperation correlation=$closeCorrelation " +
                            "book=${cloudFolderSafeId(it.bookId)} source=${cloudFolderSafeUri(it.sourceFolderUri?.toUri())} " +
                            "readTs=${it.effectiveReadingPositionModifiedTimestamp()} page=${it.lastPage ?: "none"} " +
                            "chapter=${it.lastChapterIndex ?: "none"} block=${it.locatorBlockIndex ?: "none"} " +
                            "char=${it.locatorCharOffset ?: "none"} progress=${it.progressPercentage ?: "none"} " +
                            "folderBook=${it.sourceFolderUri != null}",
                    )
                    if (it.sourceFolderUri != null) {
                        flushFolderMetadata(it.bookId, reason = "reader_close")
                        cloudFolderLogD(
                            "event=reader_close_sidecar_commit operation=$closeOperation correlation=$closeCorrelation " +
                                "book=${cloudFolderSafeId(it.bookId)} result=delegated",
                        )
                        // Close is the last chance to carry annotations too, so
                        // this one stays immediate rather than waiting for the
                        // batched export.
                        FolderAnnotationExportWorker.markPending(
                            context = appContext,
                            bookId = it.bookId,
                            reason = "reader_close",
                            immediate = true,
                        )
                    }
                }
            }
        }
    }

    private fun loadSyncedFoldersFromPrefs(): List<SyncedFolder> {
        val jsonString = prefs.getString(SyncedFolderPrefs.KEY_SYNCED_FOLDERS_JSON, null)
        val oldUri = prefs.getString(SyncedFolderPrefs.KEY_LEGACY_SYNCED_FOLDER_URI, null)
        val decodedFolders = SyncedFolderPrefs.decodeSyncedFolders(
            jsonString = jsonString,
            legacyUri = oldUri,
            legacyLastScanTime = prefs.getLong(SyncedFolderPrefs.KEY_LEGACY_LAST_FOLDER_SCAN_TIME, 0L),
            legacyNameResolver = { uri -> getDisplayPathFromUri(appContext, uri) }
        )
        val folders = decodedFolders.map { folder ->
            val existingRootId = folder.cloudRootId
            if (existingRootId?.isNotBlank() == true) {
                folder.copy(cloudRootId = existingRootId.trim())
            } else {
                // Migrate legacy URI-only bindings to a fresh logical root.
                // The random seed is never uploaded and the generated ID is
                // persisted locally alongside the provider URI.
                folder.copy(cloudRootId = cloudFolderRootId("android-root:${UUID.randomUUID()}"))
            }
        }
        if (jsonString != null && folders != decodedFolders) {
            saveSyncedFoldersToPrefs(folders)
        }

        if (jsonString == null && prefs.contains(SyncedFolderPrefs.KEY_LEGACY_SYNCED_FOLDER_URI) && oldUri != null) {
            saveSyncedFoldersToPrefs(folders)
            prefs.edit {
                remove(SyncedFolderPrefs.KEY_LEGACY_SYNCED_FOLDER_URI)
                remove(SyncedFolderPrefs.KEY_LEGACY_LAST_FOLDER_SCAN_TIME)
            }
        }
        return folders.distinctBy { it.uriString }
    }

    private fun saveSyncedFoldersToPrefs(folders: List<SyncedFolder>) {
        prefs.edit {
            putString(
                SyncedFolderPrefs.KEY_SYNCED_FOLDERS_JSON,
                // App-private cloud materializations have a separate
                // account-scoped registry. Keeping them out of this legacy
                // JSON means older builds continue to see only SAF folders.
                SyncedFolderPrefs.encodeSyncedFolders(
                    folders.filterNot { it.isAppManaged || it.isCloudPlaceholder }
                )
            )
        }
    }

    fun addSyncedFolder(folderUri: Uri) {
        val currentFolders = _internalState.value.syncedFolders
        when (syncedFolderAddDecision(currentFolders, folderUri.toString())) {
            SyncedFolderAddDecision.LIMIT_REACHED -> {
                showBanner(
                    appContext.getString(R.string.error_folder_limit_reached, MAX_SYNCED_FOLDER_COUNT),
                    isError = true,
                )
                return
            }
            SyncedFolderAddDecision.ALREADY_SYNCED -> {
                showBanner(appContext.getString(R.string.error_folder_already_synced), isError = true)
                return
            }
            SyncedFolderAddDecision.INVALID_URI -> return
            SyncedFolderAddDecision.ALLOWED -> Unit
        }

        viewModelScope.launch {
            try {
                appContext.contentResolver.takePersistableUriPermission(
                    folderUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )

                val name = getDisplayPathFromUri(appContext, folderUri.toString())
                val newFolder = SyncedFolder(
                    uriString = folderUri.toString(),
                    name = name,
                    lastScanTime = 0L,
                    allowedFileTypes = ANDROID_SYNCABLE_FILE_TYPES,
                    localSyncEnabled = true,
                    cloudRootId = cloudFolderRootId("android-root:${UUID.randomUUID()}"),
                )
                val newStats = currentFolders.withSyncedFolder(newFolder)
                saveSyncedFoldersToPrefs(newStats)

                _internalState.update {
                    it.copy(
                        syncedFolders = newStats
                    )
                }

                triggerFolderSyncWorker(
                    metadataOnly = false,
                    showFeedback = true,
                    targetFolderUriString = newFolder.uriString
                )
                showBanner(appContext.getString(R.string.banner_folder_added, name))

            } catch (e: SecurityException) {
                Timber.e(e, "Failed to take permissions for $folderUri")
                showBanner(appContext.getString(R.string.error_access_folder_permissions), isError = true)
            }
        }
    }

    fun removeSyncedFolder(folder: SyncedFolder) {
        viewModelScope.launch {
            ReaderPerfLog.d("FolderRemove request folder=${folder.uriString}")
            SafeWorkManager.cancelUniqueWork(appContext, FolderSyncWorker.WORK_NAME_ONETIME)
            SafeWorkManager.cancelUniqueWork(appContext, MetadataExtractionWorker.WORK_NAME)

            val currentFolders = _internalState.value.syncedFolders.withoutSyncedFolder(folder.uriString)

            saveSyncedFoldersToPrefs(currentFolders)
            _internalState.update { it.copy(syncedFolders = currentFolders) }

            val filesToRemove = bookStore.getFilesBySourceFolder(folder.uriString)
            folderMirrorStore.deleteFilesBySourceFolder(folder.uriString)
            filesToRemove.forEach { cleanupBookDataLocally(it.bookId) }
            try {
                appContext.contentResolver.releasePersistableUriPermission(
                    folder.uriString.toUri(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (e: Exception) {
                Timber.w("Failed to release permissions: ${e.message}")
            }

            if (currentFolders.isEmpty()) {
                SafeWorkManager.cancelUniqueWork(appContext, FolderSyncWorker.WORK_NAME)
            }

            showBanner(appContext.getString(R.string.banner_folder_removed))
        }
    }

    fun setFolderLocalSyncEnabled(
        folder: SyncedFolder,
        enabled: Boolean,
        removeSyncDataFolder: Boolean = false
    ) {
        viewModelScope.launch {
            val previousFolders = _internalState.value.syncedFolders
            if (previousFolders.none { it.uriString == folder.uriString }) return@launch
            val currentFolders = previousFolders.withSyncedFolderLocalSync(folder.uriString, enabled)
            val updatedFolder = currentFolders.first { it.uriString == folder.uriString }
            saveSyncedFoldersToPrefs(currentFolders)
            _internalState.update { it.copy(syncedFolders = currentFolders) }

            if (enabled) {
                showBanner(appContext.getString(R.string.banner_folder_local_sync_enabled))
                triggerFolderSyncWorker(
                    metadataOnly = false,
                    showFeedback = true,
                    targetFolderUriString = updatedFolder.uriString
                )
            } else {
                SafeWorkManager.cancelUniqueWork(appContext, FolderSyncWorker.WORK_NAME_ONETIME)
                SafeWorkManager.cancelUniqueWork(appContext, MetadataExtractionWorker.WORK_NAME)

                if (removeSyncDataFolder) {
                    val removed = withContext(Dispatchers.IO) {
                        LocalSyncUtils.deleteSyncDataFolder(appContext, updatedFolder.uriString.toUri())
                    }
                    val message = if (removed) {
                        appContext.getString(R.string.banner_folder_local_sync_disabled_removed_data)
                    } else {
                        appContext.getString(R.string.banner_folder_sync_data_remove_failed)
                    }
                    showBanner(message, isError = !removed)
                } else {
                    showBanner(appContext.getString(R.string.banner_folder_local_sync_disabled))
                }
            }
        }
    }

    fun syncFolderMetadata(showFeedback: Boolean = false) {
        triggerFolderSyncWorker(metadataOnly = true, showFeedback = showFeedback)
    }

    fun scanSyncedFolder() {
        triggerFolderSyncWorker(metadataOnly = false, showFeedback = true)
    }

    private fun triggerFolderSyncWorker(
        metadataOnly: Boolean,
        showFeedback: Boolean,
        targetFolderUriString: String? = null
    ) {
        val allFolders = _internalState.value.syncedFolders
        val folders = if (targetFolderUriString.isNullOrBlank()) {
            allFolders.filter { it.localSyncEnabled && !it.isCloudPlaceholder }
        } else {
            allFolders.filter {
                it.uriString == targetFolderUriString && it.localSyncEnabled && !it.isCloudPlaceholder
            }
        }
        if (folders.isEmpty()) {
            if (showFeedback) {
                showBanner(appContext.getString(R.string.error_no_enabled_folder_sync), isError = true)
            }
            return
        }

        val targetFolderName = targetFolderUriString
            ?.let { target -> allFolders.firstOrNull { it.uriString == target }?.name ?: target }
        ReaderPerfLog.d(
            "FolderSync request folders=${folders.size} target=${targetFolderName ?: "ALL"} " +
                "metadataOnly=$metadataOnly feedback=$showFeedback"
        )

        if (!metadataOnly) {
            SafeWorkManager.cancelUniqueWork(appContext, MetadataExtractionWorker.WORK_NAME)
        }
        val data = androidx.work.Data.Builder()
            .putBoolean(FolderSyncWorker.KEY_METADATA_ONLY, metadataOnly)
            .apply {
                if (!targetFolderUriString.isNullOrBlank()) {
                    putString(FolderSyncWorker.KEY_TARGET_FOLDER_URI, targetFolderUriString)
                }
            }
            .build()

        val request = OneTimeWorkRequestBuilder<FolderSyncWorker>()
            .setInputData(data)
            // Retry timing only; local indexing is offline-capable so no constraints.
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                30L,
                TimeUnit.SECONDS
            )
            .build()

        val enqueued = SafeWorkManager.enqueueUniqueWork(
            appContext,
            FolderSyncWorker.WORK_NAME_ONETIME, ExistingWorkPolicy.REPLACE, request
        )
        // WorkManager can be unavailable on devices with a broken JobScheduler
        // (see SafeWorkManager); report it like any other sync failure instead
        // of observing a request that will never run.
        val workInfoFlow = if (enqueued) {
            SafeWorkManager.getWorkInfoByIdFlow(appContext, request.id)
        } else {
            null
        }
        if (workInfoFlow == null) {
            if (showFeedback) {
                _internalState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = appContext.getString(R.string.error_sync_failed),
                        bannerMessage = null
                    )
                }
            }
            return
        }

        viewModelScope.launch {
            workInfoFlow.filterNotNull().first { workInfo ->
                when (workInfo.state) {
                    WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED -> {
                        if (showFeedback) {
                            val msg = if (metadataOnly) appContext.getString(R.string.banner_folder_sync_updating) else appContext.getString(R.string.banner_folder_sync_scanning)
                            _internalState.update {
                                it.copy(
                                    isLoading = false,
                                    isRefreshing = true,
                                    bannerMessage = BannerMessage(msg, isPersistent = true)
                                )
                            }
                        }
                    }

                    WorkInfo.State.SUCCEEDED -> {
                        _internalState.update {
                            it.copy(
                                isLoading = false,
                                isRefreshing = false,
                                bannerMessage = if (showFeedback) BannerMessage(appContext.getString(R.string.banner_folder_sync_complete)) else it.bannerMessage,
                                lastFolderScanTime = System.currentTimeMillis(),
                                syncedFolders = loadSyncedFoldersFromPrefs()
                            )
                        }
                    }

                    WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                        _internalState.update {
                            it.copy(
                                isLoading = false,
                                isRefreshing = false,
                                errorMessage = if (showFeedback) appContext.getString(R.string.error_sync_failed) else it.errorMessage,
                                bannerMessage = null
                            )
                        }
                    }

                    else -> Unit
                }

                if (workInfo.state.isFinished) {
                    SafeWorkManager.pruneWork(appContext)
                }
                workInfo.state.isFinished
            }
        }
    }

    fun updateFolderFilters(folder: SyncedFolder, newFilters: Set<FileType>) {
        viewModelScope.launch(Dispatchers.IO) {
            val previousFolders = _internalState.value.syncedFolders
            if (previousFolders.any { it.uriString == folder.uriString }) {
                val currentFolders = previousFolders.withSyncedFolderFileTypes(
                    uriString = folder.uriString,
                    requestedFileTypes = newFilters,
                    supportedFileTypes = ANDROID_SYNCABLE_FILE_TYPES,
                )
                val sanitizedFilters = currentFolders
                    .first { it.uriString == folder.uriString }
                    .allowedFileTypes
                saveSyncedFoldersToPrefs(currentFolders)
                _internalState.update { it.copy(syncedFolders = currentFolders) }

                val filesToRemove = bookStore.getFilesBySourceFolder(folder.uriString)
                    .filter { it.type !in sanitizedFilters }

                if (filesToRemove.isNotEmpty()) {
                    Timber.d("Removing ${filesToRemove.size} files that no longer match the filter for folder ${folder.name}")
                    val idsToRemove = filesToRemove.map { it.bookId }

                    idsToRemove.forEach { bookId ->
                        cleanupBookDataLocally(bookId)
                    }
                    bookStore.deleteFilePermanently(idsToRemove)
                }

                withContext(Dispatchers.Main) {
                    triggerFolderSyncWorker(
                        metadataOnly = false,
                        showFeedback = true,
                        targetFolderUriString = folder.uriString
                    )
                }
            }
        }
    }

    fun disconnectAllSyncedFolders() {
        viewModelScope.launch {
            ReaderPerfLog.d("FolderRemove disconnect all folders=${_internalState.value.syncedFolders.size}")
            SafeWorkManager.cancelUniqueWork(appContext, FolderSyncWorker.WORK_NAME_ONETIME)
            SafeWorkManager.cancelUniqueWork(appContext, FolderSyncWorker.WORK_NAME)
            SafeWorkManager.cancelUniqueWork(appContext, MetadataExtractionWorker.WORK_NAME)

            val folders = _internalState.value.syncedFolders
            folders.forEach { folder ->
                val filesToRemove = bookStore.getFilesBySourceFolder(folder.uriString)
                folderMirrorStore.deleteFilesBySourceFolder(folder.uriString)
                filesToRemove.forEach { cleanupBookDataLocally(it.bookId) }
                try {
                    appContext.contentResolver.releasePersistableUriPermission(
                        folder.uriString.toUri(), PERSISTED_URI_GRANT_FLAGS
                    )
                } catch (_: Exception) {
                }
            }

            prefs.edit {
                remove(SyncedFolderPrefs.KEY_SYNCED_FOLDERS_JSON)
                remove(SyncedFolderPrefs.KEY_LEGACY_SYNCED_FOLDER_URI)
            }
            _internalState.update { it.copy(syncedFolders = emptyList()) }
        }
    }

    private suspend fun addFileToRecent(
        uri: Uri,
        type: FileType,
        bookId: String,
        epubBook: EpubBook? = null,
        customDisplayName: String? = null,
        isRecent: Boolean,
        sourceFolderUri: String? = null,
        bundleResult: CalibreBundleResult? = null,
        batch: MutableList<String>? = null
    ) = withContext(Dispatchers.IO) {
        val addStart = System.currentTimeMillis()
        Timber.tag("FileOpenPerf")
            .d("[$bookId] addFileToRecent START | type=$type | hasEpubBook=${epubBook != null}")
        val isNewBook = withContext(Dispatchers.IO) {
            bookStore.getFileByBookId(bookId) == null
        }

        val fileSize = withContext(Dispatchers.IO) {
            try {
                if (uri.scheme == "file") {
                    uri.path?.let { File(it).length() } ?: 0L
                } else {
                    appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIndex != -1) cursor.getLong(sizeIndex) else 0L
                        } else 0L
                    } ?: 0L
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to get file size for $uri")
                0L
            }
        }
        val fileContentModifiedTimestamp = withContext(Dispatchers.IO) {
            try {
                if (uri.scheme == "file") {
                    uri.path?.let { File(it).lastModified() } ?: 0L
                } else {
                    DocumentFile.fromSingleUri(appContext, uri)?.lastModified() ?: 0L
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to get file modified time for $uri")
                0L
            }
        }

        val existingItem = bookStore.getFileByBookId(bookId)
        val displayName = customDisplayName ?: existingItem?.displayName ?: getFileNameFromUri(
            uri, appContext
        ) ?: "Unknown File"

        var coverPath: String? = bundleResult?.coverCachePath
        var title: String? = bundleResult?.title
        var author: String? = bundleResult?.author
        var seriesName: String? = bundleResult?.seriesName
        var seriesIndex: Double? = bundleResult?.seriesIndex
        var description: String? = bundleResult?.description
        var bookForMetadata = epubBook

        if (bookForMetadata == null && bundleResult == null && type in EPUB_READER_FILE_TYPES) {
            Timber.d("Parsing downloaded book for cover/metadata: $displayName")
            Timber.tag("FileOpenPerf")
                .d("[$bookId] addFileToRecent: Starting metadata parsing (no book provided)")
            val parseStart = System.currentTimeMillis()
            try {
                importMutex.withLock {
                    bookForMetadata = withContext(Dispatchers.IO) {
                        appContext.contentResolver.openInputStream(uri)?.use { inputStream ->
                            when (type) {
                                FileType.EPUB -> {
                                    epubParser.createEpubBook(
                                        inputStream = inputStream,
                                        bookId = bookId,
                                        originalBookNameHint = displayName,
                                        parseContent = false
                                    )
                                }
                                FileType.MOBI -> {
                                    mobiParser.createMobiBook(
                                        inputStream = inputStream,
                                        bookId = bookId,
                                        originalBookNameHint = displayName,
                                        parseContent = false
                                    )
                                }
                                FileType.FB2 -> {
                                    fb2Parser.createFb2Book(
                                        inputStream = inputStream,
                                        bookId = bookId,
                                        originalBookNameHint = displayName,
                                        parseContent = false
                                    )
                                }
                                FileType.ODT, FileType.FODT -> {
                                    odtParser.createOdtBook(
                                        inputStream = inputStream,
                                        bookId = bookId,
                                        originalBookNameHint = displayName,
                                        isFlat = type == FileType.FODT,
                                        parseContent = false
                                    )
                                }
                                else -> {
                                    singleFileImporter.importSingleFile(
                                        inputStream,
                                        type,
                                        originalBookNameHint = displayName,
                                        bookId = bookId,
                                        parseContent = false
                                    )
                                }
                            }
                        }
                    }
                }
                Timber.tag("FileOpenPerf")
                    .d("[$bookId] addFileToRecent: Metadata parsing completed | elapsed=${System.currentTimeMillis() - parseStart}ms")
            } catch (e: Exception) {
                Timber.e(
                    e,
                    "Failed to parse metadata for book: $displayName. Proceeding with basic info."
                )
                bookForMetadata = null
            }
            Timber.tag("FileOpenPerf")
                .d("[$bookId] addFileToRecent COMPLETE | totalElapsed=${System.currentTimeMillis() - addStart}ms")
        }

        val finalBookMetadata = bookForMetadata

        if (type in EPUB_READER_FILE_TYPES && finalBookMetadata != null) {
            title = title ?: finalBookMetadata.title.takeIf { it.isNotBlank() && it != "content" } ?: displayName

            author = author ?: finalBookMetadata.author.takeIf {
                it.isNotBlank() && !it.equals("Unknown", ignoreCase = true)
            }

            if (coverPath == null) {
                finalBookMetadata.coverImage?.let { cover ->
                    coverPath = bookArtifactStore.saveCoverToCache(cover, uri)
                }
            }

            seriesName = seriesName ?: finalBookMetadata.seriesName
            seriesIndex = seriesIndex ?: finalBookMetadata.seriesIndex
            description = description ?: finalBookMetadata.description
        } else if (type in PDF_VIEWER_FILE_TYPES) {
            if (type in COMIC_ARCHIVE_FILE_TYPES && uri.scheme != "opds-pse") {
                // A streamed OPDS comic has no archive to read; only local files
                // carry a ComicInfo.xml sidecar.
                val comicMetadata = runCatching {
                    ComicInfoArchiveReader.read(
                        type = type,
                        openStream = { appContext.contentResolver.openInputStream(uri) },
                        openFileDescriptor = { appContext.contentResolver.openFileDescriptor(uri, "r") },
                        cacheDir = appContext.cacheDir
                    )
                }.onFailure { Timber.w(it, "Failed to extract ComicInfo.xml for $displayName") }
                    .getOrNull()

                title = title ?: comicMetadata?.title?.takeIf { it.isNotBlank() && !it.equals("content", ignoreCase = true) }
                author = author ?: comicMetadata?.author?.takeIf {
                    it.isNotBlank() && !it.equals("Unknown", ignoreCase = true)
                }
                description = description ?: comicMetadata?.description
                seriesName = seriesName ?: comicMetadata?.seriesName
                seriesIndex = seriesIndex ?: comicMetadata?.seriesIndex
            }
            title = title ?: displayName

            if (type == FileType.PDF) {
                try {
                    appContext.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        PdfiumEngineProvider.withPdfium {
                            PdfiumCoreProvider.core.newDocument(pfd).use { pdfDocument ->
                                val meta = pdfDocument.getDocumentMeta()

                                val extractedTitle = meta.title
                                if (!extractedTitle.isNullOrBlank() && title == displayName) {
                                    title = extractedTitle
                                }

                                val extractedAuthor = meta.author
                                if (!extractedAuthor.isNullOrBlank() && author == null) {
                                    author = extractedAuthor
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Timber.e(e, "Failed to extract PDF title using PdfiumCore")
                }

                if (coverPath == null) {
                    val pdfCoverGenerator = PdfCoverGenerator(appContext)
                    val coverBitmap = pdfCoverGenerator.generateCover(uri)
                    if (coverBitmap != null) {
                        coverPath = bookArtifactStore.saveCoverToCache(coverBitmap, uri)
                    }
                }
            } else if (type == FileType.PPTX) {
                if (coverPath == null) {
                    val pptxCoverGenerator = PptxCoverGenerator(appContext)
                    val coverBitmap = pptxCoverGenerator.generateCover(uri)
                    if (coverBitmap != null) {
                        coverPath = bookArtifactStore.saveCoverToCache(coverBitmap, uri)
                    }
                }
            }
            // Comic archives intentionally fall through to the generic thumbnail below: it renders
            // page one from the CBZ stream itself instead of copying the whole archive into cache.
        }
        if (coverPath == null) {
            val thumbnailItem = RecentFileItem(
                bookId = bookId,
                uriString = uri.toString(),
                type = type,
                displayName = displayName,
                timestamp = System.currentTimeMillis(),
                title = title,
                author = author,
                isRecent = isRecent,
                sourceFolderUri = sourceFolderUri,
                fileSize = fileSize,
                fileContentModifiedTimestamp = fileContentModifiedTimestamp,
                seriesName = seriesName,
                seriesIndex = seriesIndex,
                description = description
            )
            try {
                ContentThumbnailGenerator(appContext).generate(thumbnailItem)?.let { thumbnail ->
                    try {
                        coverPath = bookArtifactStore.saveCoverToCache(thumbnail, uri)
                    } finally {
                        thumbnail.recycle()
                    }
                }
            } catch (e: Exception) {
                Timber.w(e, "Failed to generate content thumbnail for $displayName")
            }
        }

        val newLastModifiedTimestamp =
            existingItem?.lastModifiedTimestamp ?: System.currentTimeMillis()

        val newItem = RecentFileItem(
            bookId = bookId,
            uriString = uri.toString(),
            type = type,
            displayName = displayName,
            timestamp = System.currentTimeMillis(),
            coverImagePath = coverPath,
            title = title,
            author = author,
            isAvailable = true,
            lastModifiedTimestamp = newLastModifiedTimestamp,
            isDeleted = false,
            isRecent = isRecent,
            sourceFolderUri = sourceFolderUri,
            fileSize = fileSize,
            fileContentModifiedTimestamp = fileContentModifiedTimestamp,
            seriesName = seriesName,
            seriesIndex = seriesIndex,
            description = description
        )
        if (type in PDF_VIEWER_FILE_TYPES) {
            Timber.tag(PDF_RENAME_TRACE_TAG).i(
                "viewModel.addFileToRecent.pdf bookId=$bookId uri=$uri displayName=$displayName " +
                    "title=$title existingCustomName=${existingItem?.customName} " +
                    "existingTitle=${existingItem?.title} isNewBook=$isNewBook sourceFolderUri=$sourceFolderUri"
            )
        }
        bookStore.addRecentFile(newItem)
        if (isNewBook && sourceFolderUri == null) {
            if (batch != null) batch.add(bookId) else sftp?.added(listOf(bookId))
        }
        Timber.i("Added/Updated $displayName ($type) to recent files via repository.")

        if (_internalState.value.libraryState.searchInsideFiles) {
            val entry = GlobalSearchSession.Entry(
                bookId,
                "$fileSize:$fileContentModifiedTimestamp",
            )
            // Without this every open re-enqueues the same hash: the worker
            // runs only to discover the payload is already current.
            viewModelScope.launch(Dispatchers.IO) {
                if (globalSearchSession.isFresh(entry)) {
                    GlobalSearchLog.d { "import index skipped bookId=$bookId fresh" }
                    return@launch
                }
                GlobalSearchIndexer.enqueue(
                    appContext,
                    bookId,
                    uri.toString(),
                    type,
                    displayName,
                    entry.contentHash,
                )
            }
        }

    }

    fun setSortOrder(sortOrder: SortOrder) {
        _internalState.update { it.withSharedLibraryAction(SharedLibraryAction.SortChanged(sortOrder)) }
        prefs.edit { putString(KEY_SORT_ORDER, sortOrder.name) }
    }

    fun bannerMessageShown() {
        _internalState.update { it.copy(bannerMessage = null) }
        scheduleBannerAutoDismiss(null)
    }

    fun showBanner(message: String, isError: Boolean = false, isPersistent: Boolean = false) {
        val banner = BannerMessage(message, isError, isPersistent)
        _internalState.update { it.copy(bannerMessage = banner) }
        scheduleBannerAutoDismiss(banner)
    }

    private fun scheduleBannerAutoDismiss(banner: BannerMessage?) {
        if (_internalState.value.bannerMessage != banner) return
        bannerDismissJob?.cancel()
        bannerDismissJob = null
        val generation = ++bannerDismissGeneration
        if (banner == null || banner.isPersistent) return

        bannerDismissJob = viewModelScope.launch {
            delay(BANNER_AUTO_DISMISS_MILLIS)
            _internalState.update { state ->
                if (generation == bannerDismissGeneration && state.bannerMessage == banner) {
                    state.copy(bannerMessage = null)
                } else {
                    state
                }
            }
        }
    }

    fun errorMessageShown() {
        _internalState.update { it.copy(errorMessage = null) }
    }

    /**
     * Which library-id indexes a cache sweep has to build before it may delete anything.
     *
     * Both indexes cost O(library size) transient strings: one directory name per book and one
     * `hashCode()` string per book. The cache usually holds none of the entries tested against them,
     * so building them up front only allocates ahead of the reclaim - and on a nearly-full 256 MB heap
     * that is the allocation that dies (a Crashlytics report caught `Integer.toString` in the middle of
     * `sweepOrphanedCache`, before the sweep had freed a single file).
     */
    internal data class CacheSweepTargets(
        val needsActiveBookDirs: Boolean,
        val needsStreamHashes: Boolean,
    ) {
        /** Library row ids are only worth loading when at least one index is actually needed. */
        val needsLibraryIds: Boolean get() = needsActiveBookDirs || needsStreamHashes

        companion object {
            fun of(entryNames: Sequence<String>): CacheSweepTargets {
                var activeBookDirs = false
                var streamHashes = false
                for (name in entryNames) {
                    if (!activeBookDirs && ImportedFileCache.isActiveBookDir(name)) {
                        activeBookDirs = true
                    }
                    if (!streamHashes && name.startsWith(OPDS_STREAM_CACHE_PREFIX)) {
                        streamHashes = true
                    }
                    if (activeBookDirs && streamHashes) break
                }
                return CacheSweepTargets(activeBookDirs, streamHashes)
            }
        }
    }

    private fun sweepOrphanedCache() {
        viewModelScope.launch(Dispatchers.IO) {
            Timber.d("Running Cache Sweeper to clean up orphaned temporary files...")
            try {
                val cacheDir = appContext.cacheDir
                if (!cacheDir.exists()) return@launch

                val oneHourAgo = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(1)
                // Snapshot the entries once: what the cache holds decides whether the O(library)
                // indexes below are built at all.
                val cacheEntries = cacheDir.listFiles().orEmpty()
                val sweepTargets = CacheSweepTargets.of(cacheEntries.asSequence().map { it.name })
                val libraryIds = if (sweepTargets.needsLibraryIds) {
                    bookStore.getAllBookIdsForMaintenance()
                } else {
                    emptySet()
                }
                val validStreamHashes = if (sweepTargets.needsStreamHashes) {
                    libraryIds.mapTo(HashSet(libraryIds.size)) { it.hashCode().toString() }
                } else {
                    emptySet()
                }
                val validActiveBookCacheDirs = if (sweepTargets.needsActiveBookDirs) {
                    libraryIds.mapTo(HashSet(libraryIds.size)) {
                        ImportedFileCache.activeBookDirName(it)
                    }
                } else {
                    emptySet()
                }
                ImportedFileCache.deleteStaleTemporaryBookDirs(appContext, TimeUnit.HOURS.toMillis(1))
                AndroidShareArtifactManager.sweep(appContext).takeIf { it > 0 }?.let { deletedCount ->
                    Timber.d("Sweeper cleaned $deletedCount expired share artifacts")
                }
                // Cover saves delete exactly the file they replace, so this walk only collects
                // leftovers from failed writes or imports that never committed.
                bookArtifactStore.pruneCoverCache().takeIf { it > 0 }?.let { pruned ->
                    Timber.d("Sweeper pruned $pruned orphaned cover files")
                }

                cacheEntries.forEach { file ->
                    val name = file.name
                    if (name.startsWith("temp_") || name.startsWith("sync_bundle_")) {
                        if (file.lastModified() < oneHourAgo) {
                            val deleted = if (file.isDirectory) file.deleteRecursively() else file.delete()
                            if (deleted) Timber.d("Sweeper cleaned old temp file: $name")
                        }
                    } else if (ImportedFileCache.isActiveBookDir(name)) {
                        val legacyBookId = name.removePrefix("imported_file_")
                        if (name !in validActiveBookCacheDirs && legacyBookId !in libraryIds && file.lastModified() < oneHourAgo) {
                            val deleted = file.deleteRecursively()
                            if (deleted) Timber.d("Sweeper cleaned orphaned extracted cache: $name")
                        }
                    } else if (name.startsWith(OPDS_STREAM_CACHE_PREFIX)) {
                        val bookIdHash = name.removePrefix(OPDS_STREAM_CACHE_PREFIX)
                        if (bookIdHash !in validStreamHashes) {
                            val deleted = if (file.isDirectory) file.deleteRecursively() else file.delete()
                            if (deleted) Timber.d("Sweeper cleaned orphaned OPDS stream cache for hash: $bookIdHash")
                        }
                    }
                }
                val legacyExtractedDir = File(cacheDir, "extracted_epubs")
                if (legacyExtractedDir.exists()) {
                    val deleted = legacyExtractedDir.deleteRecursively()
                    if (deleted) Timber.d("Sweeper reclaimed storage by deleting legacy extracted_epubs directory")
                }
            } catch (e: Exception) {
                Timber.e(e, "Error during cache sweep: ${e.message}")
            }
        }
    }

    private fun getFileNameFromUri(uri: Uri, context: Context): String? {
        var fileName: String? = null
        if (uri.scheme == "content") {
            try {
                val cursor: Cursor? = context.contentResolver.query(uri, null, null, null, null)
                cursor?.use {
                    if (it.moveToFirst()) {
                        val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIndex != -1) {
                            fileName = it.getString(nameIndex)
                        }
                    }
                }
            } catch (e: SecurityException) {
                Timber.w(e, "Permission denied while resolving display name for URI: $uri")
            } catch (e: IllegalArgumentException) {
                Timber.w(e, "Provider rejected display-name query for URI: $uri")
            } catch (e: RuntimeException) {
                Timber.w(e, "Unexpected failure while resolving display name for URI: $uri")
            }
        }
        if (fileName == null) {
            fileName = uri.path
            val cut = fileName?.lastIndexOf('/')
            if (cut != -1) {
                fileName = fileName?.substring(cut!! + 1)
            }
        }
        return fileName ?: uri.lastPathSegment
    }

    fun onFilesSelected(uris: List<Uri>) {
        if (uris.isEmpty()) return

        if (uris.size == 1) {
            onFileSelected(uris.first(), isFromRecent = false)
            return
        }

        viewModelScope.launch {
            _internalState.update {
                it.copy(
                    bannerMessage = BannerMessage(
                        message = appContext.resources.getQuantityString(
                            R.plurals.banner_importing_books_count,
                            uris.size,
                            uris.size
                        ),
                        isPersistent = true
                    ),
                ).withClearedLibraryBookSelection()
            }

            val batch = mutableListOf<String>()
            var outcomeCounts = SharedImportOutcomeCounts()

            withContext(Dispatchers.IO) {
                for (externalUri in uris) {
                    val importResult = try {
                        prepareBookForImport(externalUri)
                    } catch (_: OriginalImportFailed) {
                        outcomeCounts = outcomeCounts.record(MobileImportOutcome.FAILED)
                        continue
                    }
                    if (importResult?.restoredBook != null) {
                        outcomeCounts = outcomeCounts.record(MobileImportOutcome.ADDED)
                        continue
                    }
                    if (importResult != null) {
                        val internalUri = importResult.internalUri
                        val bookId = importResult.bookId
                        val type = importResult.type
                        val displayName = getFileNameFromUri(externalUri, appContext) ?: "Unknown File"

                        addFileToRecent(
                            uri = internalUri,
                            type = type,
                            bookId = bookId,
                            customDisplayName = displayName,
                            isRecent = false,
                            sourceFolderUri = null,
                            batch = batch,
                            bundleResult = importResult.bundleResult
                        )
                        outcomeCounts = outcomeCounts.record(MobileImportOutcome.ADDED)
                    } else {
                        val hash = FileHasher.calculateSha256 {
                            appContext.contentResolver.openInputStream(externalUri)
                        }
                        if (hash != null && bookStore.getFileByBookId(hash) != null) {
                            outcomeCounts = outcomeCounts.record(MobileImportOutcome.DUPLICATE)
                        } else if (getFileTypeFromUri(externalUri, appContext) == null) {
                            outcomeCounts = outcomeCounts.record(MobileImportOutcome.UNSUPPORTED)
                        } else {
                            outcomeCounts = outcomeCounts.record(MobileImportOutcome.FAILED)
                        }
                    }
                }
            }

            sftp?.added(batch)
            _internalState.update {
                val feedback = SharedImportPlanner.feedbackForCounts(
                    counts = outcomeCounts,
                    importedMessage = appContext.resources.getQuantityString(
                        R.plurals.banner_books_imported_library_tab,
                        outcomeCounts.addedCount,
                        outcomeCounts.addedCount
                    ),
                    duplicateMessage = appContext.getString(R.string.banner_duplicate_files_already_in_library),
                    unsupportedMessage = appContext.getString(R.string.error_unsupported_file_type),
                    failedMessage = appContext.getString(R.string.error_import_file_failed)
                )
                it.copy(
                    bannerMessage = BannerMessage(
                        message = feedback.message,
                        isError = feedback.isError,
                        isPersistent = false
                    )
                )
            }

            Timber.tag("BulkImport").i(
                "Bulk import complete. ${outcomeCounts.addedCount} new files, " +
                    "${outcomeCounts.duplicateCount} duplicates, " +
                    "${outcomeCounts.unsupportedCount} unsupported, " +
                    "${outcomeCounts.failedCount} failed."
            )
        }
    }

    fun onFileSelected(
        uri: Uri,
        isFromRecent: Boolean = false,
        isExternalIntent: Boolean = false,
        isTemporaryExternalIntent: Boolean = false
    ) {
        if (isFromRecent) {
            if (uri.scheme != "opds-pse") Timber.i("Opening recent file: $uri")
            viewModelScope.launch {
                val item = bookStore.getFileByUri(uri.toString())
                if (item != null) {
                    openBook(uri, item.bookId, item.type, item.displayName)
                } else {
                    _internalState.update { it.copy(errorMessage = appContext.getString(R.string.error_recent_item_not_found)) }
                }
            }
        } else {
            Timber.i("Importing new file: $uri")
            importExternalFile(uri, isExternalIntent, isTemporaryExternalIntent)
        }
    }

    fun openTtsNotificationTarget(
        bookId: String,
        sourceCfi: String?,
        startOffset: Int?,
        chapterIndex: Int?,
        pageIndex: Int?
    ) {
        viewModelScope.launch {
            val item = bookStore.getFileByBookId(bookId)
            if (item == null) {
                _internalState.update {
                    it.copy(errorMessage = appContext.getString(R.string.error_recent_item_not_found))
                }
                return@launch
            }

            val uri = item.getUri()
            if (uri == null) {
                _internalState.update {
                    it.copy(errorMessage = appContext.getString(R.string.error_file_location_not_found))
                }
                return@launch
            }

            val initialLocator = chapterIndex?.let {
                Locator(
                    chapterIndex = it,
                    blockIndex = 0,
                    charOffset = startOffset ?: 0
                )
            }

            openBook(
                uri = uri,
                bookId = item.bookId,
                type = item.type,
                originalDisplayName = item.displayName,
                initialPageOverride = pageIndex,
                isInitialPageExplicit = pageIndex != null,
                initialLocatorOverride = initialLocator,
                initialCfiOverride = sourceCfi?.takeIf { it.isNotBlank() },
                preserveTtsOnOpen = true
            )
        }
    }

    /**
     * Notification taps for audiobook ("listen with TTS") sessions must open
     * the audiobook playback surface instead of the reader, without touching
     * the running TTS session.
     */
    fun openAudiobookTtsNotificationTarget(bookId: String) {
        viewModelScope.launch {
            val item = bookStore.getFileByBookId(bookId)
            if (item == null) {
                _internalState.update {
                    it.copy(errorMessage = appContext.getString(R.string.error_recent_item_not_found))
                }
                return@launch
            }
            _internalState.update {
                it.copy(pendingAudiobookTtsPlayerTarget = item)
            }
        }
    }

    fun dismissAudiobookTtsPlayerTarget(bookId: String) {
        _internalState.update { current ->
            if (current.pendingAudiobookTtsPlayerTarget?.bookId == bookId) {
                current.copy(pendingAudiobookTtsPlayerTarget = null)
            } else {
                current
            }
        }
    }

    private fun importExternalFile(
        externalUri: Uri,
        isExternalIntent: Boolean = false,
        isTemporaryExternalIntent: Boolean = false
    ) {
        if (isTemporaryExternalIntent) {
            openTemporaryExternalFile(externalUri)
            return
        }

        _internalState.update {
            it.copy(
                isLoading = true,
                errorMessage = null,
            ).withClearedLibraryBookSelection()
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val importResult = prepareBookForImport(externalUri)

                importResult?.restoredBook?.let { restored ->
                    onRecentFileClicked(restored)
                    _internalState.update { it.copy(isLoading = false) }
                    return@launch
                }
                if (importResult != null) {
                    val internalUri = importResult.internalUri
                    val bookId = importResult.bookId
                    val type = importResult.type
                    if (isExternalIntent) {
                        trackExternalOpenForClose(
                            bookId = bookId,
                            importedCopyUriString = internalUri.toString(),
                            isTemporaryExternalIntent = isTemporaryExternalIntent
                        )
                    }
                    val displayName = getFileNameFromUri(externalUri, appContext) ?: "Unknown File"
                    openBook(
                        internalUri, bookId = bookId, type = type,
                        originalDisplayName = displayName, bundleResult = importResult.bundleResult
                    )
                } else {
                    val hash = FileHasher.calculateSha256 {
                        appContext.contentResolver.openInputStream(externalUri)
                    }
                    if (hash != null) {
                        val existingItem = bookStore.getFileByBookId(hash)
                        if (existingItem != null) {
                            Timber.i("Re-selected an existing book. Opening it.")
                            if (isTemporaryExternalIntent) {
                                trackExternalOpenForClose(
                                    bookId = existingItem.bookId,
                                    importedCopyUriString = null,
                                    isTemporaryExternalIntent = true
                                )
                            }
                            onRecentFileClicked(existingItem)
                            _internalState.update { it.copy(isLoading = false) }
                            return@launch
                        }
                    }
                    val messageRes = if (getFileTypeFromUri(externalUri, appContext) == null) {
                        R.string.error_unsupported_file_type
                    } else {
                        R.string.error_import_file_failed
                    }
                    _internalState.update {
                        it.copy(isLoading = false, errorMessage = appContext.getString(messageRes))
                    }
                }
            } catch (_: OriginalImportFailed) {
                _internalState.update {
                    it.copy(isLoading = false, errorMessage = appContext.getString(R.string.error_restore_missing_original))
                }
            } catch (e: SecurityException) {
                Timber.e(e, "Permission denied while importing URI: $externalUri")
                _internalState.update {
                    it.copy(isLoading = false, errorMessage = appContext.getString(R.string.error_import_file_failed))
                }
            } catch (e: IllegalArgumentException) {
                Timber.e(e, "Provider rejected URI import for: $externalUri")
                _internalState.update {
                    it.copy(isLoading = false, errorMessage = appContext.getString(R.string.error_import_file_failed))
                }
            } catch (e: RuntimeException) {
                Timber.e(e, "Unexpected import failure for URI: $externalUri")
                _internalState.update {
                    it.copy(isLoading = false, errorMessage = appContext.getString(R.string.error_import_file_failed))
                }
            }
        }
    }

    private fun openTemporaryExternalFile(externalUri: Uri) {
        _internalState.update {
            it.copy(
                isLoading = true,
                isTemporaryExternalOpen = true,
                errorMessage = null,
            ).withClearedLibraryBookSelection()
        }
        viewModelScope.launch(Dispatchers.IO) {
            val type = getFileTypeFromUri(externalUri, appContext)
            if (type == null) {
                _internalState.update {
                    it.copy(
                        isLoading = false,
                        isTemporaryExternalOpen = false,
                        errorMessage = appContext.getString(R.string.error_unsupported_file_type)
                    )
                }
                return@launch
            }

            val displayName = getFileNameFromUri(externalUri, appContext) ?: "Temporary File"
            val bookId = "temporary-${UUID.randomUUID()}"
            trackExternalOpenForClose(
                bookId = bookId,
                importedCopyUriString = null,
                isTemporaryExternalIntent = true
            )
            openBook(
                uri = externalUri,
                bookId = bookId,
                type = type,
                originalDisplayName = displayName,
                persistToLibrary = false
            )
        }
    }

    internal suspend fun saveHighlights(bookId: String, highlightsJson: String) {
        // Never attribute a highlight save to whichever book happens to be
        // selected when the write runs: the caller knows the book the
        // highlights belong to. The URI fallback only serves callers that
        // could not supply a book id at all.
        val stableBookId = bookId.trim()
        val targetBookId = stableBookId.takeIf { it.isNotBlank() }
            ?: _internalState.value.let { state ->
                (state.selectedPdfUri ?: state.selectedEpubUri)?.toString()
                    ?.let { uri -> bookStore.getFileByUri(uri)?.bookId }
            }
        if (targetBookId == null) {
            Timber.w("saveHighlights: no book identity for write; dropping")
            return
        }
        val existing = bookStore.getFileByBookId(targetBookId)
        if (annotationJsonEquivalentForNoop(existing?.highlightsJson, highlightsJson)) {
            logCloudSyncTrace {
                "android.reader.highlights_save_noop book=$targetBookId highlights=${highlightsJson.cloudSyncAnnotationSummary()}"
            }
            return
        }
        logCloudSyncTrace {
            "android.reader.highlights_save book=$targetBookId highlights=${highlightsJson.cloudSyncAnnotationSummary()}"
        }
        bookStore.updateHighlights(targetBookId, highlightsJson)
        readerMetadata.schedule(targetBookId, reason = "highlights")
    }

    private val _reflowWorkInfo = MutableStateFlow<WorkInfo?>(null)
    val reflowWorkInfo: StateFlow<WorkInfo?> = _reflowWorkInfo.asStateFlow()

    fun switchToFileSeamlessly(item: RecentFileItem, syncPosition: Int?) {
        viewModelScope.launch {
            Timber.tag("FileSwitch")
                .d("Starting seamless switch to ${item.bookId}, position: $syncPosition")

            // Callers hand us summary-projected items, which never carry
            // bookmarks/highlights; pull the full row so the seamlessly
            // opened reader starts with its saved state.
            val effectiveItem = runCatching {
                bookStore.getFileByBookId(item.bookId)
            }.getOrNull() ?: item

            val stateUpdateDeferred = CompletableDeferred<Boolean>()
            pendingSwitchDeferred = stateUpdateDeferred

            _internalState.update { it.copy(isLoading = true, errorMessage = null) }

            val uri = effectiveItem.getUri() ?: run {
                _internalState.update {
                    it.copy(
                        isLoading = false, errorMessage = appContext.getString(R.string.error_file_location_not_found)
                    )
                }
                stateUpdateDeferred.complete(false)
                pendingSwitchDeferred = null
                return@launch
            }

            val type = effectiveItem.type
            val bookId = effectiveItem.bookId

            if (type in PDF_VIEWER_FILE_TYPES) {
                val layout = pageLayoutRepository.getLayoutOrNull(bookId)
                val page = io.github.fpqc.doxa.pdf.displayPageForText(layout, syncPosition, effectiveItem.lastPage)
                persistReaderSession(bookId, type)
                _internalState.update { state ->
                    markReaderSessionReady(
                        startReaderSession(state, bookId, type),
                        bookId,
                    ).copy(
                        selectedEpubUri = null,
                        selectedEpubBook = null,
                        selectedPdfUri = uri,
                        initialPageInBook = page,
                        initialPageInBookIsExplicit = true,
                        isOpeningFromTtsNotification = false,
                        initialBookmarksJson = effectiveItem.bookmarksJson,
                    )
                }

                delay(50)

                addFileToRecent(
                    uri,
                    type,
                    bookId,
                    customDisplayName = effectiveItem.displayName,
                    isRecent = true,
                    sourceFolderUri = null
                )

                Timber.tag("FileSwitch").d("PDF state updated, emitting navigation event")
                _navigationEvent.send(NavigationEvent("pdf_viewer", bookId, uri.toString()))
                stateUpdateDeferred.complete(true)

            } else if (type in EPUB_READER_FILE_TYPES) {
                persistReaderSession(bookId, type)
                try {
                    val epubBook = restoreEpubReaderBook(type, bookId, effectiveItem.displayName, uri)
                    _internalState.update { state ->
                        markReaderSessionReady(
                            startReaderSession(state, bookId, type),
                            bookId,
                        ).copy(
                            selectedPdfUri = null,
                            selectedEpubUri = uri,
                            selectedEpubBook = epubBook,
                            initialLocator = Locator(0, 0, 0),
                            initialPageInBook = syncPosition, initialPageInBookIsExplicit = true,
                            initialCfi = null,
                            initialBookmarksJson = effectiveItem.bookmarksJson,
                            initialHighlightsJson = effectiveItem.highlightsJson,
                        )
                    }

                    delay(50)

                    addFileToRecent(
                        uri,
                        type,
                        bookId,
                        epubBook,
                        effectiveItem.displayName,
                        isRecent = true,
                        sourceFolderUri = null
                    )

                    Timber.tag("FileSwitch").d("EPUB state updated, emitting navigation event")
                    _navigationEvent.send(NavigationEvent("epub_reader", bookId, uri.toString()))
                    stateUpdateDeferred.complete(true)
                } catch (e: Exception) {
                    Timber.e(e, "Failed to switch seamlessly to $type book: $bookId")
                    _internalState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = appContext.getString(R.string.error_load_file, e.message),
                            readerSession = it.readerSession.reduce(AppReaderSessionAction.SeamlessSwitchFailed)
                        )
                    }
                    stateUpdateDeferred.complete(false)
                }
            } else {
                _internalState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = appContext.getString(R.string.error_unsupported_file_type),
                        readerSession = it.readerSession.reduce(AppReaderSessionAction.SeamlessSwitchFailed)
                    )
                }
                stateUpdateDeferred.complete(false)
            }
        }
    }

    fun generateAndImportReflowFile(
        pdfBookId: String,
        pdfUri: Uri,
        originalTitle: String,
        autoOpenPage: Int? = null
    ) {
        Timber.tag("PdfToMdPerf")
            .d("generateAndImportReflowFile START | pdfBookId=$pdfBookId | pdfUri=$pdfUri")
        val reflowBookId = "${pdfBookId}_reflow"

        viewModelScope.launch {
            val existing = bookStore.getFileByBookId(reflowBookId)
            if (existing != null) {
                if (autoOpenPage != null) {
                    switchToFileSeamlessly(existing, autoOpenPage)
                } else {
                    onRecentFileClicked(existing)
                }
                return@launch
            }

            val inputData =
                androidx.work.Data.Builder().putString(ReflowWorker.KEY_BOOK_ID, pdfBookId)
                    .putString(ReflowWorker.KEY_PDF_URI, pdfUri.toString())
                    .putString(ReflowWorker.KEY_ORIGINAL_TITLE, originalTitle).build()

            val request = OneTimeWorkRequestBuilder<ReflowWorker>().setInputData(inputData)
                .addTag(ReflowWorker.WORK_NAME).addTag("book_$pdfBookId")
                // Retry timing only; reflow is local compute, no constraints.
                .setBackoffCriteria(
                    androidx.work.BackoffPolicy.EXPONENTIAL,
                    30L,
                    TimeUnit.SECONDS
                )
                .build()

            val enqueued = SafeWorkManager.enqueueUniqueWork(
                appContext,
                "reflow_$pdfBookId", ExistingWorkPolicy.KEEP, request
            )
            if (!enqueued) {
                showBanner(appContext.getString(R.string.error_text_view_generation_failed), true)
                return@launch
            }
            val workInfoFlow = SafeWorkManager.getWorkInfoByIdFlow(appContext, request.id)
            if (workInfoFlow == null) {
                showBanner(appContext.getString(R.string.error_text_view_generation_failed), true)
                return@launch
            }

            val finalWorkInfo = CompletableDeferred<WorkInfo>()

            launch {
                workInfoFlow.filterNotNull().first { workInfo ->
                    _reflowWorkInfo.value = workInfo
                    if (workInfo.state.isFinished) {
                        finalWorkInfo.complete(workInfo)
                        SafeWorkManager.pruneWork(appContext)
                    }
                    workInfo.state.isFinished
                }
            }

            if (autoOpenPage != null) {
                launch {
                    importMutex.withLock {
                        val finalInfo = finalWorkInfo.await()

                        if (finalInfo.state == WorkInfo.State.SUCCEEDED) {
                            var retries = 0
                            var newItem = bookStore.getFileByBookId(reflowBookId)
                            while (newItem == null && retries < 10) {
                                delay(200)
                                newItem = bookStore.getFileByBookId(reflowBookId)
                                retries++
                            }
                            if (newItem != null) {
                                switchToFileSeamlessly(newItem, autoOpenPage)
                            } else {
                                showBanner(appContext.getString(R.string.error_load_generated_text_view), true)
                            }
                        } else {
                            showBanner(appContext.getString(R.string.error_text_view_generation_failed), true)
                        }
                    }
                }
            }
        }
    }

    protected open suspend fun cleanupBookDataLocally(bookId: String) {
        pdfTextRepository.clearBookText(bookId)
        clearImportedFileCache(bookId)
        bookCacheDao.deleteEntireBookCache(bookId)
        GlobalSearchIndexer.cancel(appContext, bookId)
        globalSearchSession.remove(bookId)
    }

    private suspend fun clearImportedFileCache(bookId: String) {
        try {
            ImportedFileCache.clearBookCache(appContext, bookId)
            Timber.tag("FileCleanup").d("Deleted imported cache for $bookId")
        } catch (e: Exception) {
            Timber.e(e, "Failed to clear imported file cache for $bookId")
        }
    }

    private fun epubSourceFingerprint(uri: Uri): String? {
        return try {
            if (uri.scheme == "file") {
                val path = uri.path ?: return null
                val file = File(path)
                if (!file.isFile) return null
                "${file.length()}:${file.lastModified()}"
            } else {
                val document = DocumentFile.fromSingleUri(appContext, uri) ?: return null
                val length = document.length()
                val modified = document.lastModified()
                if (length <= 0L && modified <= 0L) null else "$length:$modified"
            }
        } catch (e: Exception) {
            Timber.w(e, "Failed to compute EPUB source fingerprint for $uri")
            null
        }
    }

    private fun openBook(
        uri: Uri,
        bookId: String,
        type: FileType,
        originalDisplayName: String? = null,
        suppressNavigation: Boolean = false,
        bundleResult: CalibreBundleResult? = null,
        initialPageOverride: Int? = null,
        isInitialPageExplicit: Boolean = false,
        initialLocatorOverride: Locator? = null,
        initialCfiOverride: String? = null,
        preserveTtsOnOpen: Boolean = false,
        persistToLibrary: Boolean = true,
        librarySearchDeepLink: SharedLibrarySearchDeepLink? = null
    ) {
        // A startup snapshot can still contain the pre-upgrade URL. Resolve it
        // before passing the URI to reader state, diagnostics or recent-file writes.
        if (uri.scheme == "opds-pse" && uri.isHierarchical && uri.getQueryParameter("url") != null) {
            prepareStream({ vault, dao -> vault.upgrade(dao, bookId, uri) }) { secured ->
                openBook(secured, bookId, type, originalDisplayName, suppressNavigation, bundleResult,
                    initialPageOverride, isInitialPageExplicit, initialLocatorOverride, initialCfiOverride,
                    preserveTtsOnOpen, persistToLibrary, librarySearchDeepLink)
            }
            return
        }
        val openBookStartTime = System.currentTimeMillis()
        ReaderPerfLog.d("FileOpen start bookId=$bookId type=$type")
        Timber.tag("FileOpenPerf")
            .d("[$bookId] openBook START | type=$type | displayName=$originalDisplayName")
        if (type in PDF_VIEWER_FILE_TYPES) {
            Timber.tag(PDF_RENAME_TRACE_TAG).i(
                "viewModel.openBook.start bookId=$bookId type=$type uri=$uri " +
                    "originalDisplayName=$originalDisplayName selectedBookId=${_internalState.value.selectedBookId} " +
                    "usePdfFileName=${_internalState.value.usePdfFileNameAsDisplayName}"
            )
        }

        val projectedState = uiState.value
        val availableBookIds = projectedState.rawLibraryFiles.mapTo(mutableSetOf()) { it.bookId }
        val currentTabState = reconcileTabState(_internalState.value, availableBookIds)
        // Every reader opens its own tab set. Reflow views (`<bookId>_reflow`) are derived from a
        // PDF and reopened from it, so they never own a tab.
        val tabKind = type.readerTabKind()
        if (
            currentTabState.isTabsEnabled &&
            tabKind != null &&
            !bookId.isDerivedReflowBookId()
        ) {
            if (!canOpenMobileTab(currentTabState.tabState.openBookIdsFor(tabKind), bookId)) {
                viewModelScope.launch(Dispatchers.Main) {
                    showBanner(
                        "Maximum of $MAX_OPEN_TABS_PER_KIND tabs allowed. Please close a tab first.",
                        isError = true,
                    )
                }
                return
            }
            val tabState = openBookTab(
                current = currentTabState,
                availableBookIds = availableBookIds,
                kind = tabKind,
                bookId = bookId
            )
            applyTabState(tabState.tabState)
        }

        if (uri.scheme != "opds-pse") {
            try {
                if (uri.scheme == "file") {
                    uri.path?.let {
                        val file = File(it)
                        val size = file.length()
                        val name = file.name
                        Timber.tag("FileOpenPerf").d("[$bookId] File details | name=$name | size=${size} bytes | sizeMB=${size / (1024.0 * 1024)}")
                    }
                } else {
                    val cursor = appContext.contentResolver.query(uri, null, null, null, null)
                    cursor?.use {
                        if (it.moveToFirst()) {
                            val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
                            val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val size = if (sizeIndex != -1) it.getLong(sizeIndex) else -1L
                            val name = if (nameIndex != -1) it.getString(nameIndex) else "unknown"
                            Timber.tag("FileOpenPerf")
                                .d("[$bookId] File details | name=$name | size=${size} bytes | sizeMB=${size / (1024.0 * 1024)}")
                        }
                    }
                }
            } catch (e: Exception) {
                Timber.tag("FileOpenPerf").e(e, "[$bookId] Failed to get file details")
            }
        }

        viewModelScope.launch {
            _internalState.update { state ->
                startReaderSession(state, bookId, type).copy(
                    selectedPdfUri = null,
                    selectedEpubUri = null,
                    selectedEpubBook = null,
                    initialLocator = initialLocatorOverride,
                    initialCfi = initialCfiOverride,
                    initialPageInBook = initialPageOverride,
                    initialPageInBookIsExplicit = isInitialPageExplicit,
                    isOpeningFromTtsNotification = preserveTtsOnOpen,
                    librarySearchDeepLink = librarySearchDeepLink
                )
            }

            if (type in PDF_VIEWER_FILE_TYPES) {
                viewModelScope.launch {
                    val recentItem = bookStore.getFileByBookId(bookId)
                    Timber.tag(PDF_RENAME_TRACE_TAG).i(
                        "viewModel.openBook.pdfBranch bookId=$bookId uri=$uri " +
                            "dbDisplayName=${recentItem?.displayName} dbTitle=${recentItem?.title} " +
                            "dbCustomName=${recentItem?.customName} dbType=${recentItem?.type} " +
                            "initialPage=${initialPageOverride ?: recentItem?.lastPage} persistToLibrary=$persistToLibrary"
                    )

                    Timber.tag("FileOpenPerf")
                        .d("[$bookId] Branch: PDF | elapsed=${System.currentTimeMillis() - openBookStartTime}ms")
                    _internalState.update { state ->
                        markReaderSessionReady(state, bookId).copy(
                            selectedPdfUri = uri,
                            initialPageInBook = initialPageOverride ?: recentItem?.lastPage,
                            initialPageInBookIsExplicit = isInitialPageExplicit,
                            isOpeningFromTtsNotification = preserveTtsOnOpen,
                            initialBookmarksJson = recentItem?.bookmarksJson,
                        )
                    }
                    ReaderPerfLog.d("FileOpen ready bookId=$bookId type=$type elapsed=${System.currentTimeMillis() - openBookStartTime}ms")
                    if (persistToLibrary) {
                        persistReaderSession(bookId, type)
                        addFileToRecent(
                            uri,
                            type,
                            bookId,
                            customDisplayName = originalDisplayName,
                            isRecent = true,
                            sourceFolderUri = null,
                            bundleResult = bundleResult
                        )
                    }

                    if (!suppressNavigation) {
                        Timber.tag("FileSwitch").d("PDF state updated, emitting navigation event")
                        _navigationEvent.send(NavigationEvent("pdf_viewer", bookId, uri.toString()))
                    } else {
                        Timber.tag("FileSwitch").d("PDF state updated, suppressing navigation event for smooth transition")
                    }
                }
            } else if (type in EPUB_READER_FILE_TYPES) {
                viewModelScope.launch {
                    val recentItem = bookStore.getFileForReading(bookId)
                    Timber.tag("FileOpenPerf")
                        .d("[$bookId] Branch: ${type.name} | elapsed=${System.currentTimeMillis() - openBookStartTime}ms")
                    val fromSpeech = io.github.fpqc.doxa.tts.TaskRemovalResume.take(appContext, recentItem)
                    val resume = (fromSpeech ?: SourceResume.read(recentItem)).takeIf { initialLocatorOverride == null }
                    val locator = initialLocatorOverride ?: resume?.locator
                    val cfi = initialCfiOverride ?: resume?.cfi
                    logCloudSyncTrace {
                        "android.reader.open_epub_position book=$bookId " +
                            "overrideLocator=$initialLocatorOverride overrideCfi=${initialCfiOverride.cloudSyncPreview()} " +
                            (recentItem?.cloudSyncTraceSummary("recent") ?: "recent=null") +
                            " chosenLocator=$locator chosenCfi=${cfi.cloudSyncPreview()}"
                    }

                    _internalState.update {
                        it.copy(
                            selectedEpubUri = uri,
                            initialLocator = locator,
                            initialCfi = cfi,
                            initialBookmarksJson = recentItem?.bookmarksJson,
                            initialHighlightsJson = recentItem?.highlightsJson,
                        )
                    }
                    ReaderPerfLog.d("FileOpen ready bookId=$bookId type=$type elapsed=${System.currentTimeMillis() - openBookStartTime}ms")
                    if (persistToLibrary) {
                        persistReaderSession(bookId, type)
                    }

                    if (!suppressNavigation) {
                        Timber.tag("FileSwitch").d("EPUB state updated, emitting navigation event")
                        _navigationEvent.send(NavigationEvent("epub_reader", bookId, uri.toString()))
                    }

                    when (type) {
                        FileType.EPUB -> {
                            loadEpub(uri, bookId, customDisplayName = originalDisplayName, bundleResult = bundleResult, persistToLibrary = persistToLibrary)
                        }

                        FileType.MOBI -> {
                            loadMobi(uri, bookId, customDisplayName = originalDisplayName, bundleResult = bundleResult, persistToLibrary = persistToLibrary)
                        }

                        FileType.FB2 -> {
                            loadFb2(uri, bookId, customDisplayName = originalDisplayName, bundleResult = bundleResult, persistToLibrary = persistToLibrary)
                        }
                        FileType.ODT, FileType.FODT -> {
                            loadOdt(uri, bookId, type == FileType.FODT, customDisplayName = originalDisplayName, bundleResult = bundleResult, persistToLibrary = persistToLibrary)
                        }
                        else -> {
                            loadSingleFile(
                                uri, bookId, type, customDisplayName = originalDisplayName, bundleResult = bundleResult, persistToLibrary = persistToLibrary
                            )
                        }
                    }
                }
            } else {
                _internalState.update { state ->
                    markReaderSessionFailed(
                        state,
                        bookId,
                        appContext.getString(R.string.error_unsupported_file_type),
                        closeReader = true,
                    ).copy(
                        selectedPdfUri = null,
                        selectedEpubUri = null,
                        selectedEpubBook = null,
                        initialPageInBookIsExplicit = false,
                        isOpeningFromTtsNotification = false
                    )
                }
            }
        }
    }

    private fun loadFb2(
        uri: Uri,
        bookId: String,
        customDisplayName: String? = null,
        bundleResult: CalibreBundleResult? = null,
        persistToLibrary: Boolean = true
    ) {
        val loadStart = System.currentTimeMillis()
        Timber.tag("FileOpenPerf").d("[$bookId] loadFb2 START")
        viewModelScope.launch {
            if (!_internalState.value.isLoading) {
                _internalState.update { it.copy(isLoading = true, errorMessage = null) }
            }
            Timber.d("Starting FB2 parsing for URI: $uri")
            try {
                val fb2Book = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri).use { inputStream ->
                        if (inputStream == null) throw Exception("Could not open input stream")
                        fb2Parser.createFb2Book(
                            inputStream = inputStream,
                            bookId = bookId,
                            originalBookNameHint = customDisplayName ?: getFileNameFromUri(uri, appContext) ?: "unknown.fb2"
                        )
                    }
                }
                Timber.i("FB2 parsing successful. Title: ${fb2Book.title}")
                Timber.tag("FileOpenPerf").d("[$bookId] loadFb2 completed | chapters=${fb2Book.chapters.size} | elapsed=${System.currentTimeMillis() - loadStart}ms")

                if (persistToLibrary) {
                    addFileToRecent(
                        uri, FileType.FB2, bookId, fb2Book, customDisplayName, isRecent = true, sourceFolderUri = null, bundleResult = bundleResult
                    )
                }

                _internalState.update { state ->
                    markReaderSessionReady(state, bookId).copy(selectedEpubBook = fb2Book)
                }
            } catch (e: Exception) {
                Timber.e(e, "Error parsing FB2 for URI: $uri")
                _internalState.update {
                    markReaderSessionFailed(
                        it, bookId, appContext.getString(R.string.error_load_fb2, e.message)
                    )
                }
            }
        }
    }

    private fun loadOdt(
        uri: Uri,
        bookId: String,
        isFlat: Boolean,
        customDisplayName: String? = null,
        bundleResult: CalibreBundleResult? = null,
        persistToLibrary: Boolean = true
    ) {
        val loadStart = System.currentTimeMillis()
        Timber.tag("FileOpenPerf").d("[$bookId] loadOdt START | isFlat=$isFlat")
        viewModelScope.launch {
            if (!_internalState.value.isLoading) {
                _internalState.update { it.copy(isLoading = true, errorMessage = null) }
            }
            Timber.d("Starting ODT parsing for URI: $uri")
            try {
                val odtBook = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri).use { inputStream ->
                        if (inputStream == null) throw Exception("Could not open input stream")
                        odtParser.createOdtBook(
                            inputStream = inputStream,
                            bookId = bookId,
                            originalBookNameHint = customDisplayName ?: getFileNameFromUri(uri, appContext) ?: if (isFlat) "unknown.fodt" else "unknown.odt",
                            isFlat = isFlat
                        ).forNativeReading()
                    }
                }
                Timber.i("ODT parsing successful. Title: ${odtBook.title}")
                Timber.tag("FileOpenPerf").d("[$bookId] loadOdt completed | chapters=${odtBook.chapters.size} | elapsed=${System.currentTimeMillis() - loadStart}ms")

                if (persistToLibrary) {
                    addFileToRecent(
                        uri, if (isFlat) FileType.FODT else FileType.ODT, bookId, odtBook, customDisplayName, isRecent = true, sourceFolderUri = null, bundleResult = bundleResult
                    )
                }

                _internalState.update { state ->
                    markReaderSessionReady(state, bookId).copy(selectedEpubBook = odtBook)
                }
            } catch (e: Exception) {
                Timber.e(e, "Error parsing ODT for URI: $uri")
                _internalState.update {
                    markReaderSessionFailed(
                        it, bookId, appContext.getString(R.string.error_load_file, e.message)
                    )
                }
            }
        }
    }

    private fun loadSingleFile(
        uri: Uri,
        bookId: String,
        type: FileType,
        customDisplayName: String? = null,
        bundleResult: CalibreBundleResult? = null,
        persistToLibrary: Boolean = true
    ) {
        val loadStart = System.currentTimeMillis()
        Timber.tag("FileOpenPerf").d("[$bookId] loadSingleFile START | type=$type")
        viewModelScope.launch {
            if (type !in EPUB_READER_FILE_TYPES) {
                _internalState.update {
                    markReaderSessionFailed(
                        it, bookId, appContext.getString(R.string.error_unsupported_file_type)
                    )
                }
                return@launch
            }
            if (!_internalState.value.isLoading) {
                _internalState.update { it.copy(isLoading = true, errorMessage = null) }
            }
            Timber.d("Starting Single File import ($type) for URI: $uri")
            try {
                val epubBook = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri).use { inputStream ->
                        if (inputStream == null) {
                            throw Exception("Could not open input stream for URI")
                        }
                        singleFileImporter.importSingleFile(
                            inputStream,
                            type,
                            originalBookNameHint = customDisplayName ?: getFileNameFromUri(
                                uri, appContext
                            ) ?: "unknown_doc",
                            bookId = bookId
                        ).forNativeReading()
                    }
                }

                Timber.tag("FileOpenPerf")
                    .d("[$bookId] loadSingleFile: importSingleFile completed | chapters=${epubBook.chapters.size} | elapsed=${System.currentTimeMillis() - loadStart}ms")
                Timber.i("Import successful ($type). Title: ${epubBook.title}")
                if (persistToLibrary) {
                    addFileToRecent(
                        uri,
                        type,
                        bookId,
                        epubBook,
                        customDisplayName,
                        isRecent = true,
                        sourceFolderUri = null,
                        bundleResult = bundleResult
                    )
                }

                _internalState.update { state ->
                    markReaderSessionReady(state, bookId).copy(selectedEpubBook = epubBook)
                }
                Timber.tag("FileOpenPerf")
                    .d("[$bookId] loadSingleFile COMPLETE | totalElapsed=${System.currentTimeMillis() - loadStart}ms")
            } catch (e: Exception) {
                Timber.e(e, "Error parsing file ($type) for URI: $uri")
                _internalState.update {
                    markReaderSessionFailed(
                        it, bookId, appContext.getString(R.string.error_load_file, e.message)
                    )
                }
            }
        }
    }

    fun setRenderMode(newMode: RenderMode) {
        _internalState.update { it.copy(renderMode = newMode) }
        prefs.edit { putString(KEY_RENDER_MODE, newMode.name) }
    }

    private fun getFileTypeFromUri(uri: Uri, context: Context): FileType? {
        val mimeType = try {
            context.contentResolver.getType(uri)
        } catch (e: SecurityException) {
            Timber.w(e, "Permission denied while resolving MIME type for URI: $uri")
            null
        } catch (e: IllegalArgumentException) {
            Timber.w(e, "Provider rejected MIME type lookup for URI: $uri")
            null
        } catch (e: RuntimeException) {
            Timber.w(e, "Unexpected failure while resolving MIME type for URI: $uri")
            null
        }
        val fileName = getFileNameFromUri(uri, context)

        Timber.d("Determining type for: $uri | Mime: $mimeType | Name: $fileName")

        return resolveFileTypeFromMetadata(fileName, mimeType)
    }

    private fun loadMobi(
        uri: Uri,
        bookId: String,
        customDisplayName: String? = null,
        bundleResult: CalibreBundleResult? = null,
        persistToLibrary: Boolean = true
    ) {
        viewModelScope.launch {
            if (!_internalState.value.isLoading) {
                _internalState.update { it.copy(isLoading = true, errorMessage = null) }
            }
            Timber.d("Starting MOBI parsing for URI: $uri")
            try {
                val mobiAsEpubBook = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri).use { inputStream ->
                        if (inputStream == null) {
                            throw Exception("Could not open input stream for URI")
                        }
                        mobiParser.createMobiBook(
                            inputStream = inputStream,
                            bookId = bookId,
                            originalBookNameHint = customDisplayName ?: getFileNameFromUri(uri, appContext) ?: "unknown.mobi"
                        )
                    }
                }

                if (mobiAsEpubBook != null) {
                    Timber.i("MOBI parsing successful. Title: ${mobiAsEpubBook.title}")
                    if (persistToLibrary) {
                        addFileToRecent(
                            uri,
                            FileType.MOBI,
                            bookId,
                            mobiAsEpubBook,
                            customDisplayName,
                            isRecent = true,
                            sourceFolderUri = null,
                            bundleResult = bundleResult
                        )
                    }
                    _internalState.update {
                        markReaderSessionReady(it, bookId)
                            .copy(selectedEpubBook = mobiAsEpubBook)
                    }
                } else {
                    throw Exception(
                        if (MobiParser.isNativeParserAvailable) {
                            "MobiParser returned null. The file might be DRM-protected or invalid."
                        } else {
                            MobiParser.nativeParserUnavailableMessage()
                        }
                    )
                }
            } catch (e: Exception) {
                Timber.e(e, "Error parsing MOBI for URI: $uri")
                _internalState.update {
                    markReaderSessionFailed(
                        it, bookId, appContext.getString(R.string.error_load_mobi, e.message)
                    )
                }
            }
        }
    }

    private fun loadEpub(
        uri: Uri,
        bookId: String,
        customDisplayName: String? = null,
        bundleResult: CalibreBundleResult? = null,
        persistToLibrary: Boolean = true
    ) {
        val loadStart = System.currentTimeMillis()
        Timber.tag("FileOpenPerf").d("[$bookId] loadEpub START")
        viewModelScope.launch {
            if (!_internalState.value.isLoading) {
                _internalState.update { it.copy(isLoading = true, errorMessage = null) }
            }
            Timber.d("Starting EPUB parsing for URI: $uri")
            try {
                val epubBook = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri).use { inputStream ->
                        if (inputStream == null) {
                            throw Exception("Could not open input stream for URI")
                        }
                        epubParser.createEpubBook(
                            inputStream = inputStream,
                            bookId = bookId,
                            originalBookNameHint = customDisplayName ?: getFileNameFromUri(uri, appContext) ?: "unknown.epub",
                            sourceFingerprint = epubSourceFingerprint(uri)
                        )
                    }
                }
                Timber.i("EPUB parsing successful. Title: ${epubBook.title}")
                Timber.tag("FileOpenPerf")
                    .d("[$bookId] loadEpub: createEpubBook completed | chapters=${epubBook.chapters.size} | elapsed=${System.currentTimeMillis() - loadStart}ms")

                if (persistToLibrary) {
                    addFileToRecent(
                        uri,
                        FileType.EPUB,
                        bookId,
                        epubBook,
                        customDisplayName,
                        isRecent = true,
                        sourceFolderUri = null,
                        bundleResult = bundleResult
                    )
                }

                _internalState.update { state ->
                    markReaderSessionReady(state, bookId).copy(selectedEpubBook = epubBook)
                }
                Timber.tag("FileOpenPerf")
                    .d("[$bookId] loadEpub COMPLETE | totalElapsed=${System.currentTimeMillis() - loadStart}ms")
            } catch (e: Exception) {
                Timber.e(e, "Error parsing EPUB for URI: $uri")
                _internalState.update {
                    markReaderSessionFailed(
                        it, bookId, appContext.getString(R.string.error_load_epub, e.message)
                    )
                }
            }
        }
    }

    internal fun saveEpubReadingPosition(
        uri: Uri, locator: Locator, positionCfi: String?, progress: Float,
        toStoredPosition: suspend (Locator) -> Locator = { it },
        captured: CapturedPosition? = null
    ) = positions.saveEpubReadingPosition(uri, locator, positionCfi, progress, toStoredPosition, captured)

    fun saveBookmarks(bookId: String, bookmarksJson: String, documentUri: Uri? = null) {
        bookmarkPersistence.save(bookId, bookmarksJson, documentUri, wipeProtection = true)
    }

    /**
     * Explicit user-edit path (toggle, rename, delete, page-remap). Bypasses the
     * stale-snapshot wipe protection: the user just authored this value, so even
     * an empty payload (delete-all) must persist. Autosave callbacks keep using
     * [saveBookmarks], which is wipe-protected.
     */
    fun saveBookmarksUserEdit(bookId: String, bookmarksJson: String, documentUri: Uri? = null) {
        bookmarkPersistence.save(bookId, bookmarksJson, documentUri, wipeProtection = false)
    }

    suspend fun savePdfReadingPosition(bookId: String, uri: Uri, page: Int, totalPages: Int, progressPercentage: Float) =
        positions.savePdfReadingPosition(bookId, uri, page, totalPages, progressPercentage)

    fun exportLogsToFile(activityContext: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                Timber.d("Generating logcat dump for debugging...")
                val process = Runtime.getRuntime().exec("logcat -d -v threadtime -t 5000")
                val logText = process.inputStream.bufferedReader().use { reader ->
                    reader.readText()
                }
                val artifact = AndroidShareArtifactManager.create(
                    context = appContext,
                    requestedFileName = "debug_logs_${System.currentTimeMillis()}.txt",
                    write = { output ->
                    output.write(logText.toByteArray())
                    },
                )
                val intent = AndroidShareArtifactManager.buildShareIntent(
                    artifact = artifact,
                    mimeType = "text/plain",
                    title = "App Debug Logs",
                )

                val chooser = Intent.createChooser(intent, "Export Debug Logs")
                if (activityContext !is android.app.Activity) {
                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }

                withContext(Dispatchers.Main) {
                    activityContext.startActivity(chooser)
                }
            } catch (e: Exception) {
                Timber.e(e, "Failed to export logs")
                withContext(Dispatchers.Main) {
                    showBanner("Failed to export logs", isError = true)
                }
            }
        }
    }

    fun refreshLibrary() {
        if (_internalState.value.syncedFolders.none { it.localSyncEnabled && !it.isCloudPlaceholder }) {
            _internalState.update { it.copy(isRefreshing = false) }
            return
        }
        _internalState.update { it.copy(isRefreshing = true) }
        syncFolderMetadata(showFeedback = true)
    }

    fun clearBookCache() {
        viewModelScope.launch {
            bookCacheDao.clearAllCache()
            SafeWorkManager.cancelAllWorkByTag(getApplication(), BookProcessingWorker.WORK_TAG)
            Timber.i("Book cache has been cleared and all processing workers cancelled.")
        }
    }

    fun onRecentFileClicked(item: RecentFileItem) {
        ReaderPerfLog.d("FileOpen click bookId=${item.bookId} name=${item.displayName}")
        if (item.type in PDF_VIEWER_FILE_TYPES && !item.isOpdsStream()) {
            Timber.tag(PDF_RENAME_TRACE_TAG).i(
                "viewModel.recentClick bookId=${item.bookId} type=${item.type} uri=${item.uriString} " +
                    "displayName=${item.displayName} title=${item.title} customName=${item.customName} " +
                    "isAvailable=${item.isAvailable} sourceFolderUri=${item.sourceFolderUri} " +
                    "usePdfFileName=${_internalState.value.usePdfFileNameAsDisplayName}"
            )
        }
        val currentSelection = _internalState.value.contextualActionItems
        if (currentSelection.isEmpty() && sftp?.downloadOnOpen(item) == true) return
        if (currentSelection.isEmpty()) sftp?.client?.opened(item.bookId)
        if (currentSelection.isNotEmpty()) {
            Timber.d("Toggling selection for: ${item.displayName}")
            _internalState.update { it.withSharedLibraryAction(SharedLibraryAction.BookSelectionToggled(item.bookId)) }
            Timber.d("New selection size: ${_internalState.value.contextualActionItems.size}")
        } else {
            if (item.sourceFolderUri != null && item.uriString != null) {
                viewModelScope.launch {
                    val location = withContext(Dispatchers.IO) {
                        resolveFolderBookLocation(item)
                    }

                    if (location.uri == null && location.canConfirmMissing) {
                        Timber.tag("FolderSync")
                            .i("LazyCleanup: File ${item.displayName} missing. Removing.")
                        bookStore.deleteFilePermanently(listOf(item.bookId))
                        showBanner(appContext.getString(R.string.banner_file_deleted_from_folder))
                        return@launch
                    }
                    if (location.uri == null) {
                        Timber.tag(CLOUD_FOLDER_SYNC_LOG_TAG)
                            .w("event=book_open_blocked reason=unverified_folder_uri")
                        _internalState.update {
                            it.copy(errorMessage = appContext.getString(R.string.error_file_location_not_found))
                        }
                        return@launch
                    }

                    Timber.d("Recent file clicked (opening): ${item.displayName}")
                    if (item.isAvailable) {
                        openBook(location.uri, item.bookId, item.type, item.displayName)
                    } else {
                        _internalState.update { it.copy(errorMessage = appContext.getString(R.string.error_file_location_not_found)) }
                    }
                }
                return
            }

            Timber.d("Recent file clicked (opening): ${item.displayName}")
            if (item.isAvailable) {
                item.getUri()?.let { uri ->
                    openBook(uri, item.bookId, item.type, item.displayName)
                } ?: run {
                    _internalState.update { it.copy(errorMessage = appContext.getString(R.string.error_file_location_not_found)) }
                    return
                }
            } else {
                _internalState.update { it.copy(errorMessage = appContext.getString(R.string.error_file_location_not_found)) }
            }
        }
    }

    /**
     * Library inside-files hit tap: opens the book at the hit's location
     * with the library query pre-loaded in the reader's own search UI, and
     * seeds jump history with the saved position so Back returns to it.
     * Header/cover taps keep [onRecentFileClicked] (resume position).
     */
    fun openLibrarySearchHit(item: RecentFileItem, hit: SharedGlobalSearchHit, query: String) {
        if (_internalState.value.contextualActionItems.isNotEmpty()) {
            _internalState.update { it.withSharedLibraryAction(SharedLibraryAction.BookSelectionToggled(item.bookId)) }
            return
        }
        viewModelScope.launch {
            if (item.sourceFolderUri != null && item.uriString != null) {
                val location = withContext(Dispatchers.IO) {
                    resolveFolderBookLocation(item)
                }
                if (location.uri == null) {
                    _internalState.update {
                        it.copy(errorMessage = appContext.getString(R.string.error_file_location_not_found))
                    }
                    return@launch
                }
                if (item.isAvailable) {
                    openLibrarySearchHitAtUri(location.uri, item, hit, query)
                } else {
                    _internalState.update { it.copy(errorMessage = appContext.getString(R.string.error_file_location_not_found)) }
                }
                return@launch
            }
            if (item.isAvailable) {
                item.getUri()?.let { uri ->
                    openLibrarySearchHitAtUri(uri, item, hit, query)
                } ?: run {
                    _internalState.update { it.copy(errorMessage = appContext.getString(R.string.error_file_location_not_found)) }
                    return@launch
                }
            } else {
                _internalState.update { it.copy(errorMessage = appContext.getString(R.string.error_file_location_not_found)) }
            }
        }
    }

    private suspend fun openLibrarySearchHitAtUri(
        uri: Uri,
        item: RecentFileItem,
        hit: SharedGlobalSearchHit,
        query: String,
    ) {
        val recent = withContext(Dispatchers.IO) { bookStore.getFileForReading(item.bookId) }
        if (item.type in PDF_VIEWER_FILE_TYPES) {
            // PPTX indexes slides on the chapter axis; PDF pages follow slide order.
            val targetPage = libraryHitPdfTargetPage(hit, recent?.lastPage)
            openBook(
                uri,
                item.bookId,
                item.type,
                item.displayName,
                initialPageOverride = targetPage,
                isInitialPageExplicit = targetPage != null,
                librarySearchDeepLink = SharedLibrarySearchDeepLink(
                    bookId = item.bookId,
                    query = query,
                    hit = hit,
                    pdfOriginPage = recent?.lastPage,
                ),
            )
        } else if (item.type in EPUB_READER_FILE_TYPES) {
            val chapter = libraryHitEpubTargetChapter(hit, SourceResume.read(recent)?.locator?.chapterIndex)
            openBook(
                uri,
                item.bookId,
                item.type,
                item.displayName,
                initialLocatorOverride = Locator(
                    chapterIndex = chapter,
                    blockIndex = (hit.locator.blockIndex ?: 0).coerceAtLeast(0),
                    charOffset = (hit.locator.charOffset ?: 0).coerceAtLeast(0),
                ),
                initialCfiOverride = hit.locator.cfi,
                librarySearchDeepLink = SharedLibrarySearchDeepLink(
                    bookId = item.bookId,
                    query = query,
                    hit = hit,
                    epubOrigin = libraryHitEpubOrigin(recent),
                ),
            )
        } else {
            onRecentFileClicked(item)
        }
    }

    /** One-shot consume after the reader seeds history + starts its search. */
    fun consumeLibrarySearchDeepLink() {
        _internalState.update { it.copy(librarySearchDeepLink = null) }
    }

    /**
     * Resolve a folder-backed book without asking DocumentFile to interpret a
     * `file://` URI. App-private cloud roots are account-scoped and must stay
     * beneath the registered cloud-folder directory; SAF roots retain the
     * provider existence check used by older builds.
     */
    private fun resolveFolderBookLocation(item: RecentFileItem): FolderBookLocation {
        val sourceFolderUriString = item.sourceFolderUri ?: return FolderBookLocation(null, false)
        val fileUriString = item.uriString ?: return FolderBookLocation(null, true)
        val sourceFolderUri = runCatching { sourceFolderUriString.toUri() }.getOrNull()
            ?: return FolderBookLocation(null, true)

        if (sourceFolderUri.scheme.equals("file", ignoreCase = true)) {
            // An old private root cannot be verified. Keep the row and refuse arbitrary paths.
            return FolderBookLocation(null, false)
        }

        val fileUri = runCatching { fileUriString.toUri() }.getOrNull()
            ?: return FolderBookLocation(null, true)
        val document = runCatching { DocumentFile.fromSingleUri(appContext, fileUri) }
            .getOrNull()
        return when {
            document?.exists() == true && document.isFile -> FolderBookLocation(fileUri, true)
            document?.exists() == true -> FolderBookLocation(null, false)
            else -> FolderBookLocation(null, true)
        }
    }

    /**
     * Fallback row for URI-keyed reader writes when the raw reader URI does
     * not string-match Room's stored uriString. Older builds stored app-managed
     * cloud-folder files under a differently-encoded file URI for the same
     * path; comparing canonical paths keeps position saves attached to the
     * right book instead of silently no-opping.
     */
    private suspend fun selectedBookRowForManagedFile(uri: Uri): RecentFileItem? {
        if (!uri.scheme.equals("file", ignoreCase = true)) return null
        val selectedBookId = _internalState.value.selectedBookId ?: return null
        val candidate = bookStore.getFileByBookId(selectedBookId) ?: return null
        val candidateUri = candidate.uriString?.toUri() ?: return null
        if (!candidateUri.scheme.equals("file", ignoreCase = true)) return null
        val readerPath = runCatching { File(uri.path!!).canonicalPath }.getOrNull() ?: return null
        val storedPath = runCatching { File(candidateUri.path!!).canonicalPath }.getOrNull() ?: return null
        return candidate.takeIf { readerPath == storedPath }
    }

    fun onRecentItemLongPress(item: RecentFileItem) {
        val currentSelection = _internalState.value.contextualActionItems
        Timber.d(
            "Long press on: ${item.displayName}. Current selection size: ${currentSelection.size}"
        )
        if (currentSelection.none { it.bookId == item.bookId }) {
            _internalState.update { it.withSharedLibraryAction(SharedLibraryAction.BookSelectionToggled(item.bookId)) }
        }
        Timber.d("New selection size: ${_internalState.value.contextualActionItems.size}")
    }

    fun selectAllRecentFiles() {
        val projectedState = uiState.value
        val currentVisible = projectedState.recentFiles.filter { it.isRecent }
        _internalState.update { state ->
            replaceBookSelectionWithVisibleBooks(
                current = state,
                projectedState = projectedState,
                visibleBooks = currentVisible
            )
        }
    }

    fun selectAllLibraryFiles(visible: List<RecentFileItem>? = null) {
        val projectedState = uiState.value
        val currentVisible = visible ?: projectedState.allRecentFiles
        _internalState.update { state ->
            replaceBookSelectionWithVisibleBooks(
                current = state,
                projectedState = projectedState,
                visibleBooks = currentVisible
            )
        }
    }

    fun clearContextualAction() {
        Timber.d("Clearing contextual action mode.")
        if (_internalState.value.contextualActionItems.isNotEmpty()) {
            _internalState.update { it.withSharedLibraryAction(SharedLibraryAction.SelectionCleared) }
        }
    }

    fun showCreateShelfDialog() {
        _internalState.update {
            it.copy(shelfState = it.shelfState.reduce(AppShelfAction.CreateDialogShown()))
        }
    }

    fun showCreateShelfDialogForSelectedBooks(bookIds: Set<String>) {
        val sanitizedBookIds = SharedLibraryEditor.cleanBookIds(bookIds)
        _internalState.update {
            it.copy(shelfState = it.shelfState.reduce(AppShelfAction.CreateDialogShown(sanitizedBookIds)))
        }
    }

    fun handleExternalFilePrompt(bookId: String, keep: Boolean, dontAskAgain: Boolean) {
        if (dontAskAgain) {
            val newBehavior = if (keep) "KEEP" else "DELETE"
            setExternalFileBehavior(newBehavior)
        }
        if (keep) {
            clearPendingExternalFileRemovals(setOf(bookId))
        } else {
            deletePendingExternalFileRemoval(bookId, null)
        }
        _internalState.update { it.copy(showExternalFileSavePromptFor = null) }
    }
    fun setExternalFileBehavior(behavior: String) {
        prefs.edit { putString(KEY_EXTERNAL_FILE_BEHAVIOR, behavior) }
        _internalState.update { it.copy(externalFileBehavior = behavior) }
    }

    fun setStartupBehavior(behavior: MobileStartupBehavior) {
        prefs.edit { putString(KEY_STARTUP_BEHAVIOR, behavior.persistedValue) }
        _internalState.update { it.copy(startupBehavior = behavior) }
    }

    fun dismissCreateShelfDialog() {
        _internalState.update {
            it.copy(shelfState = it.shelfState.reduce(AppShelfAction.CreateDialogDismissed))
        }
    }

    fun createShelf(name: String) {
        val selectedBookIds = SharedLibraryEditor.cleanBookIds(_internalState.value.createShelfSelectedBookIds)
        viewModelScope.launch {
            val shelfId = libraryMutationController.createShelf(name, selectedBookIds) ?: return@launch
            if (selectedBookIds.isNotEmpty()) {
                _internalState.update { it.withClearedLibraryBookSelection() }
            }
            dismissCreateShelfDialog()
        }
    }

    /**
     * Library Beta is the only main destination, so the persisted page index no longer
     * selects anything. It is still written so older installs migrating through this
     * release land on Library Beta rather than on a retired Home or Library screen.
     */
    fun setMainScreenPage(page: Int) {
        val sanitizedPage = page.coerceIn(0, 2)
        if (_internalState.value.mainScreenStartPage == sanitizedPage) return
        _internalState.update {
            it.copy(
                mainScreenStartPage = sanitizedPage,
            ).withClearedLibraryBookSelection()
        }
        persistLibraryLandingState()
    }

    fun setLibraryScreenPage(page: Int) {
        val maxLibraryPage = if (BuildConfig.IS_OFFLINE) 2 else 3
        val sanitizedPage = page.coerceIn(0, maxLibraryPage)
        if (_internalState.value.libraryScreenStartPage == sanitizedPage) return
        _internalState.update {
            it.copy(
                libraryState = it.libraryState.reduce(
                    SharedLibraryAction.LibraryPageChanged(sanitizedPage),
                ),
            )
        }
        persistLibraryLandingState()
    }

    fun setUnifiedLibrarySection(section: Int) {
        val sanitizedSection = section.coerceIn(0, io.github.fpqc.doxa.shared.ui.MobileUnifiedLibrarySection.MAX_PERSISTED_VALUE)
        if (_internalState.value.unifiedLibrarySection == sanitizedSection) return
        _internalState.update { it.copy(unifiedLibrarySection = sanitizedSection) }
        persistLibraryLandingState()
    }

    fun setLibraryLayout(layout: LibraryLayout) {
        if (_internalState.value.libraryLayout == layout) return
        _internalState.update { it.copy(libraryLayout = layout) }
        persistLibraryLandingState()
    }

    fun setUnifiedShelfListView(useListView: Boolean) {
        if (_internalState.value.unifiedShelfListView == useListView) return
        _internalState.update { it.copy(unifiedShelfListView = useListView) }
        persistLibraryLandingState()
    }

    private fun globalSearchEntries(books: List<RecentFileItem>): List<GlobalSearchSession.Entry> =
        books.map { GlobalSearchSession.Entry(it.bookId, "${it.fileSize}:${it.fileContentModifiedTimestamp}") }

    /**
     * Library "search inside files" toggle. Enabling persists the choice and
     * bulk-indexes the library in the background (per-book work, REPLACE);
     * disabling clears content matches immediately and stops new work.
     */
    fun setSearchInsideFiles(enabled: Boolean) {
        val previous = _internalState.value.libraryState.searchInsideFiles
        if (previous == enabled) {
            GlobalSearchLog.d { "setSearchInsideFiles ignored: already $enabled" }
            return
        }
        _internalState.update {
            it.copy(
                libraryState = it.libraryState.copy(
                    searchInsideFiles = enabled,
                    contentSearchResults = emptyList(),
                ),
            )
        }
        prefs.edit { putBoolean(KEY_SEARCH_INSIDE_FILES, enabled) }
        GlobalSearchLog.d { "toggle on=$enabled (was $previous) bulkIndex=$enabled" }
        // Force the reconcile collector to re-scan: books imported while the
        // toggle was off have no payload, and without this they stay invisible
        // until the next library change.
        globalSearchLibrarySignature = null
        if (!enabled) return
        reconcileGlobalSearchIndex()
    }

    /**
     * Indexes every searchable book that has no fresh payload. Runs on
     * toggle-on and whenever the library changes, so books that existed
     * before "search inside files" was enabled (or imported while it was off)
     * are backfilled instead of silently returning no matches.
     *
     * Guarded by [globalSearchLibrarySignature]: a no-op while the set of
     * (bookId, hash) pairs is unchanged, which keeps progress writes in Room
     * from re-enqueueing work on every emission.
     */
    private fun reconcileGlobalSearchIndex(force: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!_internalState.value.libraryState.searchInsideFiles) return@launch
            // Read the store, not uiState: uiState.value only carries the
            // library while a UI node is subscribed, and the startup collector
            // runs before that is guaranteed.
            val items = bookStore.getRecentFilesFlow().first().filter {
                SharedGlobalSearchPolicy.isContentSearchable(it.type)
            }
            val signature = items
                .map { "${it.bookId}:${it.fileSize}:${it.fileContentModifiedTimestamp}" }
                .sorted()
                .joinToString("\n")
            if (!force && signature == globalSearchLibrarySignature) return@launch
            globalSearchLibrarySignature = signature
            val booksById = items.associateBy { it.bookId }
            val entries = globalSearchEntries(items)
            val missing = globalSearchSession.syncLibrary(entries)
            GlobalSearchLog.d { "reconcile books=${entries.size} missing=${missing.size}" }
            val requests = missing.mapNotNull { entry ->
                booksById[entry.bookId]?.let { item ->
                    GlobalSearchIndexRequest(
                        bookId = item.bookId,
                        uriString = item.uriString,
                        type = item.type,
                        displayName = item.displayName,
                        contentHash = entry.contentHash,
                    )
                }
            }
            GlobalSearchIndexer.enqueueBatch(appContext, requests)
        }
    }

    /**
     * Runs the in-memory content index for [query] (already debounced by the
     * caller) and publishes the matching books with their snippet hits. Stale
     * runs are dropped by [globalSearchQueryGeneration].
     */
    fun searchLibraryContent(query: String) {
        val generation = globalSearchQueryGeneration.incrementAndGet()
        GlobalSearchLog.d { "searchLibraryContent gen=$generation raw='$query'" }
        viewModelScope.launch(Dispatchers.IO) {
            val trimmed = query.trim()
            val enabled = _internalState.value.libraryState.searchInsideFiles
            val results: List<SharedGlobalSearchBookResult> = if (!enabled || trimmed.isBlank()) {
                GlobalSearchLog.d {
                    "searchLibraryContent gen=$generation skipped enabled=$enabled blank=${trimmed.isBlank()}"
                }
                emptyList()
            } else {
                // uiState, not _internalState: the DB projection is what fills
                // rawLibraryFiles, and _internalState never carries the library.
                globalSearchSession.query(
                    globalSearchEntries(uiState.value.rawLibraryFiles),
                    trimmed,
                )
            }
            if (globalSearchQueryGeneration.get() != generation) {
                GlobalSearchLog.d {
                    "searchLibraryContent gen=$generation stale (current=${globalSearchQueryGeneration.get()}) dropping"
                }
                return@launch
            }
            _internalState.update {
                it.copy(libraryState = it.libraryState.copy(contentSearchResults = results))
            }
            GlobalSearchLog.d {
                "searchLibraryContent gen=$generation published books=${results.size} " +
                    "hits=${results.sumOf { it.hits.size }}"
            }
        }
    }

    /**
     * Opens a shelf. Library Beta owns its own shelf navigation state, so this no longer
     * forces the retired Library page index.
     */
    fun navigateToShelf(id: String) {
        _internalState.update {
            it.copy(
                shelfState = it.shelfState.reduce(AppShelfAction.ShelfOpened(id)),
            )
        }
        persistLibraryLandingState()
    }

    fun showRenameShelfDialog(shelfId: String) {
        _internalState.update {
            it.copy(shelfState = it.shelfState.reduce(AppShelfAction.RenameDialogChanged(shelfId)))
        }
    }

    fun dismissRenameShelfDialog() {
        _internalState.update {
            it.copy(shelfState = it.shelfState.reduce(AppShelfAction.RenameDialogChanged(null)))
        }
    }

    fun showDeleteShelfDialog(shelfId: String) {
        _internalState.update {
            it.copy(shelfState = it.shelfState.reduce(AppShelfAction.DeleteDialogChanged(shelfId)))
        }
    }

    fun dismissDeleteShelfDialog() {
        _internalState.update {
            it.copy(shelfState = it.shelfState.reduce(AppShelfAction.DeleteDialogChanged(null)))
        }
    }

    fun renameShelf(shelfId: String, newName: String) {
        val cleanName = SharedLibraryEditor.cleanShelfName(newName)
        if (!SharedLibraryEditor.canMutateShelf(shelfId) || cleanName == null) {
            dismissRenameShelfDialog()
            return
        }
        viewModelScope.launch {
            libraryMutationController.renameShelf(shelfId, cleanName)
            _internalState.update {
                it.copy(shelfState = it.shelfState.reduce(AppShelfAction.ShelfRenameCompleted(shelfId)))
            }
            persistLibraryLandingState()
            dismissRenameShelfDialog()
        }
    }

    fun deleteShelf(shelfId: String) {
        if (!SharedLibraryEditor.canMutateShelf(shelfId)) {
            dismissDeleteShelfDialog()
            return
        }
        viewModelScope.launch {
            _internalState.update {
                it.copy(shelfState = it.shelfState.reduce(AppShelfAction.ShelfDeleted))
            }
            persistLibraryLandingState()
            libraryMutationController.deleteShelf(shelfId)
        }
    }

    fun unselectShelf() {
        _internalState.update {
            it.copy(shelfState = it.shelfState.reduce(AppShelfAction.ShelfClosed))
        }
        persistLibraryLandingState()
    }

    fun navigateBackFromShelf() {
        val currentShelf = uiState.value.shelves.find { it.id == _internalState.value.viewingShelfId }
        val parentShelfId = currentShelf?.takeIf { it.type == ShelfType.FOLDER }?.parentShelfId
        if (parentShelfId != null) {
            _internalState.update {
                it.copy(shelfState = it.shelfState.reduce(AppShelfAction.ParentShelfOpened(parentShelfId)))
            }
            persistLibraryLandingState()
        } else {
            unselectShelf()
        }
    }

    fun removeContextualItemsFromShelf() {
        val shelfId = _internalState.value.viewingShelfId
        if (!SharedLibraryEditor.canMutateShelf(shelfId)) {
            clearContextualAction()
            return
        }
        val targetShelfId = shelfId ?: return

        val bookIdsToRemove = SharedLibraryEditor.cleanBookIds(_internalState.value.contextualActionItems.map { it.bookId })
        if (bookIdsToRemove.isEmpty()) {
            clearContextualAction()
            return
        }

        viewModelScope.launch {
            libraryMutationController.removeBooksFromShelf(targetShelfId, bookIdsToRemove)
            clearContextualAction()
        }
    }

    fun onShelfClick(shelf: Shelf) {
        if (_internalState.value.contextualActionShelfIds.isNotEmpty()) {
            toggleShelfSelection(shelf)
        } else {
            navigateToShelf(shelf.id)
        }
    }

    private fun toggleShelfSelection(shelf: Shelf) {
        if (shelf.type != ShelfType.MANUAL) return

        _internalState.update { it.withSharedLibraryAction(SharedLibraryAction.ShelfSelectionToggled(shelf.id)) }
    }

    fun onShelfLongPress(shelf: Shelf) {
        if (shelf.type != ShelfType.MANUAL || shelf.id == "unshelved") return
        val currentSelection = _internalState.value.contextualActionShelfIds
        if (shelf.id !in currentSelection) {
            _internalState.update { it.withSharedLibraryAction(SharedLibraryAction.ShelfSelectionToggled(shelf.id)) }
        }
    }

    fun clearShelfContextualAction() {
        if (_internalState.value.contextualActionShelfIds.isNotEmpty()) {
            _internalState.update { it.withSharedLibraryAction(SharedLibraryAction.ShelfSelectionCleared) }
        }
    }

    fun deleteSelectedShelves() {
        val shelvesToDelete = _internalState.value.contextualActionShelfIds
            .filterTo(mutableSetOf()) { SharedLibraryEditor.canMutateShelf(it) }
        if (shelvesToDelete.isEmpty()) {
            clearShelfContextualAction()
            return
        }

        viewModelScope.launch {
            libraryMutationController.deleteShelves(shelvesToDelete)
            clearShelfContextualAction()
        }
    }

    fun showAddBooksToShelf() {
        _internalState.update {
            it.copy(
                shelfState = it.shelfState.reduce(
                    AppShelfAction.AddBooksStarted(AddBooksSource.UNSHELVED),
                ),
            )
        }
        persistLibraryLandingState()
    }

    fun dismissAddBooksToShelf() {
        _internalState.update {
            it.copy(shelfState = it.shelfState.reduce(AppShelfAction.AddBooksDismissed))
        }
        persistLibraryLandingState()
    }

    fun addBooksToShelf(shelfId: String) {
        val bookIdsToAdd = SharedLibraryEditor.cleanBookIds(_internalState.value.booksSelectedForAdding)
        if (!SharedLibraryEditor.canMutateShelf(shelfId) || bookIdsToAdd.isEmpty()) {
            dismissAddBooksToShelf()
            return
        }
        viewModelScope.launch {
            libraryMutationController.addBooksToShelves(bookIdsToAdd, setOf(shelfId))
            _internalState.update {
                it.copy(shelfState = it.shelfState.reduce(AppShelfAction.AddBooksCompleted))
            }
            persistLibraryLandingState()
        }
    }

    fun setAddBooksSource(source: AddBooksSource) {
        _internalState.update {
            it.copy(shelfState = it.shelfState.reduce(AppShelfAction.AddBooksSourceChanged(source)))
        }
        prefs.edit { putString(KEY_ADD_BOOKS_SOURCE, source.name) }
    }

    private fun persistLibraryLandingState() {
        val state = _internalState.value
        val resolvedUiState = uiState.value
        prefs.edit {
            putInt(KEY_MAIN_SCREEN_START_PAGE, state.mainScreenStartPage)
            putInt(KEY_LIBRARY_SCREEN_START_PAGE, state.libraryScreenStartPage)
            putInt(KEY_UNIFIED_LIBRARY_SECTION, state.unifiedLibrarySection)
            putString(KEY_LIBRARY_LAYOUT, state.libraryLayout.name)
            putBoolean(KEY_UNIFIED_LIBRARY_SHELF_LIST_VIEW, state.unifiedShelfListView)
            putBoolean(KEY_SEARCH_INSIDE_FILES, state.libraryState.searchInsideFiles)
            putString(KEY_LAST_VIEWING_SHELF_ID, resolvedUiState.viewingShelfId)
            putBoolean(KEY_LAST_ADDING_BOOKS_TO_SHELF, resolvedUiState.isAddingBooksToShelf)
        }
    }

    fun toggleBookSelectionForAdding(bookId: String) {
        _internalState.update { state ->
            state.copy(shelfState = state.shelfState.reduce(AppShelfAction.BookForAddingToggled(bookId)))
        }
    }

    fun deleteContextualItemsPermanently() {
        val requestState = _internalState.value
        val itemsToRemove = requestState.contextualActionItems
        if (itemsToRemove.isNotEmpty()) {
            _internalState.update { it.withClearedLibraryBookSelection() }

            viewModelScope.launch {
                val (folderBooks, managedBooks) = itemsToRemove.partition { it.sourceFolderUri != null }
                withContext(Dispatchers.IO) {
                    if (folderBooks.isNotEmpty()) {
                        Timber.d("Processing ${folderBooks.size} folder books for deletion.")

                        val idsToDeleteLocally = mutableListOf<String>()

                        folderBooks.forEach { item ->
                            idsToDeleteLocally.add(item.bookId)
                            cleanupBookDataLocally(item.bookId)

                            clearImportedFileCache(item.bookId)

                            if (item.uriString != null) {
                                try {
                                    val fileUri = item.uriString.toUri()
                                    val fileDoc = DocumentFile.fromSingleUri(appContext, fileUri)
                                    if (fileDoc != null && fileDoc.exists()) {
                                        if (fileDoc.delete()) {
                                            Timber.i("Physically deleted folder file: ${item.displayName}")
                                        } else {
                                            Timber.e("Failed to delete folder file via SAF: ${item.displayName}")
                                        }
                                    }
                                } catch (e: Exception) {
                                    Timber.e(e, "Error deleting physical file for ${item.bookId}")
                                }
                            }

                            if (item.sourceFolderUri != null) {
                                try {
                                    val rootUri = item.sourceFolderUri.toUri()
                                    val rootDoc = DocumentFile.fromTreeUri(appContext, rootUri)

                                    if (rootDoc != null) {
                                        val hiddenMeta = rootDoc.findFile(".${item.bookId}.json")
                                        val legacyVisibleMeta = rootDoc.findFile("${item.bookId}.json")

                                        hiddenMeta?.delete()
                                        legacyVisibleMeta?.delete()

                                        Timber.tag("FolderSync")
                                            .d("Deleted metadata for ${item.bookId} from root.")
                                    }
                                } catch (e: Exception) {
                                    Timber.e(e, "Error deleting metadata file for ${item.bookId}")
                                }
                            }
                        }

                        bookStore.deleteFilePermanently(idsToDeleteLocally)
                    }

                    if (managedBooks.isNotEmpty()) {
                        bookStore.deleteFilePermanently(managedBooks.map { it.bookId })
                        managedBooks.forEach { cleanupBookDataLocally(it.bookId) }
                    }
                }

                val count = itemsToRemove.size
                _internalState.update {
                    it.copy(bannerMessage = BannerMessage(appContext.resources.getQuantityString(
                        R.plurals.banner_books_removed_library, count, count
                    )))
                }
            }
        } else {
            Timber.w("Attempted to remove contextual items, but none were selected.")
        }
    }

    /** Library Beta's Folders section is index 2, so this only needs to switch sections. */
    fun navigateToFolderSync() {
        setUnifiedLibrarySection(
            io.github.fpqc.doxa.shared.ui.MobileUnifiedLibrarySection.FOLDERS.persistedValue
        )
    }

    override fun onCleared() {
        super.onCleared()
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        comics.close()

        if (ttsControllerDelegate.isInitialized()) ttsController.release()
        if (nowListeningHostDelegate.isInitialized()) nowListeningHost.release()

        Timber.d("ViewModel instance cleared (onCleared).")
    }

    suspend fun checkAndMigrateLegacyBookId(legacyId: String, newId: String) =
        withContext(Dispatchers.IO) {
            if (legacyId == newId) return@withContext
            Timber.tag("FolderAnnotationSync")
                .d("Checking migration from legacyId=$legacyId to newId=$newId")
            Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).i(
                "vm.migrate.check legacyId=$legacyId newId=$newId"
            )

            try {
                fun safeMigrate(legacyFile: File?, newFile: File?, tag: String) {
                    if (legacyFile != null && legacyFile.exists()) {
                        if (newFile != null) {
                            if (newFile.exists()) {
                                val legacyTs = legacyFile.lastModified()
                                val newTs = newFile.lastModified()

                                if (newTs > legacyTs) {
                                    Timber.tag("FolderAnnotationSync")
                                        .i("Skipping migration for $tag: Destination ($newId) is newer than Legacy ($legacyId). Deleting legacy.")
                                    legacyFile.delete()
                                    return
                                } else {
                                    newFile.delete()
                                }
                            }

                            if (legacyFile.renameTo(newFile)) {
                                Timber.tag("FolderAnnotationSync").i("Migrated $tag successfully.")
                            } else {
                                Timber.tag("FolderAnnotationSync").w("Failed to rename $tag file.")
                            }
                        } else {
                            Timber.tag("FolderAnnotationSync")
                                .w("Destination file for $tag is null. Skipping.")
                        }
                    }
                }

                fun layoutBlankScore(file: File?): Pair<Int, Int> {
                    if (file == null || !file.exists()) return 0 to 0
                    return try {
                        val array = JSONArray(file.readText())
                        var blankCount = 0
                        var manualBlankCount = 0
                        for (i in 0 until array.length()) {
                            val page = array.optJSONObject(i) ?: continue
                            if (page.optString("type") == "blank") {
                                blankCount++
                                if (page.optBoolean("manual", false)) manualBlankCount++
                            }
                        }
                        manualBlankCount to blankCount
                    } catch (e: Exception) {
                        Timber.tag("FolderAnnotationSync").w(e, "Unable to score layout for migration: ${file.name}")
                        0 to 0
                    }
                }

                fun safeMigrateLayout(legacyFile: File?, newFile: File?) {
                    Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).i(
                        "vm.migrate.layout.start legacyId=$legacyId newId=$newId " +
                            "legacyPath=${legacyFile?.absolutePath} legacyExists=${legacyFile?.exists()} " +
                            "legacyBytes=${legacyFile?.takeIf { it.exists() }?.length() ?: 0L} " +
                            "legacyMtime=${legacyFile?.takeIf { it.exists() }?.lastModified() ?: 0L} " +
                            "newPath=${newFile?.absolutePath} newExists=${newFile?.exists()} " +
                            "newBytes=${newFile?.takeIf { it.exists() }?.length() ?: 0L} " +
                            "newMtime=${newFile?.takeIf { it.exists() }?.lastModified() ?: 0L}"
                    )
                    if (legacyFile == null || !legacyFile.exists()) {
                        Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).i(
                            "vm.migrate.layout.noLegacy legacyId=$legacyId newId=$newId"
                        )
                        return
                    }
                    if (newFile == null) {
                        Timber.tag("FolderAnnotationSync")
                            .w("Destination file for layout is null. Skipping.")
                        Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).w(
                            "vm.migrate.layout.noDestination legacyId=$legacyId newId=$newId"
                        )
                        return
                    }

                    if (newFile.exists()) {
                        val legacyTs = legacyFile.lastModified()
                        val newTs = newFile.lastModified()
                        val legacyScore = layoutBlankScore(legacyFile)
                        val newScore = layoutBlankScore(newFile)
                        Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).i(
                            "vm.migrate.layout.compare legacyId=$legacyId newId=$newId " +
                                "legacyScore=$legacyScore legacyTs=$legacyTs newScore=$newScore newTs=$newTs"
                        )
                        val shouldKeepExisting =
                            newScore.first > legacyScore.first ||
                                (newScore.first == legacyScore.first && newScore.second > legacyScore.second) ||
                                (newScore == legacyScore && newTs >= legacyTs)

                        if (shouldKeepExisting) {
                            Timber.tag("FolderAnnotationSync")
                                .i("Skipping layout migration: destination preserves newer or richer blank-page layout.")
                            Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).i(
                                "vm.migrate.layout.keepExisting legacyId=$legacyId newId=$newId"
                            )
                            legacyFile.delete()
                            return
                        }

                        Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).w(
                            "vm.migrate.layout.replaceExisting legacyId=$legacyId newId=$newId"
                        )
                        newFile.delete()
                    }

                    if (legacyFile.renameTo(newFile)) {
                        Timber.tag("FolderAnnotationSync").i("Migrated layout successfully.")
                        Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).i(
                            "vm.migrate.layout.done legacyId=$legacyId newId=$newId " +
                                "newExists=${newFile.exists()} newBytes=${newFile.length()} newMtime=${newFile.lastModified()}"
                        )
                    } else {
                        Timber.tag("FolderAnnotationSync").w("Failed to rename layout file.")
                        Timber.tag(PDF_BLANK_PAGE_PERSISTENCE_TAG).w(
                            "vm.migrate.layout.renameFailed legacyId=$legacyId newId=$newId"
                        )
                    }
                }

                // 1. Annotations
                safeMigrate(
                    pdfAnnotationRepository.getAnnotationFileForSync(legacyId),
                    pdfAnnotationRepository.getAnnotationFileForSync(newId),
                    "annotations"
                )

                // 2. Rich Text
                safeMigrate(
                    pdfRichTextRepository.getFileForSync(legacyId),
                    pdfRichTextRepository.getFileForSync(newId),
                    "rich text"
                )

                // 3. Layout
                safeMigrateLayout(
                    pageLayoutRepository.getLayoutFile(legacyId),
                    pageLayoutRepository.getLayoutFile(newId)
                )

                // 4. Text Boxes
                safeMigrate(
                    pdfTextBoxRepository.getFileForSync(legacyId),
                    pdfTextBoxRepository.getFileForSync(newId),
                    "text boxes"
                )

            } catch (e: Exception) {
                Timber.tag("FolderAnnotationSync").e(e, "Error migrating legacy book data")
            }
        }

    fun clearReflowCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val reflowDir = File(appContext.cacheDir, "reflow_cache")
            if (reflowDir.exists()) {
                reflowDir.deleteRecursively()
            }
            val imagesDir = File(appContext.cacheDir, "reflow_images")
            if (imagesDir.exists()) {
                imagesDir.deleteRecursively()
            }

            val reflowBookIds = bookStore.getAllBookIdsForMaintenance()
                .filter { it.endsWith("_reflow") }

            if (reflowBookIds.isNotEmpty()) {
                reflowBookIds.forEach { bookId ->
                    cleanupBookDataLocally(bookId)
                }

                bookStore.deleteFilePermanently(reflowBookIds)
            }

            withContext(Dispatchers.Main) {
                showBanner(appContext.getString(R.string.banner_reflow_cache_cleared))
            }
        }
    }

    fun updateCustomName(bookId: String, newName: String?) {
        viewModelScope.launch {
            val item = bookStore.getFileByBookId(bookId)
            if (item != null) {
                Timber.tag(PDF_RENAME_TRACE_TAG).i(
                    "viewModel.rename.before bookId=$bookId type=${item.type} displayName=${item.displayName} " +
                        "title=${item.title} oldCustomName=${item.customName} newCustomName=$newName " +
                        "uri=${item.uriString} sourceFolderUri=${item.sourceFolderUri}"
                )
                bookStore.updateCustomName(bookId, newName)
                val savedItem = bookStore.getFileByBookId(bookId)
                Timber.tag(PDF_RENAME_TRACE_TAG).i(
                    "viewModel.rename.after bookId=$bookId savedDisplayName=${savedItem?.displayName} " +
                        "savedTitle=${savedItem?.title} savedCustomName=${savedItem?.customName} " +
                        "savedUri=${savedItem?.uriString}"
                )

                if (savedItem?.sourceFolderUri != null) {
                    launch(Dispatchers.IO) {
                        val metadataSaved = folderMirrorStore.syncLocalMetadataToFolder(bookId, force = true)
                        if (!metadataSaved) {
                            Timber.tag("FolderAnnotationSync").w(
                                "Metadata sidecar write failed after rename; keeping local state for retry: $bookId"
                            )
                        }
                    }
                }
            }
        }
    }

    fun updateBookMetadata(bookId: String, metadata: BookMetadataEdit) = editOverrides(bookId, metadata)
    fun restoreOriginalBookMetadata(bookId: String) = editOverrides(bookId, null)

    private fun editOverrides(bookId: String, edit: BookMetadataEdit?) {
        viewModelScope.launch {
            try {
                val item = bookStore.getFileByBookId(bookId) ?: return@launch
                val cloud = sftp?.client
                val original = cloud?.original(item)
                val change = edit ?: original
                val cover = edit?.coverImageUri?.let { source ->
                    withContext(Dispatchers.IO) {
                        val bytes = requireNotNull(appContext.contentResolver.openInputStream(source.toUri()))
                            .use { it.readBytesLimitedCover() }
                        val image = cloudThumbnail(bytes)
                        bookArtifactStore.saveEmbeddedCoverToCache(requireNotNull(image), requireNotNull(item.getUri()), "jpg")
                    }
                }
                if (change == null) bookStore.restoreOriginalMetadata(bookId)
                else if (cloud != null) cloud.edit(item, change, cover)
                else bookStore.updateUserEditableMetadata(bookId, change, coverImagePath = cover)
                showBanner(if (edit == null) "Original metadata restored." else "Metadata saved in Doxa.")
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                showBanner("Could not save metadata. The file is unchanged.", isError = true)
            }
        }
    }

    /**
     * Closes one reader's tabs, or both sets when [kind] is null (the library's tab switcher,
     * which lists EPUB and PDF tabs together).
     */
    fun closeAllTabs(kind: ReaderTabKind? = ReaderTabKind.FIXED_LAYOUT) {
        Timber.tag("PdfTabSync").i("ViewModel: closeAllTabs called for ${kind?.name ?: "all kinds"}")
        val current = _internalState.value
        val kinds = kind?.let(::setOf) ?: ReaderTabKind.entries.toSet()
        val tabState = kinds.fold(current.tabState) { tabs, tabKind ->
            tabs.withGroup(tabKind, AppTabGroup())
        }
        applyTabState(tabState)
        // Closing another reader's tabs must not close the open reader.
        if (current.selectedFileType?.readerTabKind()?.let(kinds::contains) == true) clearSelectedFile()
    }

    fun setStrictFileFilter(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_USE_STRICT_FILE_FILTER, enabled) }
        _internalState.update { it.copy(useStrictFileFilter = enabled) }
    }

    fun setUsePdfFileNameAsDisplayName(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_USE_PDF_FILE_NAME_AS_DISPLAY_NAME, enabled) }
        _internalState.update { it.copy(usePdfFileNameAsDisplayName = enabled) }
    }

    fun setScreenCaptureProtectionEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SCREEN_CAPTURE_PROTECTION, enabled) }
        _internalState.update { it.copy(isScreenCaptureProtectionEnabled = enabled) }
    }

    private fun loadCustomAppThemes(prefs: SharedPreferences): List<CustomAppTheme> {
        val jsonString = prefs.getString(KEY_CUSTOM_APP_THEMES, "[]") ?: "[]"
        val themes = mutableListOf<CustomAppTheme>()
        try {
            val jsonArray = JSONArray(jsonString)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                themes.add(
                    CustomAppTheme(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        seedColor = androidx.compose.ui.graphics.Color(obj.getInt("seedColor"))
                    )
                )
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to parse custom app themes")
        }
        return themes
    }

    private fun loadAppFontPreference(prefs: SharedPreferences): AppFontPreference {
        val kind = try {
            AppFontPreferenceKind.valueOf(
                prefs.getString(KEY_APP_FONT_KIND, AppFontPreferenceKind.SYSTEM.name)
                    ?: AppFontPreferenceKind.SYSTEM.name
            )
        } catch (_: Exception) {
            AppFontPreferenceKind.SYSTEM
        }
        return AppFontPreference(
            kind = kind,
            customFontId = prefs.getString(KEY_APP_FONT_CUSTOM_ID, null)
        ).sanitized()
    }

    fun setAppFontPreference(preference: AppFontPreference) {
        val sanitized = preference.sanitized()
        _internalState.update { it.withSharedAppAction(SharedAppAction.AppFontPreferenceChanged(sanitized)) }
        prefs.edit {
            putString(KEY_APP_FONT_KIND, sanitized.kind.name)
            if (sanitized.customFontId == null) {
                remove(KEY_APP_FONT_CUSTOM_ID)
            } else {
                putString(KEY_APP_FONT_CUSTOM_ID, sanitized.customFontId)
            }
        }
    }

    fun setAppThemeMode(mode: AppThemeMode) {
        _internalState.update { it.withSharedAppAction(SharedAppAction.AppThemeChanged(mode)) }
        prefs.edit { putString(KEY_APP_THEME_MODE, mode.name) }
    }

    fun setAppContrastOption(option: AppContrastOption) {
        _internalState.update { it.withSharedAppAction(SharedAppAction.AppContrastChanged(option)) }
        prefs.edit { putString(KEY_APP_CONTRAST_OPTION, option.name) }
    }

    fun setAppTextDimFactorLight(factor: Float) {
        _internalState.update { it.withSharedAppAction(SharedAppAction.AppTextDimFactorLightChanged(factor)) }
        prefs.edit { putFloat(KEY_APP_TEXT_DIM_FACTOR_LIGHT, _internalState.value.appTextDimFactorLight) }
    }

    fun setAppTextDimFactorDark(factor: Float) {
        _internalState.update { it.withSharedAppAction(SharedAppAction.AppTextDimFactorDarkChanged(factor)) }
        prefs.edit { putFloat(KEY_APP_TEXT_DIM_FACTOR_DARK, _internalState.value.appTextDimFactorDark) }
    }

    fun setAppSeedColor(color: androidx.compose.ui.graphics.Color?) {
        _internalState.update { it.withSharedAppAction(SharedAppAction.AppSeedColorChanged(color)) }
        prefs.edit {
            if (color == null) {
                putBoolean(KEY_APP_DYNAMIC_COLOR, true)
                remove(KEY_APP_SEED_COLOR)
            } else {
                putInt(KEY_APP_SEED_COLOR, (color).toArgb())
            }
        }
    }

    fun addCustomAppTheme(theme: CustomAppTheme) {
        _internalState.update { it.withSharedAppAction(SharedAppAction.CustomAppThemeAdded(theme)) }
        val current = _internalState.value.customAppThemes
        saveCustomAppThemes(current)
        prefs.edit { putInt(KEY_APP_SEED_COLOR, theme.seedColor.toArgb()) }
    }

    fun deleteCustomAppTheme(themeId: String) {
        _internalState.update { it.withSharedAppAction(SharedAppAction.CustomAppThemeDeleted(themeId)) }
        val current = _internalState.value.customAppThemes
        saveCustomAppThemes(current)
        prefs.edit {
            val seed = _internalState.value.appSeedColor
            if (seed == null) {
                remove(KEY_APP_SEED_COLOR)
            } else {
                putInt(KEY_APP_SEED_COLOR, seed.toArgb())
            }
        }
    }

    private fun saveCustomAppThemes(themes: List<CustomAppTheme>) {
        val jsonArray = JSONArray()
        themes.forEach { theme ->
            val obj = JSONObject().apply {
                put("id", theme.id)
                put("name", theme.name)
                put("seedColor", (theme.seedColor).toArgb())
            }
            jsonArray.put(obj)
        }
        prefs.edit { putString(KEY_CUSTOM_APP_THEMES, jsonArray.toString()) }
    }

    suspend fun detectComicPanels(bitmap: Bitmap, context: Context) = comics.detectComicPanels(bitmap, context)

    suspend fun detectSpeechBubbles(bitmap: Bitmap, context: Context) = comics.detectSpeechBubbles(bitmap, context)

    suspend fun detectSpeechBubblesCached(
        documentId: String,
        pageIndex: Int,
        bitmap: Bitmap,
        context: Context
    ): List<SpeechBubble> {
        return comics.detectSpeechBubblesCached(documentId, pageIndex, bitmap, context)
    }

    companion object {
        private const val KEY_SORT_ORDER = "sort_order"
        internal const val KEY_SHELVES = "shelf_names"
        internal const val KEY_SHELF_CONTENT_PREFIX = "shelf_content_"
        internal const val KEY_SHELF_TIMESTAMP_PREFIX = "shelf_timestamp_"
        internal const val KEY_SHELF_DELETED_PREFIX = "shelf_deleted_"
        private const val KEY_ADD_BOOKS_SOURCE = "add_books_source"
        private const val KEY_APP_OPEN_COUNT = "app_open_count"
        internal const val KEY_SYNCED_FOLDER_URI = "synced_folder_uri"
        internal const val KEY_LAST_FOLDER_SCAN_TIME = "last_folder_scan_time"
        internal const val KEY_PINNED_HOME = "pinned_home_books"
        internal const val KEY_PINNED_LIBRARY = "pinned_library_books"
        private const val KEY_LAST_OPEN_BOOK_ID = "last_open_book_id"
        private const val KEY_LAST_OPEN_FILE_TYPE = "last_open_file_type"
        private const val KEY_EXTERNAL_FILE_BEHAVIOR = "external_file_behavior"
        private const val KEY_STARTUP_BEHAVIOR = "startup_behavior"
        private const val EXTERNAL_FILE_BEHAVIOR_ASK = "ASK"
        private const val EXTERNAL_FILE_BEHAVIOR_TEMPORARY = "TEMPORARY"
        private const val KEY_PENDING_EXTERNAL_FILE_REMOVALS = "pending_external_file_removals"
        private const val KEY_USE_STRICT_FILE_FILTER = "use_strict_file_filter"
        private const val KEY_USE_PDF_FILE_NAME_AS_DISPLAY_NAME = "use_pdf_file_name_as_display_name"
        private const val KEY_PDF_SPLIT_WORKSPACE = "pdf_split_workspace"
        private const val KEY_SCREEN_CAPTURE_PROTECTION = "screen_capture_protection_enabled"
        private const val KEY_APP_THEME_MODE = "app_theme_mode"
        private const val KEY_APP_CONTRAST_OPTION = "app_contrast_option"
        private const val KEY_APP_DYNAMIC_COLOR = "app_dynamic_color"
        private const val KEY_APP_SEED_COLOR = "app_seed_color"
        private const val KEY_APP_TEXT_DIM_FACTOR = "app_text_dim_factor"
        private const val KEY_APP_TEXT_DIM_FACTOR_LIGHT = "app_text_dim_factor_light"
        private const val KEY_APP_TEXT_DIM_FACTOR_DARK = "app_text_dim_factor_dark"
        private const val KEY_APP_FONT_KIND = "app_font_kind"
        private const val KEY_APP_FONT_CUSTOM_ID = "app_font_custom_id"
        private const val KEY_CUSTOM_APP_THEMES = "custom_app_themes"


        /** Cache-dir prefix of an OPDS stream extraction; must match the creation sites. */
        private const val OPDS_STREAM_CACHE_PREFIX = "opds_stream_"

        val SUPPORTED_MIME_TYPES = SharedFileCapabilities.androidFilePickerMimeTypes.toTypedArray()
    }
}
