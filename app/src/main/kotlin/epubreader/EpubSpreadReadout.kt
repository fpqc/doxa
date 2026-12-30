package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.epub.EpubChapter
import io.github.fpqc.doxa.paginatedreader.BookPaginator

internal enum class SpreadDisplay(val action: Int) {
    CHAPTER(R.string.show_book_pages),
    BOOK(R.string.visual_options_hide_page_number_overlay),
    HIDDEN(R.string.epub_show_remaining);

    fun next(): SpreadDisplay = entries[(ordinal + 1) % entries.size]
}

// Keep the same tap target when the text is hidden. Overview owns its thumbnail taps.
@Composable
internal fun Modifier.cycleSpreadDisplay(mode: SpreadDisplay, advance: () -> Unit): Modifier =
    clickable(role = Role.Button, onClickLabel = stringResource(mode.action), onClick = advance)

/** Start at the first visible logical page, including that page in the count. */
internal fun remainingPages(first: Int, section: IntRange?, start: Int?, count: Int?): Int? {
    if (section != null && first in section) return section.last - first + 1
    if (start == null || count == null || first - start !in 0 until count) return null
    return count - (first - start)
}

@Composable
internal fun EpubSpreadReadout(
    book: BookPaginator,
    spread: Int,
    paired: Boolean,
    section: ReaderSection?,
    progress: EpubBookProgress,
    landing: SourceLanding,
    settled: Boolean,
    ink: Color,
    mode: SpreadDisplay,
) {
    val total = book.totalPageCount
    val pages = book.spreads.visibleBookPages(spread, total, paired)
    val first = pages.firstOrNull() ?: return
    val last = pages.last() == total - 1
    val chapter = book.findChapterIndexForPage(first)
    val start = chapter?.let { book.chapterStartPageIndices[it] }
    val left = remainingPages(first, section?.pages, start, chapter?.let { book.chapterPageCounts[it] })
    val label = when {
        mode == SpreadDisplay.CHAPTER && left != null ->
            pluralStringResource(R.plurals.epub_chapter_pages_left, left, left)
        pages.size == 1 -> stringResource(R.string.page_of_pages, first + 1, total)
        else -> stringResource(R.string.desktop_pdf_page_of_count, "${first + 1}–${pages.last() + 1}", total)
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
    EpubPageInfoRow(label, percent, ink, mode == SpreadDisplay.BOOK, onToggle = null)
}

/** The fixed overview caption describes the settled spread, including a return
 * to the search origin or a manual swipe away from the highlighted result. */
@Composable
internal fun spreadCaption(
    book: BookPaginator?,
    spread: Int,
    paired: Boolean,
    section: ReaderSection?,
    chapters: List<EpubChapter>,
    search: Boolean,
): String? {
    if (book == null) return null
    val first = book.spreads.visibleBookPages(spread, book.totalPageCount, paired).firstOrNull() ?: return null
    val chapter = book.findChapterIndexForPage(first) ?: return null
    if (search) {
        val title = section?.takeIf { first in it.pages }?.marker?.title?.takeIf { it.isNotBlank() }
            ?: chapters.getOrNull(chapter)?.title?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.chapter_number, chapter + 1)
        return title + " · " + stringResource(R.string.library_content_search_page, first + 1)
    }
    val left = remainingPages(first, section?.pages, book.chapterStartPageIndices[chapter], book.chapterPageCounts[chapter])
        ?: return null
    return pluralStringResource(R.plurals.epub_chapter_pages_left, left, left)
}
