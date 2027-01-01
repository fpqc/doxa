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

import io.github.fpqc.doxa.tts.TtsController
import androidx.compose.material3.DrawerState
import androidx.compose.runtime.State
import androidx.compose.ui.unit.Dp
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.ReaderScreenState
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import kotlinx.coroutines.CoroutineScope
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import android.annotation.SuppressLint
import android.os.Build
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.MainViewModel
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.data.CustomFontEntity
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import kotlinx.coroutines.launch
import io.github.fpqc.doxa.shared.ui.SharedMobileReaderDrawer
import io.github.fpqc.doxa.shared.ui.SharedMobileReaderScaffold
import io.github.fpqc.doxa.shared.ui.SharedPerceptionLinesOverlay
import io.github.fpqc.doxa.paginatedreader.OverviewChrome
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubLoading

@androidx.annotation.OptIn(UnstableApi::class)
@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun BookPage.ReaderFrame(
    appearance: PageAppearance, speech: PageSpeech, uiState: ReaderScreenState,
    viewModel: MainViewModel, tools: PageTools, playback: PagePlayback, overview: PageOverview,
    searchActions: EpubSearchActions, searchFocusRequester: FocusRequester,
    tabs: EpubReaderTabs, jumps: EpubBookJumps, navigation: EpubReaderNavigationState,
    containerFocusRequester: FocusRequester, snackbarHostState: SnackbarHostState,
    latestBrowseAway: () -> Unit, turnReaderPage: suspend (Int, Boolean) -> Unit,
    triggerSaveAndExit: () -> Unit, openChapters: () -> Unit,
    onOpenAppSettings: () -> Unit, onToggleReflow: ((Int?) -> Unit)?, onDeleteReflow: (() -> Unit)?,
    renderSurfaces: @Composable (Dp) -> Unit,
) = with(appearance) {
    val page = this@ReaderFrame
    val scope = rememberCoroutineScope()
    val (readerControlsState, dictTools, sheets, styles, replacements, customFonts, ai) = tools
    val (rsvpSession, rsvpPages, scrollSession, autoScroll, listenUi, isMusicianModeState) = playback
    val (search, matches, slider, markers, pageWaitState,
        pageOverviewOpen, epubSliderChromeVisible, countingProgress) = overview
    val isMusicianMode by isMusicianModeState
    val showBars = viewport.showBars
    val searchState = search.state
    val isNativeVerticalMode = viewport.currentRenderMode == RenderMode.VERTICAL_SCROLL
    val floatingPageInfo = isNativeVerticalMode && readout.visible(showBars)
    val pageInfoBarHeight = readout.height
    val isTtsSessionActive = speech.surface.sessionActive
    val rsvpBook = viewport.paginator as? BookPaginator
    val renderState = viewport.state
    val paginatedPagerState = viewport.paginatedPagerState
    val verticalScrollRequests = viewport.verticalScrollRequests
    val paginatedJump = viewport.paginatedJump
    val speechSurface = speech.surface
    val speechTracking = speech.tracking
    val ttsController = viewModel.ttsController
    val showTextTabs = tabs.visible.isNotEmpty() && !searchState.isSearchActive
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
                textTabStrip, triggerSaveAndExit, openChapters, onOpenAppSettings, onToggleReflow, onDeleteReflow,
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
}

internal data class PageTools(
    val controls: ReaderControls, val dictionary: EpubReaderDictionaryToolsState, val sheets: EpubReaderSheets,
    val styles: StyleEditor, val replacements: EpubReplacementRules, val fonts: List<CustomFontEntity>,
    val ai: EpubAiCommands,
)

internal data class PagePlayback(
    val rsvp: RsvpSession, val pages: RsvpPages?, val scroll: ReaderAutoScrollSession,
    val speed: EpubReaderAutoScrollSpeedState, val listen: EpubReaderListenUi,
    val musician: androidx.compose.runtime.MutableState<Boolean>,
)

internal data class PageOverview(
    val search: EpubSearchSession,
    val matches: MatchPlacement, val slider: EpubSliderState, val markers: EpubOverviewVisit.Markers,
    val wait: PageWait, val open: Boolean, val sliderVisible: Boolean,
    val progress: io.github.fpqc.doxa.paginatedreader.PaginationProgress?,
    val visit: EpubOverviewVisit, val origin: Int?, val footerReady: Boolean,
)

internal class BookPage(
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

internal class PageAppearance(
    val paper: EpubPaper, val texture: PageTexture?, val prefs: EpubReaderReadingPrefsState,
    val motionPolicy: ReaderMotionPolicy, val readout: EpubReadout, val insets: ReaderBottomInsets,
) {
    val activeTextureModifier = texture?.modifier ?: Modifier
    val effectiveBg get() = paper.background
    val effectiveText get() = paper.ink
}

@Composable
internal fun BookPage.ChapterDrawer(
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

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun BookPage.pageContent(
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
