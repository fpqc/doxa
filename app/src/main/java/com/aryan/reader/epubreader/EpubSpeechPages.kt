package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.BookPaginator
import com.aryan.reader.paginatedreader.EpubPageSpread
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

internal suspend fun BookPaginator.nextSpeechChapter(
    completed: Int, count: Int, paired: Boolean, current: () -> Int,
    active: () -> Boolean, show: suspend (Int) -> Unit,
): Int? {
    // Never replay the last spread of a chapter when a new one shares it.
    var visited = current()
    for (chapter in completed until count) {
        if (!active()) return null
        val start = findStableChapterStartPage(chapter) ?: return chapter.takeIf { it > completed }
        val length = chapterPageCounts[chapter] ?: return chapter.takeIf { it > completed }
        for (page in start until start + length) {
            val spread = EpubPageSpread.rawBookPageToSpread(page, paired)
            if (spread < visited || (chapter == completed && spread == visited)) continue
            if (!active()) return null
            if (chapter > completed && speechOnPage(page) != false) {
                if (active() && spread != current()) show(spread)
                return chapter
            }
            if (spread <= visited) continue
            visited = spread
            if (!dwellOnIllustrations(spread..spread, active, { firstSpeechOnSpread(it, paired) == null }, show)) {
                return null
            }
        }
    }
    return null
}

/** Browsing only changes where the reader looks. Sync retargets audio separately. */
internal enum class SpeechViewport {
    Attached, Detached;

    fun browse(sync: Boolean, active: Boolean) = if (active && !sync) Detached else this
    fun follows(sync: Boolean) = sync || this == Attached
}
