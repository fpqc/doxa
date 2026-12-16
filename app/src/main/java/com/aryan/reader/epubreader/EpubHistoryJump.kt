package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.BookPaginator
import com.aryan.reader.paginatedreader.Locator
import com.aryan.reader.shared.ReaderLocator

internal sealed interface HistoryAnchor {
    data class Scroll(val y: Int) : HistoryAnchor
    data class Fragment(val id: String) : HistoryAnchor
    data class Search(val chunk: Int, val occurrence: Int) : HistoryAnchor
    data class Android(val locator: Locator?) : HistoryAnchor
    data class Cfi(val value: String) : HistoryAnchor
    data object Chapter : HistoryAnchor
}

/** Snapshot of a single Back or Forward operation. Never retain the paginator across jumps. */
internal class EpubHistoryJump(
    entry: ReaderLocator,
    lastChapter: Int,
    private val paginator: BookPaginator?,
    private val resolveCfi: suspend (Int, String) -> Locator?,
) {
    val chapter = entry.chapterIndex?.coerceIn(0, lastChapter.coerceAtLeast(0))
    private val page = entry.pageIndex
    val anchor = decode(entry)

    private fun decode(entry: ReaderLocator): HistoryAnchor {
        val cfi = entry.cfi.orEmpty()
        return when {
            cfi.startsWith("android-scroll:") -> HistoryAnchor.Scroll(cfi.substringAfter(':').toIntOrNull() ?: 0)
            cfi.startsWith("android-fragment:") -> HistoryAnchor.Fragment(cfi.substringAfter(':'))
            cfi.startsWith("android-search:") -> {
                val parts = cfi.split(':')
                HistoryAnchor.Search(parts.getOrNull(1)?.toIntOrNull() ?: 0, parts.getOrNull(2)?.toIntOrNull() ?: 0)
            }
            cfi.startsWith("android-locator:") -> HistoryAnchor.Android(entry.toAndroidLocatorOrNull())
            cfi.isBlank() || cfi.startsWith("android-") -> HistoryAnchor.Chapter
            else -> HistoryAnchor.Cfi(cfi)
        }
    }

    data class Landing(val page: Int?, val locator: Locator?, val chapterStart: Boolean = false)

    suspend fun nativeVertical(pageCount: Int): Landing {
        val locator = when {
            anchor is HistoryAnchor.Android -> anchor.locator
            chapter == null -> null
            anchor is HistoryAnchor.Cfi -> resolveCfi(chapter, anchor.value)
            anchor is HistoryAnchor.Search -> Locator(chapter, anchor.chunk.coerceAtLeast(0) * 20, 0)
            anchor is HistoryAnchor.Fragment -> paginator?.findStableLocatorForAnchor(chapter, anchor.id)
            else -> null
        }
        val target = locator?.let { paginator?.findStablePageForLocator(it) }
            ?: page?.takeIf { pageCount <= 0 || it in 0 until pageCount }
            ?: chapter?.let { paginator?.findStableChapterStartPage(it) }
        // Native scrolling can use the text anchor even while page counts are unknown.
        return Landing(target, locator)
    }

    suspend fun paginated(pageCount: Int): Landing? {
        val direct = page?.takeIf { it in 0 until pageCount }
        val locator = when {
            paginator == null -> null
            anchor is HistoryAnchor.Android -> anchor.locator
            anchor is HistoryAnchor.Cfi && chapter != null -> resolveCfi(chapter, anchor.value)
            else -> null
        }
        if (locator != null) {
            paginator?.findStablePageForLocator(locator)?.let { return Landing(it, locator) }
        }
        if (direct != null) return Landing(direct, null)
        // A failed Android text anchor has no chapter-start fallback in paginated mode.
        if (anchor is HistoryAnchor.Android || chapter == null) return null
        val start = paginator?.findStableChapterStartPage(chapter) ?: return null
        return Landing(start, Locator(chapter, 0, 0), chapterStart = true)
    }
}
