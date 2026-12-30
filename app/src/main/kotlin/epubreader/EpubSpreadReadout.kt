package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.BookPaginator

/** Logical order even when a spread is painted right to left. */
internal fun readoutRange(pages: List<Int>, start: Int = 0, count: Int = Int.MAX_VALUE): String {
    val visible = pages.filter { it - start in 0 until count }
    val first = visible.firstOrNull() ?: return ""
    val last = visible.last()
    val label = (first - start + 1).toString()
    return if (last == first) label else "$label–${last - start + 1}"
}

@Composable
internal fun EpubSpreadReadout(
    book: BookPaginator,
    spread: Int,
    paired: Boolean,
    chapters: List<EpubChapter>,
    section: ReaderSection?,
    progress: EpubBookProgress,
    landing: SourceLanding,
    settled: Boolean,
    ink: Color,
    bookPages: Boolean,
    onToggle: () -> Unit,
) {
    val total = book.totalPageCount
    val pages = book.spreads.visibleBookPages(spread, total, paired)
    val first = pages.firstOrNull() ?: return
    val last = pages.last() == total - 1
    val chapter = book.findChapterIndexForPage(first)
    val start = chapter?.let { book.chapterStartPageIndices[it] }
    val label = when {
        bookPages -> stringResource(R.string.epub_book_pages, readoutRange(pages), total)
        section != null && first in section.pages -> section.label(pages)
        chapter != null -> {
            val title = footerChapterTitle(chapters.getOrNull(chapter)?.title, chapter)
            val count = book.chapterPageCounts[chapter] ?: 0
            val range = if (start == null) "" else readoutRange(pages, start, count)
            if (range.isEmpty()) title else "$title ($range/$count)"
        }
        else -> stringResource(R.string.epub_book_pages, readoutRange(pages), total)
    }
    // Source capture can open a document. Keep that work on the settled page.
    // Neighbours use only the paginator's in-memory offsets, never the viewport cursor.
    val source = if (settled && book.layoutSources != null) {
        val locator = remember(book, first, total) { book.getLocatorForPage(first) }
        landing.percentage(locator, last)
    } else null
    val percent = source ?: remember(book, first, total, chapter, start, last, progress) {
        val value = if (chapter != null && start != null && progress.total > 0) {
            progress.display(chapter, book.getCharactersScrolledInChapter(chapter, first - start), last)
        } else {
            100.0 * (pages.last() + 1) / total
        }
        "%.1f%%".format(value)
    }
    EpubPageInfoRow(label, percent, ink, bookPages, onToggle)
}
