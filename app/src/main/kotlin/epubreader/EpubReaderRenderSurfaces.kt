// EpubReaderRenderSurfaces.kt
//
// Reader render surfaces extracted from EpubReaderHost's scaffold content
// closure. The monolithic closure compiled into an ART-hostile method that
// some verifiers reject at class load (VerifyError). State objects created in
// the host are passed in and re-delegated locally so the moved body keeps its
// original spelling.
package io.github.fpqc.doxa.epubreader


import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import io.github.fpqc.doxa.shared.ui.SharedReaderEpubBottomBarHeight
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.BuildConfig
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.IPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.NativeVerticalLocation
import io.github.fpqc.doxa.paginatedreader.NativeVerticalReaderScreen
import io.github.fpqc.doxa.paginatedreader.PaginatedReaderScreen
import io.github.fpqc.doxa.paginatedreader.rememberChapterHighlightIndexes
import io.github.fpqc.doxa.paginatedreader.locatorForPersistence
import io.github.fpqc.doxa.shared.LocalEInkDisplay
import io.github.fpqc.doxa.shared.LocalEInkDisplayController
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import io.github.fpqc.doxa.tts.TtsPlaybackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

private const val TAG_LINK_NAV = "LINK_NAV"
private const val TAG_VERTICAL_JITTER = "EpubVerticalJitter"
private const val TAG_STABLE_PAGE_NAV = "StablePageNav"
private const val TAG_PAGINATED_HIGHLIGHT_DIAG = "PaginatedHighlightDiag"
private val IMAGE_TAG_COUNT_REGEX = Regex("""(?i)<img\b""")

/** One capture for the reader state passed through the drawer and scaffold content lambdas. */
internal class EpubRenderState(
    val bookReplacementPreferencesState: MutableState<ReaderBookReplacementPreferences>,
    val currentChapterIndexState: MutableState<Int>,
    val highlightPalette: EpubHighlightPalette,
    val currentRenderModeState: MutableState<RenderMode>,
    val isPagerInitializedState: MutableState<Boolean>,
    val lastKnownLocatorState: MutableState<Locator?>,
    val nativeVerticalCurrentPageState: MutableState<Int>,
    val nativeVerticalLocationState: MutableState<NativeVerticalLocation?>,
    val nativeVerticalProgressState: MutableState<Float>,
    val nativeVerticalTotalPagesState: MutableState<Int>,
    val paginatedExplicitNavigationAnchorState: MutableState<Locator?>,
    val paginatedExplicitNavigationEpochState: MutableState<Long>,
    val paginatorState: MutableState<IPaginator?>,
    val showBarsState: MutableState<Boolean>,
    val showDictionaryUpsellDialogState: MutableState<Boolean>,
)

@Suppress("UNUSED_PARAMETER", "LargeClass", "UnusedVariable")
@Composable
internal fun EpubRenderState.EpubReaderRenderSurfaces(
    landing: SourceLanding,
    activeTextureAlpha: Float,
    activeTextureId: String?,
    bookId: String,
    chapters: List<EpubChapter>,
    containerFocusRequester: FocusRequester,
    effectiveBg: Color,
    effectiveText: Color,
    focusManager: FocusManager,
    format: FormatSettings,
    pageInfoBarHeight: Dp,
    prefs: EpubReaderReadingPrefsState,
    readerCacheBookId: String,
    scope: CoroutineScope,
    verticalScrollRequests: EpubReaderVerticalScrollRequests,
    motionPolicy: ReaderMotionPolicy,
    navigation: EpubReaderNavigationState,
    searchSession: EpubSearchSession,
    onBrowse: () -> Unit,
    speechBook: ReaderSpeechBook?,
    overlaySource: Int?,
    paginatedPagerState: PagerState,
    userHighlights: SnapshotStateList<UserHighlight>,
    epubBook: EpubBook,
    isDarkTheme: Boolean,
    isProUser: Boolean,
    currentChapterInPaginatedMode: () -> Int?,
    ttsState: TtsPlaybackManager.TtsState,
    liveSpeech: androidx.compose.runtime.State<TtsPlaybackManager.TtsState>,
    /**
     * The fragment media overlay narration is currently speaking, when a narrated book is playing.
     *
     * Folded into the same parameter the surfaces already paint read-aloud with instead of adding
     * a second one: arbitration stops one engine when the other starts, so there is never more than
     * one live position, and the band inherits read-aloud's paint-only, never-tappable semantics.
     */
    highlightWords: Boolean = false,
    mediaOverlayFragment: SharedPlaybackFragment? = null,
    currentEpubJumpLocatorFn: () -> SharedReaderLocator?,
    paginatedJumpLocatorForPageFn: (Int, Locator?, Int?, Boolean) -> SharedReaderLocator?,
    recordEpubJumpFn: (SharedReaderLocator?, SharedReaderLocator?) -> Unit,
    bottomToolbarEmpty: Boolean,
    paginatedJump: PaginatedJump,
    verticalPreview: EpubOverviewReturn? = null,
    captureOverviewPage: @Composable (Int) -> Modifier = { Modifier },
    bookmarkCorner: @Composable (Int) -> Unit = {},
    onOverviewPageSelected: ((Int) -> Unit)?,
    turnReaderPage: suspend (Int) -> Unit,
    onSyncToChunk: ((String, Int, Int) -> Unit)?,
    startTtsFromSelectionPaginatedFn: (String, Int, Int?) -> Unit,
    onSearchLookupFn: (String)->Unit,
    onTranslateLookupFn: (String)->Unit,
    onDictionaryLookupFn: (String)->Unit,
    onHighlightColorChangeFn: (UserHighlight, Int) -> Unit,
    onHighlightStyleChangeFn: (UserHighlight, HighlightStyle) -> Unit,
    runRecapFn: (Int, Int) -> Unit,
) {
    val assets = androidx.compose.ui.platform.LocalContext.current.assets
    val activeFont = remember(format.font, format.customPath, assets) {
        getComposeFontFamily(format.font, format.customPath, assets)
    }
    var bookReplacementPreferences by bookReplacementPreferencesState
    var currentChapterIndex by currentChapterIndexState
    var currentRenderMode by currentRenderModeState
    var isPagerInitialized by isPagerInitializedState
    val eInkProfile = LocalEInkDisplay.current
    // The schedule is only as long as the panel can honour it: a device with no refresh
    // driver installs nothing, so the interval stays 0 and nothing is requested here.
    val eInkController = LocalEInkDisplayController.current
    // Only a build with a panel driver has anything to ask for, so a build without one
    // never schedules a refresh it could not service.
    val eInkRefreshInterval =
        if (eInkProfile.enabled && eInkController.fullRefreshAvailable) eInkProfile.ghostRefreshIntervalPages else 0
    val eInkTurns = remember { mutableIntStateOf(0) }
    var eInkTurnsAtLastRefresh by remember { mutableIntStateOf(0) }
    // A page turn is a viewport-sized scroll; a running count of the viewport height the
    // reader has passed is what separates "turned a page" from "scrolled a line".
    var eInkScrollBucket by remember(eInkProfile.enabled) { mutableIntStateOf(0) }
    var lastKnownLocator by lastKnownLocatorState
    var nativeVerticalCurrentPage by nativeVerticalCurrentPageState
    var nativeVerticalLocation by nativeVerticalLocationState
    var nativeVerticalProgress by nativeVerticalProgressState
    var nativeVerticalTotalPages by nativeVerticalTotalPagesState
    var paginatedExplicitNavigationAnchor by paginatedExplicitNavigationAnchorState
    var paginatedExplicitNavigationEpoch by paginatedExplicitNavigationEpochState
    var paginator by paginatorState
    val searchState = searchSession.state
    var showBars by showBarsState
    var showDictionaryUpsellDialog by showDictionaryUpsellDialogState
    fun currentEpubJumpLocator() = currentEpubJumpLocatorFn()
    fun paginatedJumpLocatorForPage(pageIndex: Int, targetLocator: Locator? = null, fallbackChapterIndex: Int? = null, allowPageFallback: Boolean = false) = paginatedJumpLocatorForPageFn(pageIndex, targetLocator, fallbackChapterIndex, allowPageFallback)
    fun recordEpubJump(target: SharedReaderLocator?, currentLocator: SharedReaderLocator? = currentEpubJumpLocator()) = recordEpubJumpFn(target, currentLocator)
    fun startTtsFromSelectionPaginated(baseCfi: String, startOffset: Int, chapterIndexOverride: Int? = null) = startTtsFromSelectionPaginatedFn(baseCfi, startOffset, chapterIndexOverride)
    val onSearchLookup: (String)->Unit = { p0 -> onSearchLookupFn(p0) }
    val onTranslateLookup: (String)->Unit = { p0 -> onTranslateLookupFn(p0) }
    val onDictionaryLookup: (String)->Unit = { p0 -> onDictionaryLookupFn(p0) }
    val runRecap: (Int, Int) -> Unit = { p0, p1 -> runRecapFn(p0, p1) }

    /**
     * Writes back locators that a paginated surface corrected in place.
     *
     * A highlight stored before the reader had a usable coordinate space points at the wrong place,
     * and only the chapter's own text can say where. The surfaces decide *what* the correction is;
     * this applies it to the live list, which is what gets persisted, so the correction survives the
     * book being closed. Entries are replaced by id and only when they actually differ, so a
     * no-op pass does not mark every highlight dirty.
     */
    val onHighlightsRepaired: (List<UserHighlight>) -> Unit = { repaired ->
        var changed = false
        repaired.forEach { updated ->
            val index = userHighlights.indexOfFirst { it.id == updated.id }
            if (index >= 0 && userHighlights[index] != updated) {
                userHighlights[index] = updated
                changed = true
            }
        }
        if (changed) {
            Timber.tag("HighlightDiag").d(
                "repair_applied highlights=${userHighlights.size}"
            )
        }
    }

    /**
     * Recolours/restyles a highlight that already exists, by id, for the native surfaces.
     *
     * Editing a selection inside an existing highlight must preserve its identity and note.
     */
    val onHighlightRecolored: (String, Int, HighlightStyle) -> Unit = { highlightId, colorArgb, style ->
        val existing = userHighlights.firstOrNull { it.id == highlightId }
        if (existing == null) {
            Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).w(
                "recolor_miss highlightId=$highlightId colorArgb=$colorArgb totalCount=${userHighlights.size}"
            )
        } else {
            Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                "recolor_applied highlightId=$highlightId colorArgb=$colorArgb style=${style.id} " +
                    "totalCount=${userHighlights.size} cfi=${existing.cfi}"
            )
            onHighlightColorChangeFn(existing, colorArgb)
            if (existing.style != style) onHighlightStyleChangeFn(existing, style)
        }
    }

    // Resolve legacy text-only highlights against whole chapters for both modes.
    val chapterHighlightIndexes = rememberChapterHighlightIndexes(
        highlights = userHighlights,
        chapterBlocks = { chapterIndex -> paginator?.getChapterTextBlocks(chapterIndex) },
        onHighlightsRepaired = onHighlightsRepaired
    )

    // The one live playback band, shared by every surface below. A media overlay wins when it has
    // one, because it is the engine that is actually playing — read-aloud was stopped when it
    // started and its last chunk is history, not a position.
    val speechBand = SharedPlaybackFragment.ofLength(
        blockCfi = ttsState.sourceCfi,
        startAbs = ttsState.startOffsetInSource,
        length = ttsState.currentText?.length ?: 0
    ).takeIf { ttsState.currentText != null && ttsState.sourceCfi != null && ttsState.startOffsetInSource != -1 }

    val activePlaybackFragment = mediaOverlayFragment ?: if (highlightWords) {
        speechBand?.withWord(ttsState.currentWordSourceCfi, ttsState.currentWordStartOffset, ttsState.currentWordEndOffset)
    } else speechBand

                when (currentRenderMode) {
                    RenderMode.VERTICAL_SCROLL -> {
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
                                    initialLocator = lastKnownLocator,
                                    initialPageIndexInBook = nativeVerticalCurrentPage,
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
                                        landing.attach((newPaginator as? BookPaginator)?.layoutSources, lastKnownLocator)
                                        paginator = newPaginator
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
                                        if (prefs.volumeScrollEnabled && !searchState.isSearchActive) {
                                            containerFocusRequester.requestFocus()
                                        }
                                        if (showBars || navigation.showFormatAdjustmentBars) {
                                            showBars = false
                                            navigation.showFormatAdjustmentBars = false
                                        } else {
                                            showBars = true
                                        }
                                    },
                                    isProUser = isProUser,
                                    isOss = !BuildConfig.IS_PRO,
                                    onShowDictionaryUpsellDialog = {
                                        showDictionaryUpsellDialog = true
                                    },
                                    onWordSelectedForAiDefinition = { text ->
                                        onDictionaryLookup(text)
                                    },
                                    onTranslate = { text ->
                                        onTranslateLookup(text)
                                    },
                                    onSearch = { text ->
                                        onSearchLookup(text)
                                    },
                                    onStartTtsFromSelection = { cfi, offset, chapterIndex ->
                                        startTtsFromSelectionPaginated(cfi, offset, chapterIndex)
                                    },
                                    userHighlights = userHighlights.filter { highlight ->
                                        highlight.chapterIndex in (currentChapterIndex - 1)..(currentChapterIndex + 1)
                                    },
                                    onHighlightCreated = { cfi, text, colorId, locator, style ->
                                        val chapterIndex = locator.chapterIndex ?: currentChapterIndex
                                        val (color, colorArgb) = highlightColorFromToken(colorId)
                                        val finalCfi = processAndAddHighlight(
                                            newCfi = cfi,
                                            newText = text,
                                            newColor = color,
                                            chapterIndex = chapterIndex,
                                            currentList = userHighlights,
                                            locator = locator.withFallbacks(
                                                chapterIndex = chapterIndex,
                                                cfi = cfi,
                                                textQuote = text
                                            ),
                                            newColorArgb = colorArgb,
                                            newStyle = style
                                        )
                                        if (navigation.pendingNoteForNewHighlight) {
                                            navigation.requestHighlightNote(userHighlights.last())
                                        }
                                    },
                                    onHighlightRecolored = onHighlightRecolored,
                                    onNoteRequested = navigation::requestHighlightNote,
                                    onFootnoteRequested = { html ->
                                        navigation.activeFootnoteHtml = html
                                    },
                                    onInternalLinkNavigated = { targetPageIndex, targetLocatorFromLink ->
                                        val currentLocator = currentEpubJumpLocator()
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
                                        paginatedJumpLocatorForPage(
                                            pageIndex = targetPageIndex,
                                            targetLocator = targetLocator,
                                            fallbackChapterIndex = targetChapter
                                        )?.let { recordEpubJump(it, currentLocator) }
                                    },
                                    onHighlightDeleted = { cfi ->
                                        userHighlights.find { it.cfi == cfi }?.let { userHighlights.remove(it) }
                                    },
                                )
                            }
                        }
                    }

                    RenderMode.PAGINATED -> {
                        val tapHint = if (BuildConfig.BUILD_TYPE == "fastRelease") rememberPageTurnHint() else null
                        // Center the preview in the reclaimed space without remeasuring the reading page.
                        val overviewOffset by animateDpAsState(
                            if (bottomToolbarEmpty && onOverviewPageSelected != null)
                                SharedReaderEpubBottomBarHeight / 2 else 0.dp,
                            animationSpec = tween(motionPolicy.durationMillis(220)),
                            label = "Overview vertical position"
                        )
                        val pageInfoReserve = if (
                            shouldReserveEpubPageInfoBarSpace(prefs.pageInfoMode, showBars, false)
                        ) pageInfoBarHeight else 0.dp
                        val contentTopPadding = if (prefs.pageInfoPosition == PageInfoPosition.TOP) pageInfoReserve else 0.dp
                        val contentBottomPadding = if (prefs.pageInfoPosition == PageInfoPosition.BOTTOM) pageInfoReserve else 0.dp
                        // Chrome paints over the page. Reserving its height in the page
                        // box left a blank band above every page, even with chrome
                        // hidden, so the pager keeps the full page height and the
                        // transient chrome simply draws on top. Page position and page
                        // breaks stay fixed when chrome toggles.
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = contentTopPadding)
                                .padding(bottom = contentBottomPadding)
                                .offset { IntOffset(0, overviewOffset.roundToPx()) }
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
                                    landing.leave(locator)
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
                                    landing.attach((newPaginator as? BookPaginator)?.layoutSources, lastKnownLocator, freshPager = isPagerInitialized)
                                    paginator = newPaginator
                                },
                                onTap = { tapOffset ->
                                    Timber.d("PaginatedReaderScreen onTap called with offset: $tapOffset")

                                    if (prefs.volumeScrollEnabled) {
                                        containerFocusRequester.requestFocus()
                                    }

                                    val action = EpubPageTap.resolve(
                                        x = tapOffset?.x,
                                        width = constraints.maxWidth,
                                        enabled = prefs.tapToNavigateEnabled,
                                        rightToLeft = prefs.rightToLeftPagination,
                                    )
                                    if (action == EpubPageTap.Controls) {
                                        focusManager.clearFocus()
                                        if (prefs.volumeScrollEnabled) containerFocusRequester.requestFocus()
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
                                isProUser = isProUser,
                                isOss = !BuildConfig.IS_PRO,
                                onShowDictionaryUpsellDialog = {
                                    showDictionaryUpsellDialog = true
                                },
                                onWordSelectedForAiDefinition = { text ->
                                    onDictionaryLookup(text)
                                },
                                onTranslate = { text ->
                                    onTranslateLookup(text)
                                },
                                onSearch = { text ->
                                    onSearchLookup(text)
                                },
                                onStartTtsFromSelection = { cfi, offset ->
                                    startTtsFromSelectionPaginated(cfi, offset)
                                },
                                userHighlights = userHighlights.filter { highlight ->
                                    val currentChapter = currentChapterInPaginatedMode() ?: return@filter false
                                    highlight.chapterIndex in (currentChapter - 1)..(currentChapter + 1)
                                },
                                onHighlightCreated = { cfi, text, colorId, locator, style ->
                                    val chapterIndex = locator.chapterIndex ?: currentChapterInPaginatedMode() ?: 0
                                    Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                                        "persist_request cfi=$cfi colorId=$colorId chapter=$chapterIndex " +
                                            "existingCount=${userHighlights.size} textLen=${text.length} " +
                                            "text='${epubHighlightDiagSnippet(text)}'"
                                    )
                                    Timber.d("EpubReaderScreen: onHighlightCreated. CFI: $cfi")
                                    val (color, colorArgb) = highlightColorFromToken(colorId)
                                    val finalCfi = processAndAddHighlight(
                                        newCfi = cfi,
                                        newText = text,
                                        newColor = color,
                                        chapterIndex = chapterIndex,
                                        currentList = userHighlights,
                                        locator = locator.withFallbacks(
                                            chapterIndex = chapterIndex,
                                            cfi = cfi,
                                            textQuote = text
                                        ),
                                        newColorArgb = colorArgb,
                                        newStyle = style
                                    )
                                    val savedHighlight = userHighlights.lastOrNull {
                                        it.chapterIndex == chapterIndex && it.cfi == finalCfi
                                    }
                                    Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                                        "persist_result finalCfi=$finalCfi chapter=$chapterIndex " +
                                            "savedId=${savedHighlight?.id} totalCount=${userHighlights.size} " +
                                            "matchingCfiCount=${userHighlights.count { it.chapterIndex == chapterIndex && it.cfi == finalCfi }} " +
                                            "locatorStart=${savedHighlight?.locator?.startOffset} " +
                                            "locatorEnd=${savedHighlight?.locator?.endOffset} " +
                                            "locatorPage=${savedHighlight?.locator?.pageIndex} " +
                                            "locatorCfi=${savedHighlight?.locator?.cfi}"
                                    )
                                    if (navigation.pendingNoteForNewHighlight) {
                                        navigation.requestHighlightNote(userHighlights.last())
                                    }
                                },
                                onHighlightRecolored = onHighlightRecolored,
                                onNoteRequested = navigation::requestHighlightNote,
                                onFootnoteRequested = { html ->
                                    navigation.activeFootnoteHtml = html
                                },
                                onInternalLinkNavigated = { targetPageIndex, targetLocatorFromLink ->
                                    val currentLocator = currentEpubJumpLocator()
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
                                    paginatedJumpLocatorForPage(
                                        pageIndex = targetPageIndex,
                                        targetLocator = targetLocator,
                                        fallbackChapterIndex = targetChapter
                                    )?.let { recordEpubJump(it, currentLocator) }
                                },
                                onHighlightDeleted = { cfi ->
                                    val beforeCount = userHighlights.size
                                    val toRemove = userHighlights.find { it.cfi == cfi }
                                    if (toRemove != null) {
                                        Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                                            "delete_request cfi=$cfi matchedId=${toRemove.id} " +
                                                "matchedChapter=${toRemove.chapterIndex} beforeCount=$beforeCount " +
                                                "locatorStart=${toRemove.locator.startOffset} " +
                                                "locatorEnd=${toRemove.locator.endOffset}"
                                        )
                                        userHighlights.remove(toRemove)
                                        Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).d(
                                            "delete_result cfi=$cfi removedId=${toRemove.id} " +
                                                "afterCount=${userHighlights.size}"
                                        )
                                    } else {
                                        Timber.tag(TAG_PAGINATED_HIGHLIGHT_DIAG).w(
                                            "delete_request cfi=$cfi matchedId=null beforeCount=$beforeCount"
                                        )
                                    }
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
                }
}

@Composable
internal fun paginationLabel(progress: io.github.fpqc.doxa.paginatedreader.PaginationProgress?): String {
    val label = stringResource(R.string.paginating_stream)
    val percent = remember(progress) { androidx.compose.runtime.derivedStateOf { progress?.percent } }.value
    return if (percent == null) label else "$label ($percent%)"
}

@Composable
internal fun PaginationStatus(progress: io.github.fpqc.doxa.paginatedreader.PaginationProgress?, showBar: Boolean) {
    val message = when {
        progress == null || !progress.started -> R.string.preparing_stream
        progress.fraction >= 1f -> R.string.loading_page
        else -> R.string.paginating_stream
    }
    Text(if (message == R.string.paginating_stream) paginationLabel(progress) else stringResource(message),
        Modifier.padding(bottom = 12.dp))
    if (showBar && message == R.string.paginating_stream && progress != null) {
        LinearProgressIndicator(progress = { progress.fraction })
    }
}
