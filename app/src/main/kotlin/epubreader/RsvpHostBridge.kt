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
