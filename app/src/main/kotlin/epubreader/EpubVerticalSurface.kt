package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.NativeVerticalReaderScreen
import io.github.fpqc.doxa.paginatedreader.locatorForPersistence

@Composable
internal fun EpubRenderState.EpubVerticalSurface(
    content: EpubSurfaceContent,
    chapters: List<EpubChapter>,
    verticalScrollRequests: EpubReaderVerticalScrollRequests,
    onBrowse: () -> Unit,
    speechBook: ReaderSpeechBook?,
    verticalPreview: EpubOverviewReturn?,
) = with(content) {
    val bookReplacementPreferences by bookReplacementPreferencesState
    var currentChapterIndex by currentChapterIndexState
    val landing = layoutSession.landing
    var lastKnownLocator by lastKnownLocatorState
    var nativeVerticalCurrentPage by nativeVerticalCurrentPageState
    var nativeVerticalLocation by nativeVerticalLocationState
    var nativeVerticalProgress by nativeVerticalProgressState
    var nativeVerticalTotalPages by nativeVerticalTotalPagesState
    val paginator by layoutSession.paginatorState
    val searchState = searchSession.state
    var showBars by showBarsState
    val pageInfoReserve = if (shouldReserveEpubPageInfoBarSpace(prefs.pageInfoMode, showBars, true)) pageInfoBarHeight else 0.dp
    val contentTopPadding = if (prefs.pageInfoPosition == PageInfoPosition.TOP) pageInfoReserve else 0.dp
    val contentBottomPadding = if (prefs.pageInfoPosition == PageInfoPosition.BOTTOM) pageInfoReserve else 0.dp

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = contentTopPadding)
            .padding(bottom = contentBottomPadding)
            .then(androidx.compose.runtime.key(verticalPreview) { verticalPreview?.capture() ?: Modifier })
            .testTag("ReaderContainer")
    ) {
        if (chapters.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.no_chapters_available))
            }
        } else {
            NativeVerticalReaderScreen(
                landing = landing,
                onLanded = { target ->
                    lastKnownLocator = target
                    verticalScrollRequests.nativeEntry = NativeEntry(target)
                },
                onSyncToChunk = onSyncToChunk,
                syncScrollWhilePlaying = onSyncToChunk != null && !showBars && ttsState.isPlaying,
                book = epubBook,
                bookId = readerCacheBookId,
                isDarkTheme = isDarkTheme,
                effectiveBg = effectiveBg,
                effectiveText = effectiveText,
                searchMark = searchSession.mark,
                searchJump = searchSession.verticalJump,
                visibleSpeech = { speechBook?.visible(it) },
                onSearchDrag = { onBrowse(); searchSession.interrupt() },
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
                chapterHighlightIndexes = chapterHighlightIndexes,
                ttsHighlightInfo = activePlaybackFragment,
                speechSource = if (mediaOverlayFragment == null) ttsState.chapterIndex else overlaySource,
                activeTextureId = activeTextureId,
                activeTextureAlpha = activeTextureAlpha,
                openingLocator = lastKnownLocatorState,
                openingPage = nativeVerticalCurrentPageState,
                scrollRequestPage = verticalScrollRequests.nativeVerticalScrollRequest,
                scrollRequestPageAnimated = motionPolicy.animationsEnabled,
                scrollRequestLocator = verticalScrollRequests.nativeVerticalLocatorScrollRequest,
                scrollRequestLocatorId = verticalScrollRequests.nativeVerticalLocatorScrollRequestId,
                scrollRequestLocatorKeepVisible = verticalScrollRequests.nativeVerticalLocatorScrollKeepVisible,
                scrollRequestLocatorAnimated = motionPolicy.animationsEnabled,
                scrollRequestProgressPercent = verticalScrollRequests.nativeVerticalProgressScrollRequest,
                scrollRequestProgressId = verticalScrollRequests.nativeVerticalProgressScrollRequestId,
                scrollDeltaRequest = verticalScrollRequests.nativeVerticalScrollDeltaRequest,
                scrollDeltaRequestId = verticalScrollRequests.nativeVerticalScrollDeltaRequestId,
                scrollDeltaRequestAnimated = verticalScrollRequests.nativeVerticalScrollDeltaAnimated,
                onScrollRequestConsumed = { verticalScrollRequests.nativeVerticalScrollRequest = null },
                onScrollLocatorRequestConsumed = {
                    verticalScrollRequests.nativeVerticalLocatorScrollRequest = null
                    verticalScrollRequests.nativeVerticalLocatorScrollKeepVisible = false
                },
                onScrollProgressRequestConsumed = { verticalScrollRequests.nativeVerticalProgressScrollRequest = null },
                onScrollDeltaConsumed = { verticalScrollRequests.nativeVerticalScrollDeltaRequest = null },
                modifier = Modifier.fillMaxSize().onSizeChanged { verticalScrollRequests.viewportHeight = it.height },
                onPaginatorReady = { newPaginator ->
                    layoutSession.attach(newPaginator, lastKnownLocator, paged = false)
                },
                onVisiblePageChanged = { pageIndex, chapterIndex, locator ->
                    nativeVerticalCurrentPage = pageIndex
                    if (chapterIndex != null) {
                        currentChapterIndex = chapterIndex
                    }
                    if (locator != null) {
                        lastKnownLocator = locator
                    }
                },
                onProgressChanged = { pageIndex, totalPages, progressPercent ->
                    nativeVerticalCurrentPage = pageIndex
                    nativeVerticalTotalPages = totalPages
                    nativeVerticalProgress = progressPercent.coerceIn(0f, 100f)
                },
                onLocationChanged = { location ->
                    verticalScrollRequests.observeNativeViewport(location)
                    nativeVerticalLocation = location
                    location.locatorForPersistence()?.let { lastKnownLocator = it }
                },
                onTap = {
                    focusManager.clearFocus()
                    if (volumeNavigationEnabled(prefs.volumeScrollEnabled, searchState.isSearchActive)) {
                        containerFocusRequester.requestFocus()
                    }
                    if (showBars || navigation.showFormatAdjustmentBars) {
                        showBars = false
                        navigation.showFormatAdjustmentBars = false
                    } else {
                        showBars = true
                    }
                },
                onWordSelectedForAiDefinition = onDictionaryLookup,
                onTranslate = onTranslateLookup,
                onSearch = onSearchLookup,
                onStartTtsFromSelection = startTtsFromSelectionPaginated,
                userHighlights = highlights.nearby { currentChapterIndex },
                onHighlightCreated = { cfi, text, token, locator, style ->
                    highlights.create(cfi, text, token, locator, style, currentChapterIndex)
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
                    if (targetChapter != null) {
                        currentChapterIndex = targetChapter
                    }
                    if (targetLocator != null) {
                        lastKnownLocator = targetLocator
                    }
                    viewport.paginatedJumpLocatorForPage(targetPageIndex, targetLocator, targetChapter, false)?.let { recordEpubJump(it, currentLocator) }
                },
            )
        }
    }
}
