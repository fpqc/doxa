package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.Locator

/**
 * Main-thread record of positions handed to the save callback in this book session.
 * Only fallback flushes deduplicate. An exact position save can refine the same locator.
 */
internal class EpubPositionWrites(initialLocator: Locator?, initialCfi: String?) {
    data class Flush(val locator: Locator, val cfi: String?)

    var lastLocator = initialLocator
        private set

    // A page save without a CFI must not erase the last vertical restore point.
    private var retained = initialLocator?.let { Flush(it, initialCfi) }

    fun record(locator: Locator, cfi: String?) {
        lastLocator = locator
        if (!cfi.isNullOrBlank()) retained = Flush(locator, cfi)
    }

    fun pendingFlush(locator: Locator?): Flush? {
        if (locator == null || locator == lastLocator) return null
        val sameChapter = retained?.takeIf { it.locator.chapterIndex == locator.chapterIndex }
        return Flush(locator, sameChapter?.cfi)
    }
}
