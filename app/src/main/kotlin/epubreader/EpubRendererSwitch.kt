package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.NativeVerticalLocation

/** Native flow consumes initialLocator once. A page from another layout would override it. */
internal fun EpubReaderVerticalScrollRequests.prepareNativeEntry(
    chapter: Int,
    live: Locator?,
    previous: Locator?,
): Locator {
    nativeVerticalScrollRequest = null
    nativeVerticalLocatorScrollRequest = null
    nativeVerticalLocatorScrollKeepVisible = false
    nativeVerticalProgressScrollRequest = null
    nativeVerticalScrollDeltaRequest = null
    val position = live?.takeIf { it.chapterIndex == chapter }
        ?: previous?.takeIf { it.chapterIndex == chapter }
        ?: Locator(chapter, 0, 0)
    nativeEntry = NativeEntry(position)
    return position
}

/** Reflow may put earlier characters on the same line. Preserve the requested
 * character only while the initial viewport remains stationary. */
internal class NativeEntry(val position: Locator) {
    private var firstItem: Int? = null
    private var firstOffset = 0

    fun unchanged(item: Int, offset: Int): Boolean {
        if (firstItem == null) {
            firstItem = item
            firstOffset = offset
        }
        return item == firstItem && offset == firstOffset
    }
}

internal fun EpubReaderVerticalScrollRequests.observeNativeViewport(location: NativeVerticalLocation) {
    val entry = nativeEntry ?: return
    if (!entry.unchanged(location.firstVisibleItemIndex, location.firstVisibleItemScrollOffset)) {
        nativeEntry = null
    }
}
