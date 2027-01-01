package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.BuildConfig
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.OverviewChrome
import io.github.fpqc.doxa.paginatedreader.PaginatedReaderScreen
import io.github.fpqc.doxa.paginatedreader.SpreadReadout
import io.github.fpqc.doxa.tts.TtsPlaybackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

private const val TAG_STABLE_PAGE_NAV = "StablePageNav"

@Composable
internal fun EpubRenderState.EpubPaginatedSurface(
    content: EpubSurfaceContent,
    scope: CoroutineScope,
    paginatedPagerState: PagerState,
    currentChapterInPaginatedMode: () -> Int?,
    liveSpeech: androidx.compose.runtime.State<TtsPlaybackManager.TtsState>,
    highlightWords: Boolean,
    overviewChrome: OverviewChrome,
    paginatedJump: PaginatedJump,
    captureOverviewPage: @Composable (Int) -> Modifier,
    spreadLabel: (@Composable (Int, Dp) -> Unit)?,
    bookmarkCorner: @Composable (Int) -> Unit,
    onOverviewPageSelected: ((Int) -> Unit)?,
    turnReaderPage: suspend (Int) -> Unit,
) = with(content) {
    val bookReplacementPreferences by bookReplacementPreferencesState
    val isPagerInitialized by layoutSession.initializedState
    val landing = layoutSession.landing
    var lastKnownLocator by lastKnownLocatorState
    var paginatedExplicitNavigationAnchor by paginatedExplicitNavigationAnchorState
    var paginatedExplicitNavigationEpoch by paginatedExplicitNavigationEpochState
    val paginator by layoutSession.paginatorState
    var showBars by showBarsState
    val tapHint = if (BuildConfig.BUILD_TYPE == "fastRelease") rememberPageTurnHint() else null
    val pageInfoReserve = if (
        shouldReserveEpubPageInfoBarSpace(prefs.pageInfoMode, showBars, false)
    ) pageInfoBarHeight else 0.dp
    // The spread owns the reserve so its paper fills the entire turn.
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .then(if (tapHint != null && onOverviewPageSelected == null && !showBars &&
                !navigation.showFormatAdjustmentBars && prefs.tapToNavigateEnabled
            ) tapHint.observeEdges(paginatedPagerState, prefs.rightToLeftPagination) else Modifier)
            .testTag("ReaderContainer")
    ) {
        PaginatedReaderScreen(
            landing = landing,
            isPagerInitialized = isPagerInitialized,
            paginatedJump = paginatedJump,
            captureOverviewPage = captureOverviewPage,
            readout = remember(pageInfoReserve, prefs.pageInfoPosition, spreadLabel, overviewChrome) {
                SpreadReadout(pageInfoReserve, prefs.pageInfoPosition == PageInfoPosition.TOP, overviewChrome, spreadLabel)
            },
            bookmarkCorner = bookmarkCorner,
            onOverviewPageSelected = onOverviewPageSelected,
            overviewAnimationMillis = motionPolicy.durationMillis(220),
            onSyncToChunk = onSyncToChunk,
            book = epubBook,
            bookId = readerCacheBookId,
            isDarkTheme = isDarkTheme,
            effectiveBg = effectiveBg,
            effectiveText = effectiveText,
            pagerState = paginatedPagerState,
            isRightToLeftPagination = prefs.rightToLeftPagination,
            isTwoPageSpread = prefs.pageSpreadMode.forReaderWindow() == ReaderPageSpreadMode.TWO_PAGE,
            pageSpreadGutterDp = format.spreadGapDp,
            searchMark = searchSession.mark,
            fontSizeMultiplier = format.fontSize,
            lineHeightMultiplier = format.lineHeight,
            paragraphGapMultiplier = format.paragraphGap,
            imageSizeMultiplier = format.imageSize,
            hideImages = prefs.hideImages,
            horizontalMarginMultiplier = format.horizontalMargin,
            verticalMarginMultiplier = format.verticalMargin,
            fontFamily = activeFont,
            fontWeight = format.fontWeight,
            letterSpacing = format.letterSpacing,
            textAlign = format.textAlign,
            bookReplacementPreferences = bookReplacementPreferences,
            bookReplacementFileId = bookId,
            activeHighlightPalette = highlightPalette.colors,
            onOpenPaletteManager = highlightPalette::open,
            isPageTurnAnimationEnabled = prefs.isPageTurnAnimationEnabled && !motionPolicy.eInk,
            ttsHighlightInfo = activePlaybackFragment,
            wordAtPlayback = if (highlightWords && mediaOverlayFragment == null) {
                remember(liveSpeech) { playbackWordReader(liveSpeech) }
            } else null,
            speechChapter = if (mediaOverlayFragment == null) ttsState.chapterIndex else overlaySource,
            activeTextureId = activeTextureId,
            activeTextureAlpha = activeTextureAlpha,
            initialChapterIndexInBook = { lastKnownLocator?.chapterIndex },
            fallbackLocatorForReconfiguration = {
                navigation.paginatedReconfigurationAnchor ?: lastKnownLocator
            },
            explicitNavigationAnchor = paginatedExplicitNavigationAnchor,
            explicitNavigationEpoch = paginatedExplicitNavigationEpoch,
            isExternalNavigationInProgress = navigation.isNavigatingToPosition || navigation.isNavigatingByToc,
            onReconfigurationAnchorCaptured = { locator ->
                layoutSession.leave(locator)
                navigation.paginatedReconfigurationAnchor = locator
                lastKnownLocator = locator
            },
            onReconfigurationRestoreActiveChanged = { isActive ->
                navigation.isPaginatedReconfigurationRestoring = isActive
                if (!isActive) {
                    navigation.paginatedReconfigurationAnchor = null
                }
            },
            modifier = Modifier.alpha(if (isPagerInitialized && !navigation.isPaginatedReconfigurationRestoring) 1f else 0f),
            onPaginatorReady = { newPaginator ->
                layoutSession.attach(newPaginator, lastKnownLocator, paged = true)
            },
            onTap = { tapOffset ->
                Timber.d("PaginatedReaderScreen onTap called with offset: $tapOffset")

                val action = EpubPageTap.resolve(
                    x = tapOffset?.x,
                    width = constraints.maxWidth,
                    enabled = prefs.tapToNavigateEnabled,
                    rightToLeft = prefs.rightToLeftPagination,
                )
                if (action == EpubPageTap.Controls) focusManager.clearFocus()
                if (volumeNavigationEnabled(prefs.volumeScrollEnabled, searchSession.state.isSearchActive)) {
                    containerFocusRequester.requestFocus()
                }
                if (action == EpubPageTap.Controls) {
                    if (showBars || navigation.showFormatAdjustmentBars) {
                        showBars = false
                        navigation.showFormatAdjustmentBars = false
                    } else {
                        searchSession.resumeMatch(paginatedPagerState.settledPage)
                        showBars = true
                    }
                } else {
                    scope.launch {
                        val restoring = navigation.isPaginatedReconfigurationRestoring
                        if (!canTurnPaginatedPage(isPagerInitialized, restoring)) return@launch
                        paginatedJump.tap(action) { target ->
                            tapHint?.onTurn(paginatedPagerState, paginatedJump, target)
                            turnReaderPage(target)
                        }
                    }
                }
            },
            onWordSelectedForAiDefinition = onDictionaryLookup,
            onTranslate = onTranslateLookup,
            onSearch = onSearchLookup,
            onStartTtsFromSelection = { cfi, offset ->
                startTtsFromSelectionPaginated(cfi, offset, null)
            },
            userHighlights = highlights.nearby { currentChapterInPaginatedMode() },
            onHighlightCreated = { cfi, text, token, locator, style ->
                highlights.create(cfi, text, token, locator, style, currentChapterInPaginatedMode() ?: 0)
            },
            onHighlightRecolored = highlights::recolor,
            onHighlightDeleted = highlights::delete,
            onNoteRequested = navigation::requestHighlightNote,
            onFootnoteRequested = { html ->
                navigation.activeFootnoteHtml = html
            },
            onInternalLinkNavigated = { targetPageIndex, targetLocatorFromLink ->
                val currentLocator = viewport.currentEpubJumpLocator()
                val bookPaginator = paginator as? BookPaginator
                val targetChapter = targetLocatorFromLink?.chapterIndex
                    ?: bookPaginator?.findChapterIndexForPage(targetPageIndex)
                val targetLocator = targetLocatorFromLink ?: bookPaginator?.getLocatorForPage(targetPageIndex)
                val navigationEpoch = System.currentTimeMillis()
                paginatedExplicitNavigationEpoch = navigationEpoch
                paginatedExplicitNavigationAnchor = targetLocator
                Timber.tag(TAG_STABLE_PAGE_NAV).d(
                    "internal_link_target targetPage=$targetPageIndex targetChapter=$targetChapter anchor=$targetLocator epoch=$navigationEpoch"
                )
                if (targetLocator != null) {
                    lastKnownLocator = targetLocator
                }
                bookPaginator?.onUserScrolledTo(targetPageIndex)
                viewport.paginatedJumpLocatorForPage(targetPageIndex, targetLocator, targetChapter, false)?.let { recordEpubJump(it, currentLocator) }
            },
            chapterHighlightIndexes = chapterHighlightIndexes
        )
        if (isPagerInitialized) {
            EpubReflowOverlay(
                restoring = navigation.isPaginatedReconfigurationRestoring,
                background = effectiveBg,
                foreground = effectiveText
            )
        } else {
            // Alpha alone leaves the hidden pager draggable.
            Box(
                modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                },
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.foundation.layout.Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    PaginationStatus((paginator as? BookPaginator)?.paginationProgress, showBars)
                }
            }
        }
    }
}
