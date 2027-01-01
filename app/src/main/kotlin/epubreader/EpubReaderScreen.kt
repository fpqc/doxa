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
// EpubReaderScreen.kt
@file:Suppress("VariableNeverRead",
    "UnusedVariable", "Unused", "SimplifyBooleanWithConstants", "KotlinConstantConditions"
)

package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import androidx.compose.material3.DrawerState
import androidx.compose.runtime.State
import androidx.compose.ui.unit.Dp
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.ReaderScreenState
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.CoroutineScope
import io.github.fpqc.doxa.readerPlayback
import io.github.fpqc.doxa.paginatedreader.data.CapturedPosition
import io.github.fpqc.doxa.tts.ReaderSpeechRequests

import android.annotation.SuppressLint
import android.app.Activity
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.MainViewModel
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.ReaderBrightnessEffect
import io.github.fpqc.doxa.ReaderScreenOrientationEffect
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.data.CustomFontEntity
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.ReaderDocuments
import io.github.fpqc.doxa.shared.ui.SharedMobileReaderLoadingIndicator
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import kotlinx.coroutines.launch
import io.github.fpqc.doxa.shared.ui.SharedMobileReaderDrawer
import io.github.fpqc.doxa.shared.ui.SharedMobileReaderScaffold
import io.github.fpqc.doxa.shared.ui.SharedMobileReaderRecoveryGate
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy
import io.github.fpqc.doxa.shared.ui.SharedPerceptionLinesOverlay
import io.github.fpqc.doxa.paginatedreader.OverviewChrome
import io.github.fpqc.doxa.shared.SharedNowListeningBarState
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubLoading
import io.github.fpqc.doxa.shared.reader.MobileEpubReaderBackAction
import io.github.fpqc.doxa.shared.reader.selectMobileEpubReaderBackAction
import timber.log.Timber

@Composable
internal fun EpubReaderScreen(
    quoteMigration: EpubQuoteMigration,
    epubBook: EpubBook,
    renderMode: RenderMode,
    initialLocator: Locator?,
    initialCfi: String?,
    initialBookmarksJson: String?,
    onNavigateBack: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onSavePosition: (locator: Locator, sourceCfi: String?, progress: Float, captured: CapturedPosition?) -> Unit,
    onBookmarksChanged: (bookmarksJson: String) -> Unit,
    coverImagePath: String?,
    onRenderModeChange: (RenderMode) -> Unit,
    customFonts: List<CustomFontEntity>,
    onImportFonts: (List<Uri>) -> Unit,
    viewModel: MainViewModel,
    /**
     * The live listen session, when something is playing or paused.
     *
     * The app host owns the session; the reader only renders its transport, keeps it audible, and
     * refuses to start a second voice over it. Null means read-aloud is free, so every caller that
     * does not wire a host keeps today's behaviour.
     */
    nowListening: SharedNowListeningBarState? = null,
    onNowListeningTogglePlayback: () -> Unit = {},
    onNowListeningSkipBack: () -> Unit = {},
    onNowListeningSkipForward: () -> Unit = {},
    /** One spoken passage either way; only a generated narration offers these. */
    onNowListeningSkipChunkBack: () -> Unit = {},
    onNowListeningSkipChunkForward: () -> Unit = {},
    onNowListeningStop: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // One object for the whole listen surface. It is created here, above the reader body, so the
    // body captures a single value: see [EpubReaderListenUi] for why the capture count matters.
    // The transport is boxed in `State`s so the object survives recomposition (it owns the deferred
    // read-aloud start) while still seeing the latest session and callbacks.
    val listenSessionState = rememberUpdatedState(nowListening)
    val listenToggleState = rememberUpdatedState(onNowListeningTogglePlayback)
    val listenSkipBackState = rememberUpdatedState(onNowListeningSkipBack)
    val listenSkipForwardState = rememberUpdatedState(onNowListeningSkipForward)
    val listenSkipChunkBackState = rememberUpdatedState(onNowListeningSkipChunkBack)
    val listenSkipChunkForwardState = rememberUpdatedState(onNowListeningSkipChunkForward)
    val listenStopState = rememberUpdatedState(onNowListeningStop)
    val listenUi = remember {
        EpubReaderListenUi(
            sessionState = listenSessionState,
            togglePlaybackState = listenToggleState,
            skipBackState = listenSkipBackState,
            skipForwardState = listenSkipForwardState,
            skipChunkBackState = listenSkipChunkBackState,
            skipChunkForwardState = listenSkipChunkForwardState,
            stopState = listenStopState,
        )
    }

    val isReflowFile = uiState.selectedBookId?.endsWith("_reflow") == true
    val originalBookId = if (isReflowFile) uiState.selectedBookId!!.removeSuffix("_reflow") else null

    val onOpenOriginal: ((Int?) -> Unit)? = if (originalBookId != null) {
        { pdfPage ->
            val originalItem = uiState.recentFiles.find { it.bookId == originalBookId }
            if (originalItem != null) {
                viewModel.switchToFileSeamlessly(originalItem, pdfPage)
            } else {
                viewModel.showBanner("Original PDF not found.", true)
            }
        }
    } else null

    // Keep a readable page mounted while a seamless switch reserves a different request.
    var content by remember(epubBook, uiState.selectedEpubUri) { mutableStateOf<ReaderDocuments.Content?>(null) }
    if (content != ReaderDocuments.Content.Ready) {
        val request = uiState.readerOpenId
        LaunchedEffect(epubBook, request, uiState.selectedEpubUri, uiState.readerSession.phase) {
            content = viewModel.checkReaderContent(request, epubBook)
        }
        if (content == null) {
            SharedMobileReaderLoadingIndicator()
        } else {
            val recovering = content == ReaderDocuments.Content.Recovering
            SharedMobileReaderRecoveryGate(
                message = uiState.errorMessage ?: if (recovering) {
                    "Recovering book content..."
                } else {
                    "Book content not found. Reopen the book to recreate its cache."
                },
                recovering = recovering,
                isError = uiState.errorMessage != null,
                onBack = onNavigateBack,
            )
        }
        return
    }

    EpubReaderHost(
        quoteMigration = quoteMigration,
        epubBook = epubBook,
        renderMode = renderMode,
        storedLocator = initialLocator,
        initialCfi = initialCfi,
        initialBookmarksJson = initialBookmarksJson,
        initialHighlightsJson = uiState.initialHighlightsJson,
        onNavigateBack = onNavigateBack,
        onOpenAppSettings = onOpenAppSettings,
        onSavePosition = onSavePosition,
        onBookmarksChanged = onBookmarksChanged,
        coverImagePath = coverImagePath,
        onRenderModeChange = onRenderModeChange,
        customFonts = customFonts,
        onImportFonts = onImportFonts,
        onToggleReflow = onOpenOriginal,
        onDeleteReflow = if (isReflowFile) {
            {
                uiState.selectedBookId?.let { id ->
                    viewModel.removals.deleteReflow(id) {
                        onNavigateBack()
                    }
                }
            }
        } else null,
        stableBookId = uiState.selectedBookId,
        viewModel = viewModel,
        listenUi = listenUi,
    )
}

@SuppressLint("LocalContextGetResourceValueCall")
@androidx.annotation.OptIn(UnstableApi::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun EpubReaderHost(
    quoteMigration: EpubQuoteMigration,
    epubBook: EpubBook,
    renderMode: RenderMode,
    storedLocator: Locator?,
    initialCfi: String?,
    initialBookmarksJson: String?,
    initialHighlightsJson: String?,
    onNavigateBack: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onSavePosition: (locator: Locator, sourceCfi: String?, progress: Float, captured: CapturedPosition?) -> Unit,
    onBookmarksChanged: (bookmarksJson: String) -> Unit,
    coverImagePath: String?,
    onRenderModeChange: (RenderMode) -> Unit,
    customFonts: List<CustomFontEntity>,
    onImportFonts: (List<Uri>) -> Unit,
    onToggleReflow: ((Int?) -> Unit)? = null,
    onDeleteReflow: (() -> Unit)? = null,
    stableBookId: String? = null,
    viewModel: MainViewModel,
    listenUi: EpubReaderListenUi,
) {
    val view = LocalView.current
    val context = LocalContext.current
    val motionPolicy = rememberReaderMotionPolicy()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val window = (view.context as? Activity)?.window
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val searchFocusRequester = remember { FocusRequester() }
    val containerFocusRequester = remember { FocusRequester() }
    val navigation = rememberEpubReaderNavigationState()
    val slider = remember { EpubSliderState() }

    val snackbarHostState = remember { SnackbarHostState() }

    val prefs = rememberEpubReaderReadingPrefsState(context)
    ReaderBrightnessEffect(window, prefs.brightness)
    ReaderScreenOrientationEffect(prefs.screenOrientationMode)

    val dictTools = rememberEpubReaderDictionaryToolsState(context)

    val bookId = remember(stableBookId, epubBook.title, epubBook.fileName) {
        formatBookId(stableBookId, epubBook.fileName, epubBook.title)
    }
    val sheets = remember(bookId) { EpubReaderSheets() }

    val reading = rememberEpubReadingSession(
        bookId, epubBook.chapters, quoteMigration, storedLocator, initialCfi,
        uiState.initialPageInBook.takeIf { onToggleReflow != null && uiState.initialPageInBookIsExplicit },
        initialHighlightsJson, initialBookmarksJson, onSavePosition,
    ) ?: return
    val locatorConverter = rememberEpubLocatorConverter(bookId)
    val initialLocator = reading.opening.position
    val layoutSession = reading.layout
    val paginatorState = layoutSession.paginatorState
    val paginator by paginatorState
    val isPagerInitialized by layoutSession.initializedState
    val bookPosition = reading.position
    val annotations = rememberBookAnnotations(
        bookId, epubBook.title, stableBookId ?: uiState.selectedBookId, uiState.selectedEpubUri,
        reading.opening.records, quoteMigration, paginator as? BookPaginator, initialHighlightsJson, initialBookmarksJson,
        viewModel, onBookmarksChanged,
    )

    val autoScroll = rememberEpubReaderAutoScrollSpeedState(context, bookId)

    val highlightPalette = remember(context) { EpubHighlightPalette(context) }

    val ai = rememberEpubAi(bookId, epubBook, context, dictTools, scope)

    val replacements = remember(context, bookId) { EpubReplacementRules(context, bookId) }
    val viewport = rememberEpubViewport(
        bookId, epubBook, bookPosition, layoutSession, renderMode, prefs.pageSpreadMode,
        replacements, highlightPalette, navigation, slider, motionPolicy.animationsEnabled,
    )
    val renderState = viewport.state
    val currentRenderMode by renderState.currentRenderModeState
    val isNativeVerticalMode = currentRenderMode == RenderMode.VERTICAL_SCROLL
    val paginatedPagerState = viewport.paginatedPagerState
    val paginatedJump = viewport.paginatedJump
    val verticalScrollRequests = viewport.verticalScrollRequests
    val currentChapterIndexState = renderState.currentChapterIndexState
    val nativeVerticalLocationState = renderState.nativeVerticalLocationState
    val jumpTrail = remember(bookId) { EpubJumpTrail() }

    val readerControlsState = rememberReaderControls(context)
    val insets = readerBottomInsets(prefs.systemUiMode, isNativeVerticalMode, readerControlsState.layout)
    val roundedCornerBottomPadding = rememberBottomRoundedCornerPadding(view)

    val keyboardController = LocalSoftwareKeyboardController.current
    val readerExit = remember(epubBook) { EpubReaderExit() }

    val savedViewport = rememberSaveable(bookId) { mutableStateOf(SpeechViewport.Attached) }
    val speechFollow = remember(context, bookId) { EpubSpeechFollow(loadReadAloudSync(context), savedViewport) }
    val syncSpeechOnTurn by speechFollow.syncState

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val openChapters = drawerState.openAction(scope, motionPolicy)
    var showBars by renderState.showBarsState

    LaunchedEffect(epubBook, uiState.selectedBookId) {
        showBars = false
    }

    LaunchedEffect(jumpTrail, epubBook.chapters.size) { jumpTrail.prune(epubBook.chapters.size) }

    val ttsController = viewModel.ttsController
    val liveSpeech = ttsController.ttsState.readerPlayback()
    val speechBook = rememberSpeechBook(paginator as? BookPaginator)
    val speechProjection = rememberUpdatedState(speechBook)
    val speechSession = remember(bookId, paginatorState, liveSpeech) {
        EpubSpeechSession(bookId, paginatorState, speechProjection, liveSpeech)
    }
    val speechState = remember(liveSpeech) { readerSpeechState(liveSpeech) }
    val ttsState by speechState

    val density = LocalDensity.current

    val placement = rememberBookmarkPlacement(context, annotations, epubBook, locatorConverter, viewport)

    val styles = rememberStyleEditor(bookId)

    val configuration = LocalConfiguration.current
    LaunchedEffect(ttsState.errorMessage) { ttsState.errorMessage?.let { viewModel.showBanner(it, isError = true) } }

    val search = rememberReaderSearch(bookId, epubBook, layoutSession, replacements, scope)
    val searchState = search.state
    val pageWaitState = if (currentRenderMode == RenderMode.PAGINATED) pageWait(
        isPagerInitialized, navigation.isPaginatedReconfigurationRestoring,
        (paginator as? BookPaginator)?.preparingPageCounts == true
    ) else PageWait.NONE
    val footerReady = pageWaitState.showFooter((paginator as? BookPaginator)?.hasFinalPageCounts == true)
    val sliderHasPages by viewport.rememberSliderPages(isNativeVerticalMode)
    val isEpubSliderReady = sliderHasPages && pageWaitState == PageWait.NONE
    // The modal formatting drawer covers the overview without changing its geometry.
    val pageOverviewOpen = currentRenderMode == RenderMode.PAGINATED && showBars
    val visit = rememberEpubOverviewVisit(
        bookId, viewport, paginatedPagerState, viewport.isTwoPageSpread, isPagerInitialized,
        if (isNativeVerticalMode && showBars) viewport.verticalBookmarkPage() else null,
    )
    val returnBookPage = visit.returnPage(pageOverviewOpen, searchState.isSearchActive, footerReady)
    val countingProgress = (paginator as? BookPaginator)?.paginationProgress.takeIf { pageWaitState == PageWait.COUNTING }
    val rsvpBook = paginator as? BookPaginator
    val rsvpSession = rememberReaderRsvp(bookId, rsvpBook)
    val rsvpPages = rsvpSession.pages(rsvpBook, isNativeVerticalMode, viewport.isTwoPageSpread, paginatedPagerState, viewport)
    ReaderWakePolicy(prefs.keepScreenOn, rsvpSession)
    val scrollSession = rememberAutoScroll(
        bookId, isNativeVerticalMode, autoScroll, verticalScrollRequests, nativeVerticalLocationState,
    )
    renderState.ApplyRendererSwitch(viewport, navigation, scrollSession, readerExit, onRenderModeChange)
    val epubSliderChromeVisible = (showBars || rsvpPages != null) &&
        (isEpubSliderReady || countingProgress != null) && (pageOverviewOpen || !navigation.showFormatAdjustmentBars)
    val isMusicianModeState = remember { mutableStateOf(loadMusicianMode(context)) }
    val isMusicianMode by isMusicianModeState

    val paper = rememberEpubPaper(styles.displayed, styles.theme.custom)
    val effectiveBg = paper.background
    val effectiveText = paper.ink
    val texture = paper.rememberTexture()
    val activeTextureModifier = texture?.modifier ?: Modifier

    val pageChapter = viewport.rememberPageChapter()

    val speechSurface = EpubSpeechSurface(
        viewport, navigation, search, speechSession, speechFollow, speechState, epubBook.title,
        LocalLifecycleOwner.current.lifecycle, context,
    )

    val speechTracking = remember(speechSession, speechFollow, epubBook, locatorConverter, bookPosition) {
        EpubSpeechTracking(speechSession, speechFollow, epubBook, locatorConverter, bookPosition)
    }

    speechSurface.TrackDetachment()
    fun manualBrowse() {
        if (!pageOverviewOpen) visit.historyVisit.dismiss()
        speechSurface.takeViewport()
    }
    val latestBrowseAway by rememberSpeechCallback(::manualBrowse)

    val pages = EpubPageTracking(viewport, bookPosition, navigation, epubBook, locatorConverter)
    val pendingTab = remember(bookId, scope) { PendingTabChange(scope) }
    val tabs = EpubReaderTabs(pendingTab, uiState, viewModel, annotations, pages, sheets)

    val syncController = speechSession.sync
    BindSpeechProjection(bookId, paginator as? BookPaginator, speechBook, replacements.speech)

    val requestSpeechPermission = rememberSpeechPermissionRequest(speechSession.permission) {
        speechSurface.ownsPlayback && !ttsState.sessionEndedByStop && !ttsState.sessionFinished
    }
    val speechStarts = EpubSpeechStarts(
        speechSurface, scope, scrollSession, requestSpeechPermission, locatorConverter,
        epubBook, coverImagePath, replacements, prefs, ttsController,
    )
    val applySync = rememberEpubSyncCommands(speechSurface, speechStarts, epubBook.title, ttsController, speechState)

    val turns = rememberManualPageTurns(
        viewport, paginatedJump, rsvpPages, syncController, applySync, latestBrowseAway,
    ) { syncSpeechOnTurn && speechSurface.readerVisible() && !speechSurface.controlsVisible() }

    val turnReaderPage = turns.pageAction(viewport, navigation, prefs, motionPolicy)

    speechSurface.Observe(ttsController, applySync)

    val narration = rememberEpubNarration(
        bookId, epubBook, uiState.selectedEpubUri, paginatorState, currentChapterIndexState,
    )
    viewport.FollowNarration(narration, bookId, epubBook, locatorConverter)

    speechTracking.FollowVertical(ttsState, viewport)

    EpubReaderSearchEffects(search, searchFocusRequester, paginatedPagerState, currentRenderMode == RenderMode.PAGINATED)

    slider.Bind(viewport, paginatedJump, epubSliderChromeVisible && isEpubSliderReady, pageOverviewOpen)

    TrackPlaybackPosition(speechSurface, speechTracking, ttsState, pages, scrollSession, navigation, scope)

    EpubReaderSystemUiController(window, view, showBars, effectiveBg, prefs.systemUiMode)

    pages.Track(initialLocator?.chapterIndex)

    val readout = rememberEpubReadout(bookId, prefs.pageInfoMode, roundedCornerBottomPadding)
    val pageInfoBarHeight = readout.height
    val isPageInfoVisible = readout.visible(showBars)

    val markers = visit.markers(
        jumpTrail, placement.index, configuration.smallestScreenWidthDp, pageOverviewOpen, returnBookPage,
    )
    val readingSection = viewport.readingSection(epubBook, replacements.signature)
    val activeSection = readingSection.section

    fun triggerSaveAndExit() {
        readerExit.request(scope, onNavigateBack) { pages.saveForExit(pageWaitState) }
    }

    val jumps = EpubBookJumps(
        scope, epubBook, locatorConverter, navigation, drawerState, viewport,
        jumpTrail, visit, speechSurface,
    )

    val searchActions = EpubSearchActions(search, jumps, keyboardController, focusManager)
    searchActions.Bind(
        bookId, initialLocator?.chapterIndex, uiState.readerOpenId,
        uiState.librarySearchDeepLink?.takeIf { it.bookId == bookId },
        quoteMigration, viewModel::consumeLibrarySearchDeepLink,
    )

    ReaderBack(
        drawerState, scrollSession, searchState.isSearchActive, pageOverviewOpen,
        returnBookPage, viewport, searchActions, ::triggerSaveAndExit,
    )

    io.github.fpqc.doxa.ReadAloudSurface(ttsState.isPlaying && speechSurface.ownsPlayback)

    val isTtsSessionActive = speechSurface.sessionActive

    val floatingPageInfo = isNativeVerticalMode && isPageInfoVisible
    val showTextTabs = tabs.visible.isNotEmpty() && !searchState.isSearchActive
    val matches = searchState.matchPlacement(
        configuration.screenWidthDp.dp, configuration.screenHeightDp.dp, density.fontScale, pageOverviewOpen,
    )
    val page = BookPage(bookId, epubBook, reading, viewport, readingSection, pageChapter, annotations, placement)
    val appearance = PageAppearance(paper, texture, prefs, motionPolicy, readout, insets)
    val speech = PageSpeech(speechSurface, speechStarts, speechState, liveSpeech, speechBook, narration, applySync)
    val renderSurfaces = page.pageContent(
        appearance, styles, speech, containerFocusRequester, scope, search, searchActions, matches,
        jumps, slider, pageOverviewOpen, footerReady, showTextTabs, pageWaitState, returnBookPage,
        ai, ::manualBrowse, turnReaderPage,
    )

    page.ChapterDrawer(drawerState, appearance, sheets, jumps, tabs, uiState) {
        val textTabStrip: (@Composable () -> Unit)? = if (showTextTabs) {
            { tabs.Strip() }
        } else null

        val navigationLayers: @Composable BoxScope.(androidx.compose.ui.unit.Dp) -> Unit = { sliderBottomPadding ->
            EpubFootnoteNavigationSheet(jumps, effectiveBg, effectiveText)

            EpubReaderPageSliderLayer(
                slider, jumps, paginatedJump, search, searchActions, scope, speechSurface::takeViewport, openChapters,
                pageOverviewOpen, epubSliderChromeVisible, countingProgress, rsvpPages,
                markers.origin, markers.history, markers.bookmarks, sliderBottomPadding, floatingPageInfo,
                prefs.pageInfoPosition, pageInfoBarHeight, effectiveBg, effectiveText, motionPolicy,
            )
        }

        SharedMobileReaderScaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets.statusBars,
        ) { scaffoldPaddingValues ->
            val effectiveTopPadding = readerTopInset(prefs.systemUiMode, scaffoldPaddingValues.calculateTopPadding())
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(effectiveBg)
                    .then(activeTextureModifier)
                    .padding(top = effectiveTopPadding)
                    .then(renderState.pageInput(
                        containerFocusRequester, paginatedPagerState, verticalScrollRequests,
                        prefs, navigation, searchState.isSearchActive, isTtsSessionActive,
                        latestBrowseAway, turnReaderPage,
                    ))
            ) {
                androidx.compose.runtime.CompositionLocalProvider(LocalRsvpPages provides rsvpPages) {
                    renderSurfaces(effectiveTopPadding)
                }

                val bookmark = placement.control(renderState, viewport)
                val topBarVisible = showBars || searchState.isSearchActive
                PageDecorations(page, appearance, bookmark, topBarVisible, showTextTabs, isMusicianMode, scrollSession)

                val markerInset = insets.markerInset(rsvpPages == null && (pageOverviewOpen || markers.history != null))
                PageSearch(
                    appearance, search, searchActions, markerInset, epubSliderChromeVisible, pageOverviewOpen,
                    pageWaitState, rsvpBook, matches, rsvpSession, rsvpPages, isNativeVerticalMode,
                )

                val controlPanel = PageToolbar(
                    page, speech, readerControlsState, appearance, dictTools, sheets,
                    search, searchActions, searchFocusRequester, matches, bookmark, navigation,
                    rsvpSession, scrollSession, isMusicianMode, effectiveTopPadding, ai, viewModel,
                    textTabStrip, ::triggerSaveAndExit, openChapters, onOpenAppSettings, onToggleReflow, onDeleteReflow,
                )

                PlaybackControls(
                    speech, speechTracking, ttsController, appearance, floatingPageInfo, epubSliderChromeVisible,
                    markerInset, searchState.isSearchActive || navigation.showFormatAdjustmentBars, sheets,
                )

                EpubAutoScrollOverlay(
                    scrollSession, autoScroll, motionPolicy, insets.controls,
                    renderState.showBarsState, isMusicianModeState, navigation,
                    onScrollToTop = {
                        scrollSession.pauseTemporarily(1000L)
                        jumps.toSectionStart(activeSection?.marker?.entry?.let(epubBook.tableOfContents::indexOf))
                    },
                )

                EpubListenControls(listenUi, showBars, insets.controls, insets.system)

                // Animated Bottom Bar
                EpubReaderBottomBar(
                    isVisible = showBars && !searchState.isSearchActive,
                    panel = controlPanel,
                    bottomInset = insets.toolbar,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    readerMotionPolicy = motionPolicy
                )

                page.PageTools(
                    appearance, controlPanel, styles, replacements, sheets, uiState, navigation, customFonts,
                    ai, isTtsSessionActive, searchState.isSearchActive, viewModel,
                )

                navigationLayers(insets.controls)
            }
        }

        sheets.Present(
            uiState, viewModel, uiState.selectedBookId ?: stableBookId, epubBook.title, annotations,
            prefs, currentRenderMode == RenderMode.PAGINATED, ttsController, speechState,
            dictTools, highlightPalette,
            styles, customFonts, onImportFonts, tabs = tabs,
        )
    }
}

@Composable
private fun EpubViewport.rememberPageChapter(): State<Int?> =
    remember(isTwoPageSpread, state.currentRenderModeState, layout.paginatorState, paginatedPagerState) {
        derivedStateOf {
            if (currentRenderMode == RenderMode.PAGINATED) {
                (paginator as? BookPaginator)?.findChapterIndexForPage(currentSpreadFirstBookPage())
            } else null
        }
    }

@Composable
private fun ReaderBack(
    drawerState: DrawerState, scrollSession: ReaderAutoScrollSession, searching: Boolean,
    pageOverviewOpen: Boolean, returnBookPage: Int?, viewport: EpubViewport,
    searchActions: EpubSearchActions, triggerSaveAndExit: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val paginatedPagerState = viewport.paginatedPagerState
    BackHandler(enabled = true) {
        val away = pageOverviewOpen && returnBookPage?.let {
            paginatedPagerState.isScrollInProgress || paginatedPagerState.currentPage != viewport.bookPageToSpread(it)
        } == true
        when (selectMobileEpubReaderBackAction(
            drawerState.isOpen, scrollSession.active, searching, pageOverviewOpen, away
        )) {
            MobileEpubReaderBackAction.CLOSE_DRAWER -> scope.launch {
                Timber.d("Back pressed: Closing drawer")
                drawerState.close()
            }
            MobileEpubReaderBackAction.STOP_AUTO_SCROLL -> {
                scrollSession.stop()
                viewport.showBars = true
            }
            MobileEpubReaderBackAction.CLOSE_SEARCH -> {
                searchActions.leave(collapse = false)
            }
            MobileEpubReaderBackAction.RETURN_TO_ORIGIN -> returnBookPage?.let(searchActions::overviewJump)
            MobileEpubReaderBackAction.CLOSE_OVERVIEW -> viewport.showBars = false
            MobileEpubReaderBackAction.SAVE_AND_EXIT -> {
                Timber.d("Back pressed: Navigating back. Position will be saved first.")
                triggerSaveAndExit()
            }
        }
    }
}

private class BookPage(
    val bookId: String, val epubBook: EpubBook, val reading: EpubReadingSession,
    val viewport: EpubViewport, val readingSection: ReadingSection, val pageChapter: State<Int?>,
    val annotations: AnnotationSession, val placement: EpubBookmarkPlacement,
) {
    val activeSection get() = readingSection.section
    val currentChapterInPaginatedMode by pageChapter

    fun aiTarget(): EpubAiTarget {
        val vertical = viewport.currentRenderMode == RenderMode.VERTICAL_SCROLL
        return EpubAiTarget(
            viewport.paginator, if (vertical) viewport.nativeVerticalCurrentPage else viewport.currentSpreadFirstBookPage(),
            viewport.currentChapterIndex, vertical, if (vertical) viewport.currentNativeVerticalLocator() else null,
        )
    }
}

private class PageAppearance(
    val paper: EpubPaper, val texture: PageTexture?, val prefs: EpubReaderReadingPrefsState,
    val motionPolicy: ReaderMotionPolicy, val readout: EpubReadout, val insets: ReaderBottomInsets,
) {
    val activeTextureModifier = texture?.modifier ?: Modifier
    val effectiveBg get() = paper.background
    val effectiveText get() = paper.ink
}

@Composable
private fun BookPage.ChapterDrawer(
    drawerState: DrawerState, appearance: PageAppearance, sheets: EpubReaderSheets,
    jumps: EpubBookJumps, tabs: EpubReaderTabs, uiState: ReaderScreenState,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val prefs = appearance.prefs
    val drawerImages = remember(epubBook) { EpubDrawerImages(epubBook) }
    val saveDrawerImage = key(bookId) {
        drawerImages.rememberImageSave(drawerState.isOpen, prefs.hideImages)
    }
    SharedMobileReaderDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            EpubReaderDrawerSheet(
                chapters = epubBook.chapters,
                tableOfContents = epubBook.tableOfContents,
                activeFragmentId = readingSection.fragment,
                readerImages = drawerImages.visible(prefs.hideImages),
                jumps = jumps,
                bookmarkIndex = placement.index,
                annotations = annotations,
                highlightPalette = viewport.state.highlightPalette,
                sheets = sheets,
                currentChapterIndex = activeSection?.marker?.start?.sourceIndex ?: viewport.currentChapterIndex,
                currentChapterInPaginatedMode = if (drawerState.isOpen || drawerState.targetValue == DrawerValue.Open) {
                    activeSection?.marker?.start?.sourceIndex ?: currentChapterInPaginatedMode
                } else null,
                renderMode = viewport.currentRenderMode,
                readerMotionPolicy = appearance.motionPolicy,
                textTabs = tabs.visible,
                activeTextTabBookId = uiState.activeTextTabBookId,
                useFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
                onTextTabSelected = { tabBookId ->
                    tabs.select(tabBookId)
                    scope.launch { drawerState.close() }
                },
                onTextTabClosed = tabs::close,
                onDownloadImage = saveDrawerImage,
            )
        },
        content = content,
    )
}

private class PageSpeech(
    val surface: EpubSpeechSurface, val starts: EpubSpeechStarts,
    val speechState: State<TtsState>, val liveSpeech: State<TtsState>,
    val speechBook: ReaderSpeechBook?, val narration: EpubNarration?,
    val applySync: (SyncEvent) -> Unit,
) {
    val syncSpeechOnTurn by surface.speechFollow.syncState
    val ttsState by speechState

    @Composable
    fun highlight(): Boolean {
        val context = LocalContext.current
        var highlightWords by remember(context) { mutableStateOf(loadWordHighlight(context)) }
        androidx.lifecycle.compose.LifecycleResumeEffect(context) {
            highlightWords = loadWordHighlight(context)
            onPauseOrDispose { }
        }
        return highlightWords && surface.ownsPlayback && narration?.active != true &&
            !ttsState.sessionFinished && !ttsState.sessionEndedByStop
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun BookPage.pageContent(
    appearance: PageAppearance, styles: StyleEditor, speech: PageSpeech,
    containerFocusRequester: FocusRequester, scope: CoroutineScope,
    search: EpubSearchSession, searchActions: EpubSearchActions, matches: MatchPlacement,
    jumps: EpubBookJumps, slider: EpubSliderState, pageOverviewOpen: Boolean,
    footerReady: Boolean, showTextTabs: Boolean, pageWaitState: PageWait, returnBookPage: Int?,
    ai: EpubAiCommands, manualBrowse: () -> Unit, turnReaderPage: suspend (Int, Boolean) -> Unit,
): @Composable (Dp) -> Unit = with(appearance) {
    val paginator = viewport.paginator
    val paginatedPagerState = viewport.paginatedPagerState
    val isTwoPageSpread = viewport.isTwoPageSpread
    val isPageInfoVisible = readout.visible(viewport.showBars)
    val searchState = search.state
    val visit = jumps.visit
    val speechSurface = speech.surface
    val syncSpeechOnTurn = speech.syncSpeechOnTurn
    val highlightWords = speech.highlight()
    val spreadLabel: @Composable (Int, androidx.compose.ui.unit.Dp) -> Unit = { spread, textMargin ->
        readout.Spread(
            paginator as? BookPaginator, spread, textMargin, isTwoPageSpread, activeSection,
            reading.position.progress, reading.layout.landing, slider, paginatedPagerState, viewport.showBars, prefs.pageInfoPosition,
            effectiveText, effectiveBg, activeTextureModifier,
        )
    }
    val overviewCaption: @Composable (Int) -> String? = { spread ->
        if (!footerReady) null else spreadCaption(
            paginator as? BookPaginator, spread, isTwoPageSpread, activeSection, epubBook.chapters, matches.preview
        )
    }
    val abovePaper = matches.toolsAbove(showTextTabs)
    val belowPaper = insets.overview
    val captionCenter = readout.captionCenter(matches.preview, searchState.isSearchActive)

    val selectOverviewPage = viewport.paginatedJump.rememberOverviewSelection(paginator) { spread ->
        if (!viewport.showBars) return@rememberOverviewSelection
        viewport.showBars = false
        if (syncSpeechOnTurn && speechSurface.readerVisible()) {
            speech.applySync(SyncEvent.Close(SpeechPosition.Page(viewport.spreadToBookPage(spread)), selected = true))
        }
    }

    val renderSurfaces: @Composable (Dp) -> Unit = { paperInset ->
        val overviewChrome = remember(abovePaper, belowPaper, captionCenter, paperInset, effectiveBg,
            activeTextureModifier, overviewCaption) {
            OverviewChrome(abovePaper, belowPaper, captionCenter, paperInset,
                Modifier.background(effectiveBg).then(activeTextureModifier), overviewCaption)
        }
        EpubReaderRenderSurfaces(
            texture = texture,
            bookId = bookId,
            containerFocusRequester = containerFocusRequester,
            paper = paper,
            format = styles.displayed.text,
            pageInfoBarHeight = readout.height,
            prefs = prefs,
            scope = scope,
            motionPolicy = motionPolicy,
            navigation = jumps.navigation,
            searchSession = search,
            onBrowse = manualBrowse,
            speechBook = speech.speechBook,
            narration = speech.narration,
            userHighlights = annotations.highlights,
            epubBook = epubBook,
            currentChapterInPaginatedMode = { currentChapterInPaginatedMode },
            ttsState = speech.ttsState, liveSpeech = speech.liveSpeech,
            highlightWords = highlightWords,
            viewport = viewport,
            recordEpubJump = jumps::recordEpubJump,
            overviewChrome = overviewChrome,
            verticalPreview = visit.verticalPreview,
            captureOverviewPage = { spread ->
                visit.capture(spread, pageWaitState, slider, returnBookPage.takeIf { pageOverviewOpen })
            },
            spreadLabel = spreadLabel.takeIf { isPageInfoVisible && footerReady },
            bookmarkCorner = { spread ->
                if (pageWaitState == PageWait.NONE) EpubBookmarkRibbon(
                    placement.index.onSpread(spread, viewport.totalBookPageCount(), isTwoPageSpread) != null,
                    motionPolicy.reduceMotion,
                ) {
                    placement.toggleSpread(viewport, spread)
                }
            },
            onOverviewPageSelected = if (pageOverviewOpen) { spread ->
                if (spread != paginatedPagerState.currentPage) speechSurface.takeViewport()
                if (searchState.isSearchActive) searchActions.selectSpread(spread) else selectOverviewPage(spread)
            } else null,
            turnReaderPage = { turnReaderPage(it, true) },
            onSyncToChunk = if (syncSpeechOnTurn && speechSurface.sessionActive && speechSurface.ownsPlayback) {
                speech.starts::chunk
            } else null,
            startTtsFromSelectionPaginated = speech.starts::selection,
            lookups = ai.lookups,
        )
    }
    renderSurfaces
}

@Composable
private fun BoxScope.PageDecorations(
    page: BookPage, appearance: PageAppearance, bookmark: EpubBookmarkPlacement.Control,
    topBarVisible: Boolean, showTextTabs: Boolean, musician: Boolean, scrollSession: ReaderAutoScrollSession,
) = with(appearance) {
    val scope = rememberCoroutineScope()
    val viewport = page.viewport
    val verticalScrollRequests = viewport.verticalScrollRequests
    SharedPerceptionLinesOverlay(
        settings = prefs.perceptionLines,
        modifier = Modifier.fillMaxSize()
    )
    if (viewport.currentRenderMode == RenderMode.VERTICAL_SCROLL) io.github.fpqc.doxa.shared.ui.SharedReaderBookmarkButton(
        isBookmarked = bookmark.selected,
        onClick = bookmark.toggle,
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(end = 16.dp)
    ) {
        Icon(
            painter = painterResource(id = R.drawable.bookmark),
            contentDescription = stringResource(R.string.content_desc_bookmark_icon),
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.primary
        )
    }
    VerticalReadout(
        readout, viewport.state, viewport, page.epubBook.chapters, page.activeSection, page.reading.position.progress,
        prefs.pageInfoPosition, topBarVisible, showTextTabs, insets.controls,
        motionPolicy.reduceMotion, effectiveText, effectiveBg, paper.dark, activeTextureModifier,
    )

    if (musician && scrollSession.active) {
        EpubReaderMusicianAutoScrollOverlay(
            scope = scope,
            motionPolicy = motionPolicy,
            scrollBy = { delta ->
                verticalScrollRequests.nativeVerticalScrollDeltaRequestId++
                verticalScrollRequests.nativeVerticalScrollDeltaAnimated = !motionPolicy.reduceMotion
                verticalScrollRequests.nativeVerticalScrollDeltaRequest = delta
            },
            scrollToBoundary = { end -> viewport.requestNativeVerticalProgressScroll(if (end) 100f else 0f) },
            triggerAutoScrollTempPause = scrollSession::pauseTemporarily
        )
    }
}

@Composable
private fun BoxScope.PageSearch(
    appearance: PageAppearance, search: EpubSearchSession, searchActions: EpubSearchActions,
    markerInset: Dp, epubSliderChromeVisible: Boolean, pageOverviewOpen: Boolean,
    pageWaitState: PageWait, book: BookPaginator?, matches: MatchPlacement,
    rsvpSession: RsvpSession, rsvpPages: RsvpPages?, isNativeVerticalMode: Boolean,
) = with(appearance) {
    val density = LocalDensity.current
    val searchInset = if (epubSliderChromeVisible) {
        insets.search(
            with(density) { search.sliderHeightPx.toDp() },
            markerInset,
        )
    } else 0.dp
    Box(modifier = Modifier.fillMaxSize().padding(bottom = searchInset)) {
        EpubReaderSearchOverlay(
            pageWait = pageWaitState,
            session = search,
            book = book,
            onNavigateResult = searchActions::preview,
            onDone = searchActions::done,
            visiblePage = searchActions::visiblePage,
            abovePreview = epubSliderChromeVisible && pageOverviewOpen,
            inlineMatches = matches == MatchPlacement.INLINE,
            bottomInset = if (searchInset > 0.dp) 0.dp else insets.system,
        )
    }

    EpubReaderNavBarScrims(MaterialTheme.colorScheme.surface)

    if (rsvpPages != null) {
        RsvpOverlay(rsvpSession, effectiveBg, effectiveText, searchInset.coerceAtLeast(insets.system),
            onPageStep = rsvpPages::step, flow = rsvpPages.takeIf { isNativeVerticalMode }) {
            rsvpSession.dispose()
        }
    }
}

@Composable
private fun BookPage.PageTools(
    appearance: PageAppearance, controlPanel: ControlPanel, styles: StyleEditor,
    replacements: EpubReplacementRules, sheets: EpubReaderSheets, uiState: ReaderScreenState,
    navigation: EpubReaderNavigationState, customFonts: List<CustomFontEntity>,
    ai: EpubAiCommands, isTtsSessionActive: Boolean, searching: Boolean, viewModel: MainViewModel,
) {
    val currentRenderMode = viewport.currentRenderMode
    val highlightPalette = viewport.state.highlightPalette
    replacements.Drawer(sheets, controlPanel.layout.home(ReaderTool.BOOK_REPLACEMENTS.control), epubBook.title)

    EpubFormatPanel(
        styles = styles,
        styleActions = {
            StyleActions(styles, bookId, epubBook.title, uiState.shelves,
                uiState.rawLibraryFiles.ifEmpty { uiState.allRecentFiles })
        },
        place = controlPanel.layout.home(ReaderTool.FORMAT.control),
        visible = navigation.showFormatAdjustmentBars,
        customFonts = customFonts,
        isTwoPageSpread = viewport.isTwoPageSpread,
        paginated = currentRenderMode == RenderMode.PAGINATED,
        openFonts = { sheets.open(EpubSheet.Font) },
        onClose = { navigation.showFormatAdjustmentBars = false },
    )

    ai.Overlays(
        active = isTtsSessionActive,
        chapter = {
            when (currentRenderMode) {
                RenderMode.VERTICAL_SCROLL -> viewport.currentNativeVerticalLocator()?.chapterIndex
                RenderMode.PAGINATED -> currentChapterInPaginatedMode
            } ?: viewport.currentChapterIndex
        },
        target = ::aiTarget,
        error = { viewModel.showBanner(it, isError = true) },
    )

    if (navigation.isNavigatingToPosition && currentRenderMode == RenderMode.PAGINATED && !searching) {
        SharedMobileEpubLoading(label = stringResource(R.string.navigating_to_position))
    }

    EpubHighlightNoteEditorSheet(
        navigation = navigation,
        userHighlights = annotations.highlights,
        effectiveBg = appearance.effectiveBg,
        effectiveText = appearance.effectiveText,
        activeHighlightPalette = highlightPalette.colors,
        onOpenPaletteManager = highlightPalette::open,
        onColorChange = annotations::recolor,
        onStyleChange = annotations::restyle,
        onDictionaryLookup = ai.lookups::dictionary,
        onTranslateLookup = ai.lookups::translate,
        onSearchLookup = ai.lookups::search
    )
}

@SuppressLint("LocalContextGetResourceValueCall")
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoxScope.PageToolbar(
    page: BookPage, speech: PageSpeech, readerControlsState: ReaderControls,
    appearance: PageAppearance, dictTools: EpubReaderDictionaryToolsState, sheets: EpubReaderSheets,
    search: EpubSearchSession, searchActions: EpubSearchActions, searchFocusRequester: FocusRequester,
    matches: MatchPlacement, bookmark: EpubBookmarkPlacement.Control, navigation: EpubReaderNavigationState,
    rsvpSession: RsvpSession, scrollSession: ReaderAutoScrollSession, isMusicianMode: Boolean,
    effectiveTopPadding: Dp, ai: EpubAiCommands, viewModel: MainViewModel,
    textTabStrip: (@Composable () -> Unit)?, triggerSaveAndExit: () -> Unit, openChapters: () -> Unit,
    onOpenAppSettings: () -> Unit, onToggleReflow: ((Int?) -> Unit)?, onDeleteReflow: (() -> Unit)?,
): ControlPanel {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val viewport = page.viewport
    val layoutSession = viewport.layout
    val currentRenderMode = viewport.currentRenderMode
    val isNativeVerticalMode = currentRenderMode == RenderMode.VERTICAL_SCROLL
    val rsvpBook = viewport.paginator as? BookPaginator
    val lastKnownLocator by page.reading.position.locator
    val narration = speech.narration
    val isTtsSessionActive = speech.surface.sessionActive
    val searchState = search.state
    return EpubReaderTopBar(
        controls = readerControlsState,
        prefs = appearance.prefs,
        dictTools = dictTools,
        sheets = sheets,
        isVisible = viewport.showBars || searchState.isSearchActive,
        searchState = searchState,
        bookTitle = page.epubBook.title,
        currentRenderMode = currentRenderMode,
        bookmark = bookmark,
        isTtsActive = isTtsSessionActive,
        narration = narration,
        onToggleMediaOverlay = {
            narration?.toggle(
                context, viewport.currentChapterIndex, lastKnownLocator,
                unavailable = { viewModel.showBanner(context.getString(R.string.media_overlay_chapter_unavailable)) },
            )
        },
        onNavigateBack = triggerSaveAndExit,
        onOpenAppSettings = onOpenAppSettings,
        bookSearch = {
            EpubSearchField(search, searchFocusRequester, searchActions::collapse, searchActions.takeIf { matches == MatchPlacement.INLINE })
        },
        onChangeRenderMode = { layoutSession.requestedMode = it },
        onStartRsvp = {
            if (!isTtsSessionActive && narration?.active != true && rsvpBook != null &&
                rsvpSession.startAt(context, rsvpBook, viewport, isNativeVerticalMode, viewport.isTwoPageSpread,
                    viewport.paginatedPagerState.settledPage, lastKnownLocator, viewport.currentChapterIndex)
            ) {
                scrollSession.stop()
                viewport.showBars = false
            }
        },
        onStartAutoScroll = {
            scrollSession.start()
            viewport.showBars = !isMusicianMode
        },
        // This layer is inset by `effectiveTopPadding`; the bar lifts itself back to
        // the screen edge (see `hostTopInset`) and paints the status-bar strip inside
        // its own Surface, the way the PDF reader does. The ignoring-visibility inset
        // keeps the tool row put while transient system bars swipe in.
        topInset = effectiveTopPadding,
        hostTopInset = effectiveTopPadding,
        modifier = Modifier.align(Alignment.TopCenter),
        onOpenAiHub = ai::open,
        onOpenDrawer = openChapters,
        onToggleFormat = {
            navigation.showFormatAdjustmentBars = !navigation.showFormatAdjustmentBars
            if (navigation.showFormatAdjustmentBars) {
                searchState.showSearchResultsPanel = false
            }
        },
        onToggleSearch = searchActions::open,
        onToggleTts = { speech.starts.toggle(speech.applySync) },
        onToggleReflow = if (onToggleReflow != null) {
            {
                val head = if (isNativeVerticalMode) viewport.currentNativeVerticalLocator() else lastKnownLocator
                val captured = head?.let(layoutSession.landing::capture)
                scope.launch {
                    onToggleReflow(io.github.fpqc.doxa.pdf.originalPdfPage(captured))
                }
            }
        } else null,
        onDeleteReflow = onDeleteReflow,
        readerMotionPolicy = appearance.motionPolicy,
        tabStrip = textTabStrip,
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun BoxScope.PlaybackControls(
    speech: PageSpeech, tracking: EpubSpeechTracking, ttsController: TtsController,
    appearance: PageAppearance, floatingPageInfo: Boolean, sliderVisible: Boolean, markerInset: Dp,
    obscured: Boolean, sheets: EpubReaderSheets,
) = with(speech) {
    val viewport = surface.viewport
    val isTtsSessionActive = surface.sessionActive
    if (syncSpeechOnTurn && !isTtsSessionActive && !viewport.showBars) {
        SpeechStartStatus(surface.speechSession.sync, Modifier.align(Alignment.TopCenter)) {
            ReaderSpeechRequests.invalidate()
            applySync(SyncEvent.Stop)
        }
    }
    EpubSpeechControls(
        ttsController, speechState, tracking, isTtsSessionActive,
        appearance.prefs, appearance.motionPolicy, viewport, appearance.insets.controls,
        floatingPageInfo, appearance.readout.height, sliderVisible, markerInset,
        narration,
        obscured,
        viewport.state.nativeVerticalLocationState,
        onSyncChange = { surface.changeSync(it, applySync) },
        applySync = applySync,
        openSettings = { sheets.open(EpubSheet.Speech) },
    )
}

@Composable
private fun TrackPlaybackPosition(
    speechSurface: EpubSpeechSurface, speechTracking: EpubSpeechTracking,
    ttsState: TtsState, pages: EpubPageTracking, scrollSession: ReaderAutoScrollSession,
    navigation: EpubReaderNavigationState, scope: CoroutineScope,
) {
    val viewport = speechSurface.viewport
    speechTracking.Locate(ttsState, viewport, navigation)

    ReaderPositionEffects(
        speechSurface.lifecycle, scope,
        ReaderLifecycleActions(
            followsSpeech = speechSurface.followingCurrentBook,
            flush = pages::flush,
            saveSpeech = { reason -> speechTracking.save(viewport.layout, reason) },
            locateSpeech = speechSurface.speechFollow::resume,
            cancelAutoScrollResume = scrollSession::stop
        )
    )
}

@Composable
private fun EpubViewport.FollowNarration(
    narration: EpubNarration?, bookId: String, epubBook: EpubBook, locatorConverter: LocatorConverter,
) {
    narration?.Follow(
        state.currentChapterIndexState, state.lastKnownLocatorState, bookId, epubBook, locatorConverter,
        currentRenderMode, paginator, paginatedPagerState, spreads(), isTwoPageSpread,
    ) { target, keepVisible ->
        requestNativeVerticalLocatorScroll(target, keepVisible = keepVisible)
    }
}

private fun DrawerState.openAction(scope: CoroutineScope, motion: ReaderMotionPolicy): () -> Unit = {
    scope.launch {
        if (motion.animationsEnabled) open() else snapTo(DrawerValue.Open)
    }
}

@Composable
private fun EpubViewport.rememberSliderPages(vertical: Boolean): State<Boolean> {
    val pages = state.nativeVerticalTotalPagesState
    return remember(vertical, pages, paginatedPagerState) {
        hasPages { if (vertical) pages.value else paginatedPagerState.pageCount }
    }
}
