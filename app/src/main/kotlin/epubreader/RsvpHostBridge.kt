package io.github.fpqc.doxa.epubreader

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.paginatedreader.RsvpBackgroundHighlight
import io.github.fpqc.doxa.paginatedreader.readerSearchTextBlocks
import io.github.fpqc.doxa.paginatedreader.toBackgroundHighlight
import io.github.fpqc.doxa.shared.reader.RsvpWord
import io.github.fpqc.doxa.tts.TtsPlaybackManager
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun resolveRsvpLaunchAnchor(
    isNativeVerticalMode: Boolean,
    paginator: BookPaginator?,
    settledSpread: Int,
    spreadToBookPage: (Int) -> Int,
    isTwoPageSpread: Boolean,
    currentVerticalLocator: () -> Locator?,
    lastKnownLocator: Locator?,
    currentChapterIndex: Int,
): Pair<Locator?, Int> {
    if (isNativeVerticalMode) {
        val locator = currentVerticalLocator() ?: lastKnownLocator
        return locator to (locator?.chapterIndex ?: currentChapterIndex)
    }
    val firstPage = spreadToBookPage(settledSpread)
    val firstLocator = paginator?.getLocatorForPage(firstPage)
    val firstHasNoText = isTwoPageSpread && paginator?.cachedPage(firstPage)?.let { page ->
        readerSearchTextBlocks(page.content).none { it.text.isNotBlank() }
    } == true
    val secondLocator = if (isTwoPageSpread && (firstLocator == null || firstHasNoText)) {
        paginator?.getLocatorForPage(firstPage + 1)
    } else null
    val locator = secondLocator ?: firstLocator ?: lastKnownLocator
    return locator to (locator?.chapterIndex ?: paginator?.findChapterIndexForPage(firstPage) ?: currentChapterIndex)
}

internal suspend fun syncReaderAfterRsvpClose(
    locator: Locator?,
    isNativeVerticalMode: Boolean,
    currentPaginator: () -> BookPaginator?,
    expectedPaginator: BookPaginator?,
    scrollPaginatedToJumpPage: suspend (Int, Locator?) -> Boolean,
    requestVerticalScroll: (Locator) -> Unit,
    saveResolvedPosition: suspend (Locator) -> Unit,
): Boolean {
    if (locator == null || expectedPaginator == null || currentPaginator() !== expectedPaginator) return false
    if (isNativeVerticalMode) {
        requestVerticalScroll(locator)
        if (currentPaginator() !== expectedPaginator) return false
        saveResolvedPosition(locator)
        return true
    }
    val page = expectedPaginator.findStablePageForLocator(locator)
        ?: expectedPaginator.findStableSpineStartPage(locator.chapterIndex)
        ?: return false
    if (currentPaginator() !== expectedPaginator) return false
    val landed = scrollPaginatedToJumpPage(page, locator)
    if (!landed || currentPaginator() !== expectedPaginator) return false
    saveResolvedPosition(locator)
    return true
}

@Composable
internal fun RsvpBackgroundFollowEffect(
    session: RsvpSession,
    isNativeVerticalMode: Boolean,
    currentPaginator: () -> BookPaginator?,
    expectedPaginator: BookPaginator?,
    currentSpread: () -> Int,
    spreadCount: () -> Int,
    bookPageToSpread: (Int) -> Int,
    turnReaderPage: suspend (Int, Boolean) -> Unit,
    scrollPaginatedToJumpPage: suspend (Int, Locator?) -> Boolean,
    requestVerticalScroll: (Locator) -> Unit,
    isFlipInFlight: () -> Boolean = { false },
) {
    val latestCurrentPaginator by rememberUpdatedState(currentPaginator)
    val latestCurrentSpread by rememberUpdatedState(currentSpread)
    val latestSpreadCount by rememberUpdatedState(spreadCount)
    val latestBookPageToSpread by rememberUpdatedState(bookPageToSpread)
    val latestTurnReaderPage by rememberUpdatedState(turnReaderPage)
    val latestScrollPaginatedToJumpPage by rememberUpdatedState(scrollPaginatedToJumpPage)
    val latestRequestVerticalScroll by rememberUpdatedState(requestVerticalScroll)
    val latestFlipInFlight by rememberUpdatedState(isFlipInFlight)

    LaunchedEffect(
        session,
        session.isOpen,
        session.isClosing,
        session.settings.backgroundTransparency > 0f,
        isNativeVerticalMode,
        expectedPaginator,
    ) {
        if (!session.isOpen || session.isClosing || session.settings.backgroundTransparency <= 0f || expectedPaginator == null) {
            return@LaunchedEffect
        }
        var lastVerticalKey: Pair<Int, Int>? = null
        snapshotFlow { session.currentWord }.conflate().collect { word ->
            if (word == null || session.isClosing || latestFlipInFlight() || latestCurrentPaginator() !== expectedPaginator) return@collect
            val locator = Locator(word.spineIndex, word.blockIndex, word.charOffset)
            if (isNativeVerticalMode) {
                val key = word.spineIndex to word.blockIndex
                if (key != lastVerticalKey) {
                    lastVerticalKey = key
                    latestRequestVerticalScroll(locator)
                    delay(450L)
                }
            } else {
                val targetPage = expectedPaginator.findStablePageForLocator(locator) ?: return@collect
                if (session.isClosing || latestCurrentPaginator() !== expectedPaginator) return@collect
                val targetSpread = latestBookPageToSpread(targetPage)
                val activeSpread = latestCurrentSpread()
                val count = latestSpreadCount()
                if (targetSpread in 0 until count && targetSpread != activeSpread) {
                    if (abs(targetSpread - activeSpread) == 1) {
                        latestTurnReaderPage(targetSpread, false)
                    } else {
                        latestScrollPaginatedToJumpPage(targetPage, locator)
                    }
                }
                delay(250L)
            }
        }
    }
}

@Stable
internal class RsvpResumeState {
    var stoppedWord by mutableStateOf<RsvpWord?>(null)
        private set
    var stoppedLocator by mutableStateOf<Locator?>(null)
        private set

    fun arm(word: RsvpWord?, locator: Locator?) {
        if (word == null && locator == null) return clear()
        stoppedWord = if (word != null && locator != null &&
            word.spineIndex == locator.chapterIndex && word.blockIndex == locator.blockIndex
        ) {
            val delta = locator.charOffset - word.charOffset
            word.copy(charOffset = locator.charOffset, charEnd = (word.charEnd + delta).coerceAtLeast(locator.charOffset))
        } else word
        stoppedLocator = locator ?: word?.let { Locator(it.spineIndex, it.blockIndex, it.charOffset) }
    }

    fun consumeForTts(): Locator? = stoppedLocator.also { clear() }

    fun clear() {
        stoppedWord = null
        stoppedLocator = null
    }

    fun activeHighlight(session: RsvpSession): RsvpBackgroundHighlight? {
        if (!session.settings.trackWordInBackground) return null
        return if (session.isOpen) session.currentWord?.toBackgroundHighlight(stopped = false)
        else stoppedWord?.toBackgroundHighlight(stopped = true)
    }
}

internal suspend fun flipPageWhileRsvpPaused(
    delta: Int,
    session: RsvpSession,
    isNativeVerticalMode: Boolean,
    paginator: BookPaginator?,
    currentSpread: () -> Int,
    spreadCount: () -> Int,
    spreadToBookPage: (Int) -> Int,
    isTwoPageSpread: Boolean,
    turnReaderPage: suspend (Int, Boolean) -> Unit,
    currentVerticalPage: () -> Int,
    verticalPageCount: () -> Int,
    scrollVerticalToPage: (Int) -> Unit,
    currentVerticalLocator: () -> Locator?,
    currentChapterIndex: () -> Int,
    onFlipInFlightChanged: (Boolean) -> Unit = {},
    targetSpreadOverride: Int? = null,
): Boolean {
    if (delta == 0 || !session.isOpen || session.isClosing || session.isPlaying || session.isLoading) return false
    val step = if (delta > 0) 1 else -1
    if (isNativeVerticalMode) {
        val count = verticalPageCount()
        if (count <= 0) return false
        val activePage = currentVerticalPage()
        val targetPage = (activePage + step).coerceIn(0, count - 1)
        if (targetPage == activePage) return false
        onFlipInFlightChanged(true)
        try {
            scrollVerticalToPage(targetPage)
            if (!session.isOpen || session.isClosing || session.isPlaying) return false
            if (paginator != null && paginator.getLocatorForPage(targetPage) == null) {
                paginator.findChapterIndexForPage(targetPage)?.let { paginator.ensureSpineItemPaginated(it) }
            }
            if (!session.isOpen || session.isClosing || session.isPlaying) return false
            val locator = paginator?.getLocatorForPage(targetPage) ?: currentVerticalLocator()
            val resolvedChapter = locator?.chapterIndex
                ?: paginator?.findChapterIndexForPage(targetPage)
                ?: currentChapterIndex()
            session.seekToAnchor(locator, resolvedChapter, direction = step)?.join()
            return true
        } finally {
            onFlipInFlightChanged(false)
        }
    } else {
        val count = spreadCount()
        if (count <= 0) return false
        val activeSpread = currentSpread()
        val targetSpread = (targetSpreadOverride ?: (activeSpread + step)).coerceIn(0, count - 1)
        if (targetSpread == activeSpread) return false
        onFlipInFlightChanged(true)
        try {
            turnReaderPage(targetSpread, false)
            if (!session.isOpen || session.isClosing || session.isPlaying) return false
            val firstBookPage = spreadToBookPage(targetSpread)
            if (paginator != null && paginator.getLocatorForPage(firstBookPage) == null) {
                paginator.findChapterIndexForPage(firstBookPage)?.let { paginator.ensureSpineItemPaginated(it) }
            }
            if (isTwoPageSpread && paginator != null && paginator.getLocatorForPage(firstBookPage + 1) == null) {
                paginator.findChapterIndexForPage(firstBookPage + 1)?.let { paginator.ensureSpineItemPaginated(it) }
            }
            if (!session.isOpen || session.isClosing || session.isPlaying) return false
            val (locator, chapter) = resolveRsvpLaunchAnchor(
                isNativeVerticalMode = false,
                paginator = paginator,
                settledSpread = targetSpread,
                spreadToBookPage = spreadToBookPage,
                isTwoPageSpread = isTwoPageSpread,
                currentVerticalLocator = currentVerticalLocator,
                lastKnownLocator = null,
                currentChapterIndex = currentChapterIndex(),
            )
            session.seekToAnchor(locator, chapter, direction = step)?.join()
            return true
        } finally {
            onFlipInFlightChanged(false)
        }
    }
}

@Stable
internal class RsvpPausedPageFlipper(
    private val session: RsvpSession,
    private val scope: CoroutineScope,
    private val isNativeVerticalMode: () -> Boolean,
    private val currentPaginator: () -> BookPaginator?,
    private val expectedPaginator: () -> BookPaginator?,
    private val currentSpread: () -> Int,
    private val spreadCount: () -> Int,
    private val spreadToBookPage: () -> (Int) -> Int,
    private val isTwoPageSpread: () -> Boolean,
    private val turnReaderPage: () -> suspend (Int, Boolean) -> Unit,
    private val currentVerticalPage: () -> Int,
    private val verticalPageCount: () -> Int,
    private val scrollVerticalToPage: () -> (Int) -> Unit,
    private val currentVerticalLocator: () -> () -> Locator?,
    private val currentChapterIndex: () -> Int,
) {
    var isFlipInFlight by mutableStateOf(false)
        private set
    private var flipJob: Job? = null
    private var pendingSpread: Int? = null

    fun flip(delta: Int) {
        if (delta == 0 || !session.isOpen || session.isClosing || session.isPlaying || session.isLoading) return
        val step = if (delta > 0) 1 else -1
        val vertical = isNativeVerticalMode()
        val nextTargetSpread = if (!vertical) {
            val count = spreadCount()
            if (count <= 0) return
            val base = if (flipJob?.isActive == true) pendingSpread ?: currentSpread() else currentSpread()
            val target = (base + step).coerceIn(0, count - 1)
            if (target == base && flipJob?.isActive != true) return
            pendingSpread = target
            target
        } else {
            null
        }
        flipJob?.cancel()
        val activePaginator = expectedPaginator() ?: currentPaginator()
        lateinit var job: Job
        job = scope.launch {
            try {
                flipPageWhileRsvpPaused(
                    delta = step,
                    session = session,
                    isNativeVerticalMode = vertical,
                    paginator = activePaginator,
                    currentSpread = currentSpread,
                    spreadCount = spreadCount,
                    spreadToBookPage = spreadToBookPage(),
                    isTwoPageSpread = isTwoPageSpread(),
                    turnReaderPage = turnReaderPage(),
                    currentVerticalPage = currentVerticalPage,
                    verticalPageCount = verticalPageCount,
                    scrollVerticalToPage = scrollVerticalToPage(),
                    currentVerticalLocator = currentVerticalLocator(),
                    currentChapterIndex = currentChapterIndex,
                    onFlipInFlightChanged = { inFlight -> if (flipJob === job) isFlipInFlight = inFlight },
                    targetSpreadOverride = nextTargetSpread,
                )
            } finally {
                if (flipJob === job) {
                    pendingSpread = null
                    isFlipInFlight = false
                    flipJob = null
                }
            }
        }
        flipJob = job
    }

    fun cancel() {
        flipJob?.cancel()
        flipJob = null
        pendingSpread = null
        isFlipInFlight = false
    }
}

@Composable
internal fun rememberRsvpPausedPageFlipper(
    session: RsvpSession,
    scope: CoroutineScope,
    isNativeVerticalMode: Boolean,
    currentPaginator: () -> BookPaginator?,
    expectedPaginator: BookPaginator?,
    currentSpread: () -> Int,
    spreadCount: () -> Int,
    spreadToBookPage: (Int) -> Int,
    isTwoPageSpread: Boolean,
    turnReaderPage: suspend (Int, Boolean) -> Unit,
    currentVerticalPage: () -> Int,
    verticalPageCount: () -> Int,
    scrollVerticalToPage: (Int) -> Unit,
    currentVerticalLocator: () -> Locator?,
    currentChapterIndex: () -> Int,
): RsvpPausedPageFlipper {
    val latestIsVertical by rememberUpdatedState(isNativeVerticalMode)
    val latestCurrentPaginator by rememberUpdatedState(currentPaginator)
    val latestExpectedPaginator by rememberUpdatedState(expectedPaginator)
    val latestCurrentSpread by rememberUpdatedState(currentSpread)
    val latestSpreadCount by rememberUpdatedState(spreadCount)
    val latestSpreadToBookPage by rememberUpdatedState(spreadToBookPage)
    val latestIsTwoPageSpread by rememberUpdatedState(isTwoPageSpread)
    val latestTurnReaderPage by rememberUpdatedState(turnReaderPage)
    val latestCurrentVerticalPage by rememberUpdatedState(currentVerticalPage)
    val latestVerticalPageCount by rememberUpdatedState(verticalPageCount)
    val latestScrollVerticalToPage by rememberUpdatedState(scrollVerticalToPage)
    val latestCurrentVerticalLocator by rememberUpdatedState(currentVerticalLocator)
    val latestCurrentChapterIndex by rememberUpdatedState(currentChapterIndex)
    val flipper = remember(session, scope) {
        RsvpPausedPageFlipper(
            session = session,
            scope = scope,
            isNativeVerticalMode = { latestIsVertical },
            currentPaginator = { latestCurrentPaginator() },
            expectedPaginator = { latestExpectedPaginator },
            currentSpread = { latestCurrentSpread() },
            spreadCount = { latestSpreadCount() },
            spreadToBookPage = { latestSpreadToBookPage },
            isTwoPageSpread = { latestIsTwoPageSpread },
            turnReaderPage = { latestTurnReaderPage },
            currentVerticalPage = { latestCurrentVerticalPage() },
            verticalPageCount = { latestVerticalPageCount() },
            scrollVerticalToPage = { latestScrollVerticalToPage },
            currentVerticalLocator = { latestCurrentVerticalLocator },
            currentChapterIndex = { latestCurrentChapterIndex() },
        )
    }
    DisposableEffect(flipper) {
        onDispose { flipper.cancel() }
    }
    return flipper
}

internal suspend fun finishRsvpClose(
    session: RsvpSession,
    resume: RsvpResumeState,
    isNativeVerticalMode: Boolean,
    currentPaginator: () -> BookPaginator?,
    expectedPaginator: BookPaginator?,
    scrollPaginatedToJumpPage: suspend (Int, Locator?) -> Boolean,
    requestVerticalScroll: (Locator) -> Unit,
    saveResolvedPosition: suspend (Locator) -> Unit,
    continueWithTts: Boolean,
): Locator? {
    val lastWord = session.currentWord
    var resolved: Locator? = null
    session.closeWithSync { loc ->
        resolved = loc
        syncReaderAfterRsvpClose(
            loc, isNativeVerticalMode, currentPaginator, expectedPaginator,
            scrollPaginatedToJumpPage, requestVerticalScroll, saveResolvedPosition,
        )
    }
    val targetLocator = resolved ?: lastWord?.let { Locator(it.spineIndex, it.blockIndex, it.charOffset) }
    if (continueWithTts) resume.clear() else resume.arm(lastWord, targetLocator)
    return targetLocator
}

internal fun launchReadAloudFromRsvpLocator(
    scope: CoroutineScope,
    locator: Locator,
    epubBook: EpubBook,
    bookId: String?,
    locatorConverter: LocatorConverter,
    startFromSelection: (String, Int, Int) -> Unit,
    fallbackStartTts: () -> Unit,
) {
    scope.launch {
        val cfi = try {
            withContext(Dispatchers.Default) { locatorConverter.getCfiFromLocator(epubBook, locator, bookId) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (cfi != null) startFromSelection(cfi, locator.charOffset, locator.chapterIndex)
        else fallbackStartTts()
    }
}

@Composable
internal fun RsvpResumeClearEffect(resume: RsvpResumeState, searchActive: Boolean) {
    LaunchedEffect(searchActive) { if (searchActive) resume.clear() }
}

@OptIn(UnstableApi::class)
internal suspend fun resolveActiveTtsLocator(
    ttsState: TtsPlaybackManager.TtsState,
    activeChapterIndex: Int?,
    epubBook: EpubBook,
    bookId: String?,
    locatorConverter: LocatorConverter,
): Locator? {
    if (ttsState.sessionEndedByStop || ttsState.sessionFinished) return null
    val chapter = activeChapterIndex ?: ttsState.chapterIndex ?: return null
    val cfi = ttsState.currentWordSourceCfi?.takeIf { it.isNotBlank() }
        ?: ttsState.sourceCfi?.takeIf { it.isNotBlank() }
        ?: return null
    val offset = ttsState.currentWordStartOffset.takeIf { it >= 0 }
        ?: ttsState.startOffsetInSource.takeIf { it >= 0 }
    val base = try {
        withContext(Dispatchers.Default) {
            locatorConverter.getLocatorFromCfi(epubBook, chapter, cfi, bookId)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    } ?: return null
    return if (offset != null) base.copy(charOffset = offset) else base
}

@OptIn(UnstableApi::class)
internal suspend fun launchRsvpFromReader(
    awaitPaginator: suspend () -> BookPaginator?,
    isActiveReaderTts: () -> Boolean,
    ttsStateProvider: () -> TtsPlaybackManager.TtsState,
    activeSpeechSource: () -> Int?,
    epubBook: EpubBook,
    bookId: String?,
    locatorConverter: LocatorConverter,
    stopTts: () -> Unit,
    stopMediaOverlay: () -> Unit,
    stopAutoScroll: () -> Unit,
    hideChrome: () -> Unit,
    clearResume: () -> Unit,
    onPaginatorReady: (BookPaginator) -> Unit,
    resolveViewportAnchor: (BookPaginator) -> Pair<Locator?, Int>,
    session: RsvpSession,
) {
    val book = awaitPaginator() ?: return
    // Capture exact active TTS word coordinate BEFORE stopping TTS.
    val ttsLocator = if (isActiveReaderTts()) {
        resolveActiveTtsLocator(ttsStateProvider(), activeSpeechSource(), epubBook, bookId, locatorConverter)
    } else null
    if (isActiveReaderTts()) stopTts()
    stopMediaOverlay()
    stopAutoScroll()
    hideChrome()
    clearResume()
    onPaginatorReady(book)
    val (anchorLocator, anchorChapter) = if (ttsLocator != null) {
        ttsLocator to ttsLocator.chapterIndex
    } else {
        resolveViewportAnchor(book)
    }
    session.open(PaginatorRsvpSpineProvider(book), anchorLocator, anchorChapter)
}

internal fun resolveOverviewPlayTargetPage(
    syncEnabled: Boolean,
    isHeld: Boolean,
    ttsSpread: Int?,
    settledSpread: Int,
    spreadToBookPage: (Int) -> Int,
): Int? {
    if (!syncEnabled || isHeld || ttsSpread == null || ttsSpread == settledSpread) return null
    return spreadToBookPage(settledSpread)
}
