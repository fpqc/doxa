package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.EpubPageSpread
import kotlinx.coroutines.delay

/** Null means unresolved, never interpret a cache miss as an illustration. */
internal suspend fun firstSpeechPage(pages: List<Int>, readable: suspend (Int) -> Boolean?): Int? {
    for (page in pages) if (readable(page) != false) return page
    return null
}

internal suspend fun BookPaginator.firstSpeechOnSpread(spread: Int, paired: Boolean): Int? =
    firstSpeechPage(EpubPageSpread.visibleBookPages(spread, totalPageCount, paired), ::speechOnPage)

/** Only step through confirmed silent spreads. The caller owns the final text landing. */
internal suspend fun dwellOnIllustrations(
    spreads: IntRange,
    active: () -> Boolean,
    silent: suspend (Int) -> Boolean,
    show: suspend (Int) -> Unit,
): Boolean {
    for (spread in spreads) {
        if (!active()) return false
        if (!silent(spread)) continue
        if (!active()) return false
        show(spread)
        delay(1_000)
    }
    return active()
}

/** Browsing only changes where the reader looks. Sync retargets audio separately. */
internal enum class SpeechViewport {
    Attached, Detached;

    fun browse(sync: Boolean, active: Boolean) = if (active && !sync) Detached else this
    fun follows(sync: Boolean) = sync || this == Attached
}
