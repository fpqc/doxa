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

package io.github.fpqc.doxa.epubreader

import androidx.compose.material3.DrawerState
import androidx.compose.runtime.State
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.CoroutineScope
import io.github.fpqc.doxa.readerPlayback
import io.github.fpqc.doxa.paginatedreader.data.CapturedPosition
import android.annotation.SuppressLint
import android.app.Activity
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.MainViewModel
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
import io.github.fpqc.doxa.shared.ui.SharedMobileReaderRecoveryGate
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy
import io.github.fpqc.doxa.shared.SharedNowListeningBarState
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
    val navigation = rememberEpubReaderNavigationState()
    val slider = remember { EpubSliderState() }
    val prefs = rememberEpubReaderReadingPrefsState(context)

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
    val annotations = rememberBookAnnotations(
        bookId, epubBook.title, stableBookId ?: uiState.selectedBookId, uiState.selectedEpubUri,
        reading.opening.records, quoteMigration, reading.layout.paginatorState.value as? BookPaginator, initialHighlightsJson, initialBookmarksJson,
        viewModel, onBookmarksChanged,
    )

    val highlightPalette = remember(context) { EpubHighlightPalette(context) }
    val ai = rememberEpubAi(bookId, epubBook, context, dictTools, scope)

    val replacements = remember(context, bookId) { EpubReplacementRules(context, bookId) }
    val viewport = rememberEpubViewport(
        bookId, epubBook, reading.position, reading.layout, renderMode, prefs.pageSpreadMode,
        replacements, highlightPalette, navigation, slider, motionPolicy.animationsEnabled,
    )
    val currentRenderMode = viewport.currentRenderMode
    val isNativeVerticalMode = currentRenderMode == RenderMode.VERTICAL_SCROLL
    val jumpTrail = remember(bookId) { EpubJumpTrail() }
    val readerControlsState = rememberReaderControls(context)
    val insets = readerBottomInsets(prefs.systemUiMode, isNativeVerticalMode, readerControlsState.layout)
    val readerExit = remember(epubBook) { EpubReaderExit() }

    LaunchedEffect(jumpTrail, epubBook.chapters.size) { jumpTrail.prune(epubBook.chapters.size) }
    val placement = rememberBookmarkPlacement(context, annotations, epubBook, locatorConverter, viewport)

    val styles = rememberStyleEditor(bookId)
    val paper = rememberEpubPaper(styles.displayed, styles.theme.custom)
    val page = BookPage(
        bookId, epubBook, reading, viewport, viewport.readingSection(epubBook, replacements.signature),
        viewport.rememberPageChapter(), annotations, placement,
    )
    ReaderWindow(view, window, prefs, paper, viewport, epubBook, uiState.selectedBookId)
    page.ActiveReader(
        viewModel, uiState, scope, navigation, slider, readerExit, jumpTrail, listenUi,
        PageTools(readerControlsState, dictTools, sheets, styles, replacements, customFonts, ai),
        PageAppearance(paper, paper.rememberTexture(), prefs, motionPolicy,
            rememberEpubReadout(bookId, prefs.pageInfoMode, rememberBottomRoundedCornerPadding(view)), insets),
        highlightPalette, locatorConverter, quoteMigration, stableBookId, coverImagePath, onRenderModeChange,
        onNavigateBack, onOpenAppSettings, onToggleReflow, onDeleteReflow, onImportFonts,
    )
}

@SuppressLint("LocalContextGetResourceValueCall")
@androidx.annotation.OptIn(UnstableApi::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun BookPage.ActiveReader(
    viewModel: MainViewModel, uiState: io.github.fpqc.doxa.ReaderScreenState, scope: kotlinx.coroutines.CoroutineScope,
    navigation: EpubReaderNavigationState, slider: EpubSliderState, readerExit: EpubReaderExit,
    jumpTrail: EpubJumpTrail, listenUi: EpubReaderListenUi, tools: PageTools, appearance: PageAppearance,
    highlightPalette: EpubHighlightPalette, locatorConverter: io.github.fpqc.doxa.paginatedreader.LocatorConverter, quoteMigration: EpubQuoteMigration,
    stableBookId: String?, coverImagePath: String?, onRenderModeChange: (RenderMode) -> Unit,
    onNavigateBack: () -> Unit, onOpenAppSettings: () -> Unit, onToggleReflow: ((Int?) -> Unit)?,
    onDeleteReflow: (() -> Unit)?, onImportFonts: (List<Uri>) -> Unit,
) {
    val page = this
    val (_, dictTools, sheets, styles, replacements, customFonts, ai) = tools
    val prefs = appearance.prefs
    val renderState = viewport.state
    val currentRenderMode by renderState.currentRenderModeState
    val searchFocusRequester = remember { FocusRequester() }
    val containerFocusRequester = remember { FocusRequester() }
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val openChapters = drawerState.openAction(scope, appearance.motionPolicy)
    val liveSpeech = viewModel.ttsController.ttsState.readerPlayback()
    val search = rememberReaderSearch(bookId, epubBook, reading.layout, replacements, scope)
    val playback = viewport.pagePlayback(bookId, prefs, listenUi)
    val overview = viewport.overview(bookId, navigation, search, playback.pages, jumpTrail, placement, slider)
    renderState.ApplyRendererSwitch(viewport, navigation, playback.scroll, readerExit, onRenderModeChange)
    val speech = bindPageSpeech(
        page, scope, viewModel, navigation, search, playback.scroll, coverImagePath,
        replacements, prefs, uiState.selectedEpubUri, locatorConverter, liveSpeech,
    )
    fun manualBrowse() {
        if (!overview.open) overview.visit.historyVisit.dismiss()
        speech.surface.takeViewport()
    }
    val latestBrowseAway by rememberSpeechCallback(::manualBrowse)

    val pages = EpubPageTracking(viewport, reading.position, navigation, epubBook, locatorConverter)
    val pendingTab = remember(bookId, scope) { PendingTabChange(scope) }
    val tabs = EpubReaderTabs(pendingTab, uiState, viewModel, annotations, pages, sheets)

    val turnReaderPage = bindPageTurns(playback, speech, navigation, latestBrowseAway, appearance, pages, scope)
    EpubReaderSearchEffects(search, searchFocusRequester, viewport.paginatedPagerState, currentRenderMode == RenderMode.PAGINATED)
    fun triggerSaveAndExit() {
        readerExit.request(scope, onNavigateBack) { pages.saveForExit(overview.wait) }
    }

    val jumps = EpubBookJumps(
        scope, epubBook, locatorConverter, navigation, drawerState, viewport,
        jumpTrail, overview.visit, speech.surface,
    )

    val searchActions = EpubSearchActions(search, jumps, LocalSoftwareKeyboardController.current, LocalFocusManager.current)
    searchActions.Bind(
        bookId, reading.opening.position?.chapterIndex, uiState.readerOpenId,
        uiState.librarySearchDeepLink?.takeIf { it.bookId == bookId },
        quoteMigration, viewModel::consumeLibrarySearchDeepLink,
    )

    ReaderBack(
        drawerState, playback.scroll, search.state.isSearchActive, overview.open,
        overview.origin, viewport, searchActions, ::triggerSaveAndExit,
    )

    io.github.fpqc.doxa.ReadAloudSurface(speech.ttsState.isPlaying && speech.surface.ownsPlayback)

    val showTextTabs = tabs.visible.isNotEmpty() && !search.state.isSearchActive
    val renderSurfaces = page.pageContent(
        appearance, styles, speech, containerFocusRequester, scope, search, searchActions, overview.matches,
        jumps, slider, overview.open, overview.footerReady, showTextTabs, overview.wait, overview.origin,
        ai, ::manualBrowse, turnReaderPage,
    )

    page.ChapterDrawer(drawerState, appearance, sheets, jumps, tabs, uiState) {
        page.ReaderFrame(
            appearance, speech, uiState, viewModel,
            tools,
            playback, overview, searchActions, searchFocusRequester,
            tabs, jumps, navigation, containerFocusRequester, snackbarHostState, latestBrowseAway, turnReaderPage,
            ::triggerSaveAndExit, openChapters, onOpenAppSettings, onToggleReflow, onDeleteReflow, renderSurfaces,
        )
        sheets.Present(
            uiState, viewModel, uiState.selectedBookId ?: stableBookId, epubBook.title, annotations,
            prefs, currentRenderMode == RenderMode.PAGINATED, viewModel.ttsController, speech.speechState,
            dictTools, highlightPalette,
            styles, customFonts, onImportFonts, tabs = tabs,
        )
    }
}

@Composable
private fun BookPage.bindPageTurns(
    playback: PagePlayback, speech: PageSpeech, navigation: EpubReaderNavigationState,
    latestBrowseAway: () -> Unit, appearance: PageAppearance, pages: EpubPageTracking, scope: CoroutineScope,
): suspend (Int, Boolean) -> Unit {
    val speechSurface = speech.surface
    val turns = rememberManualPageTurns(
        viewport, viewport.paginatedJump, playback.pages, speechSurface.speechSession.sync, speech.applySync, latestBrowseAway,
    ) { speech.syncSpeechOnTurn && speechSurface.readerVisible() && !speechSurface.controlsVisible() }
    TrackPlaybackPosition(speechSurface, speech.tracking, speech.ttsState, pages, playback.scroll, navigation, scope)
    pages.Track(reading.opening.position?.chapterIndex)
    return turns.pageAction(viewport, navigation, appearance.prefs, appearance.motionPolicy)
}

@Composable
private fun ReaderWindow(
    view: android.view.View, window: android.view.Window?, prefs: EpubReaderReadingPrefsState,
    paper: EpubPaper, viewport: EpubViewport, epubBook: EpubBook, selectedBookId: String?,
) {
    ReaderBrightnessEffect(window, prefs.brightness)
    ReaderScreenOrientationEffect(prefs.screenOrientationMode)
    LaunchedEffect(epubBook, selectedBookId) { viewport.state.showBarsState.value = false }
    EpubReaderSystemUiController(window, view, viewport.showBars, paper.background, prefs.systemUiMode)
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


@Composable
private fun EpubViewport.pagePlayback(
    bookId: String, prefs: EpubReaderReadingPrefsState, listen: EpubReaderListenUi,
): PagePlayback {
    val context = LocalContext.current
    val vertical = currentRenderMode == RenderMode.VERTICAL_SCROLL
    val speed = rememberEpubReaderAutoScrollSpeedState(context, bookId)
    val book = paginator as? BookPaginator
    val session = rememberReaderRsvp(bookId, book)
    val pages = session.pages(book, vertical, isTwoPageSpread, paginatedPagerState, this)
    ReaderWakePolicy(prefs.keepScreenOn, session)
    val scroll = rememberAutoScroll(bookId, vertical, speed, verticalScrollRequests, state.nativeVerticalLocationState)
    return PagePlayback(session, pages, scroll, speed, listen, remember { mutableStateOf(loadMusicianMode(context)) })
}

@Composable
private fun EpubViewport.overview(
    bookId: String, navigation: EpubReaderNavigationState, search: EpubSearchSession,
    rsvpPages: RsvpPages?, jumpTrail: EpubJumpTrail, placement: EpubBookmarkPlacement, slider: EpubSliderState,
): PageOverview {
    val isNativeVerticalMode = currentRenderMode == RenderMode.VERTICAL_SCROLL
    val isPagerInitialized by layout.initializedState
    val searchState = search.state
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val pageWaitState = if (currentRenderMode == RenderMode.PAGINATED) pageWait(
        isPagerInitialized, navigation.isPaginatedReconfigurationRestoring,
        (paginator as? BookPaginator)?.preparingPageCounts == true
    ) else PageWait.NONE
    val footerReady = pageWaitState.showFooter((paginator as? BookPaginator)?.hasFinalPageCounts == true)
    val sliderHasPages by rememberSliderPages(isNativeVerticalMode)
    val isEpubSliderReady = sliderHasPages && pageWaitState == PageWait.NONE
    // The modal formatting drawer covers the overview without changing its geometry.
    val pageOverviewOpen = currentRenderMode == RenderMode.PAGINATED && showBars
    val visit = rememberEpubOverviewVisit(
        bookId, this, paginatedPagerState, isTwoPageSpread, isPagerInitialized,
        if (isNativeVerticalMode && showBars) verticalBookmarkPage() else null,
    )
    val returnBookPage = visit.returnPage(pageOverviewOpen, searchState.isSearchActive, footerReady)
    val countingProgress = (paginator as? BookPaginator)?.paginationProgress.takeIf { pageWaitState == PageWait.COUNTING }
    val epubSliderChromeVisible = (showBars || rsvpPages != null) &&
        (isEpubSliderReady || countingProgress != null) && (pageOverviewOpen || !navigation.showFormatAdjustmentBars)
    slider.Bind(this, paginatedJump, epubSliderChromeVisible && isEpubSliderReady, pageOverviewOpen)
    val markers = visit.markers(
        jumpTrail, placement.index, configuration.smallestScreenWidthDp, pageOverviewOpen, returnBookPage,
    )
    val matches = searchState.matchPlacement(
        configuration.screenWidthDp.dp, configuration.screenHeightDp.dp, density.fontScale, pageOverviewOpen,
    )
    return PageOverview(search, matches, slider, markers, pageWaitState, pageOverviewOpen,
        epubSliderChromeVisible, countingProgress, visit, returnBookPage, footerReady)
}
