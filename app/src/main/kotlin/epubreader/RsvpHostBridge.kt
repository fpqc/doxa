package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.readerSearchTextBlocks
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate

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
