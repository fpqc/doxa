package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.paginatedreader.RsvpBackgroundHighlight
import io.github.fpqc.doxa.paginatedreader.readerSearchTextBlocks
import io.github.fpqc.doxa.paginatedreader.toBackgroundHighlight
import io.github.fpqc.doxa.shared.reader.RsvpWord
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
) {
    val latestCurrentPaginator by rememberUpdatedState(currentPaginator)
    val latestCurrentSpread by rememberUpdatedState(currentSpread)
    val latestSpreadCount by rememberUpdatedState(spreadCount)
    val latestBookPageToSpread by rememberUpdatedState(bookPageToSpread)
    val latestTurnReaderPage by rememberUpdatedState(turnReaderPage)
    val latestScrollPaginatedToJumpPage by rememberUpdatedState(scrollPaginatedToJumpPage)
    val latestRequestVerticalScroll by rememberUpdatedState(requestVerticalScroll)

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
            if (word == null || session.isClosing || latestCurrentPaginator() !== expectedPaginator) return@collect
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

    fun activeHighlight(session: RsvpSession): RsvpBackgroundHighlight? =
        if (session.isOpen) session.currentWord?.toBackgroundHighlight(stopped = false)
        else stoppedWord?.toBackgroundHighlight(stopped = true)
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
