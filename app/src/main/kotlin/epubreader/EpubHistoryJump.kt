package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator

internal sealed interface HistoryAnchor {
    data class Fragment(val id: String) : HistoryAnchor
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
            cfi.startsWith("android-fragment:") -> HistoryAnchor.Fragment(cfi.substringAfter(':'))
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
            anchor is HistoryAnchor.Fragment -> paginator?.findStableLocatorForAnchor(chapter, anchor.id)
            else -> null
        }
        val target = paginator.resolveJumpPage(locator, chapter) {
            page?.takeIf { pageCount <= 0 || it in 0 until pageCount }
        }?.page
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
        // A failed Android text anchor has no chapter-start fallback in paginated mode.
        val fallback = chapter.takeUnless { anchor is HistoryAnchor.Android }
        val match = paginator.resolveJumpPage(locator, fallback) { direct } ?: return null
        return when {
            match.exact -> Landing(match.page, locator)
            match.chapterStart && chapter != null -> Landing(match.page, Locator(chapter, 0, 0), chapterStart = true)
            else -> Landing(match.page, null)
        }
    }
}
