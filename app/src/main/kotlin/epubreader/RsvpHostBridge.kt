package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.readerSearchTextBlocks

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
