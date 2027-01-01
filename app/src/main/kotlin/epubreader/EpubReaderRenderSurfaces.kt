package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.ChapterHighlightIndexes
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.NativeVerticalLocation
import io.github.fpqc.doxa.paginatedreader.OverviewChrome
import io.github.fpqc.doxa.paginatedreader.rememberChapterHighlightIndexes
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderLocator as SharedReaderLocator
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import io.github.fpqc.doxa.tts.TtsPlaybackManager
import kotlinx.coroutines.CoroutineScope

/** One capture for the reader state passed through the drawer and scaffold content lambdas. */
internal class EpubRenderState(
    val bookReplacementPreferencesState: MutableState<ReaderBookReplacementPreferences>,
    val currentChapterIndexState: MutableState<Int>,
    val highlightPalette: EpubHighlightPalette,
    val currentRenderModeState: MutableState<RenderMode>,
    val layoutSession: EpubLayoutSession,
    val lastKnownLocatorState: MutableState<Locator?>,
    val nativeVerticalCurrentPageState: MutableState<Int>,
    val nativeVerticalLocationState: MutableState<NativeVerticalLocation?>,
    val nativeVerticalProgressState: MutableState<Float>,
    val nativeVerticalTotalPagesState: MutableState<Int>,
    val paginatedExplicitNavigationAnchorState: MutableState<Locator?>,
    val paginatedExplicitNavigationEpochState: MutableState<Long>,
    val showBarsState: MutableState<Boolean>,
)

/** Values shared by both renderers for this composition. Keep scroll machinery,
 * pager experiments, turn hints and overview capture in their own branch. */
internal class EpubSurfaceContent(
    val activeTextureAlpha: Float,
    val activeTextureId: String?,
    val bookId: String,
    val containerFocusRequester: FocusRequester,
    val effectiveBg: Color,
    val effectiveText: Color,
    val focusManager: FocusManager,
    val format: FormatSettings,
    val pageInfoBarHeight: Dp,
    val prefs: EpubReaderReadingPrefsState,
    val readerCacheBookId: String,
    val motionPolicy: ReaderMotionPolicy,
    val navigation: EpubReaderNavigationState,
    val searchSession: EpubSearchSession,
    val overlaySource: Int?,
    val epubBook: EpubBook,
    val isDarkTheme: Boolean,
    val ttsState: TtsPlaybackManager.TtsState,
    val mediaOverlayFragment: SharedPlaybackFragment?,
    val currentEpubJumpLocator: () -> SharedReaderLocator?,
    val paginatedJumpLocatorForPageFn: (Int, Locator?, Int?, Boolean) -> SharedReaderLocator?,
    val recordEpubJump: (SharedReaderLocator?, SharedReaderLocator?) -> Unit,
    val onSyncToChunk: ((String, Int, Int) -> Unit)?,
    val startTtsFromSelectionPaginated: (String, Int, Int?) -> Unit,
    val onSearchLookup: (String) -> Unit,
    val onTranslateLookup: (String) -> Unit,
    val onDictionaryLookup: (String) -> Unit,
    val activeFont: FontFamily,
    val highlights: EpubSurfaceHighlights,
    val chapterHighlightIndexes: ChapterHighlightIndexes,
    val activePlaybackFragment: SharedPlaybackFragment?,
)

@Composable
internal fun EpubRenderState.EpubReaderRenderSurfaces(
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
    currentEpubJumpLocator: () -> SharedReaderLocator?,
    paginatedJumpLocatorForPageFn: (Int, Locator?, Int?, Boolean) -> SharedReaderLocator?,
    recordEpubJump: (SharedReaderLocator?, SharedReaderLocator?) -> Unit,
    overviewChrome: OverviewChrome,
    paginatedJump: PaginatedJump,
    verticalPreview: EpubOverviewReturn? = null,
    captureOverviewPage: @Composable (Int) -> Modifier = { Modifier },
    spreadLabel: (@Composable (Int, Dp) -> Unit)?,
    bookmarkCorner: @Composable (Int) -> Unit = {},
    onOverviewPageSelected: ((Int) -> Unit)?,
    turnReaderPage: suspend (Int) -> Unit,
    onSyncToChunk: ((String, Int, Int) -> Unit)?,
    startTtsFromSelectionPaginated: (String, Int, Int?) -> Unit,
    onSearchLookup: (String) -> Unit,
    onTranslateLookup: (String) -> Unit,
    onDictionaryLookup: (String) -> Unit,
) {
    val assets = androidx.compose.ui.platform.LocalContext.current.assets
    val activeFont = remember(format.font, format.customPath, assets) {
        getComposeFontFamily(format.font, format.customPath, assets)
    }
    val highlights = remember(userHighlights, navigation) { EpubSurfaceHighlights(userHighlights, navigation) }
    val paginator by layoutSession.paginatorState
    // Resolve legacy text-only highlights against whole chapters for both modes.
    val chapterHighlightIndexes = rememberChapterHighlightIndexes(
        highlights = userHighlights,
        chapterBlocks = { chapterIndex -> paginator?.getChapterTextBlocks(chapterIndex) },
        onHighlightsRepaired = highlights::repair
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

    val content = EpubSurfaceContent(
        activeTextureAlpha = activeTextureAlpha,
        activeTextureId = activeTextureId,
        bookId = bookId,
        containerFocusRequester = containerFocusRequester,
        effectiveBg = effectiveBg,
        effectiveText = effectiveText,
        focusManager = focusManager,
        format = format,
        pageInfoBarHeight = pageInfoBarHeight,
        prefs = prefs,
        readerCacheBookId = readerCacheBookId,
        motionPolicy = motionPolicy,
        navigation = navigation,
        searchSession = searchSession,
        overlaySource = overlaySource,
        epubBook = epubBook,
        isDarkTheme = isDarkTheme,
        ttsState = ttsState,
        mediaOverlayFragment = mediaOverlayFragment,
        currentEpubJumpLocator = currentEpubJumpLocator,
        paginatedJumpLocatorForPageFn = paginatedJumpLocatorForPageFn,
        recordEpubJump = recordEpubJump,
        onSyncToChunk = onSyncToChunk,
        startTtsFromSelectionPaginated = startTtsFromSelectionPaginated,
        onSearchLookup = onSearchLookup,
        onTranslateLookup = onTranslateLookup,
        onDictionaryLookup = onDictionaryLookup,
        activeFont = activeFont,
        highlights = highlights,
        chapterHighlightIndexes = chapterHighlightIndexes,
        activePlaybackFragment = activePlaybackFragment,
    )
    when (currentRenderModeState.value) {
        RenderMode.VERTICAL_SCROLL -> EpubVerticalSurface(
            content,
            chapters, verticalScrollRequests, onBrowse, speechBook,
            verticalPreview,
        )
        RenderMode.PAGINATED -> EpubPaginatedSurface(
            content,
            scope, paginatedPagerState, currentChapterInPaginatedMode, liveSpeech,
            highlightWords, overviewChrome, paginatedJump, captureOverviewPage,
            spreadLabel, bookmarkCorner, onOverviewPageSelected, turnReaderPage,
        )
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
