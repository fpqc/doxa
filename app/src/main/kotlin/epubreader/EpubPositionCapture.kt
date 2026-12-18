package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator

/** A null percentage requires exact text lookup on exit. Autosave must defer instead. */
internal data class ReadingPosition(val locator: Locator, val percent: Float?)

private fun BookPaginator.charactersBeforePage(chapter: Int, page: Int): Long =
    getCharactersScrolledInChapter(chapter, page - (chapterStartPageIndices[chapter] ?: 0))

/** Query only the live layout. The last spread can start one page before the end. */
internal fun EpubBookProgress.pagedPosition(
    book: BookPaginator?,
    page: Int,
    lastSpread: Boolean,
    restoring: Boolean = false,
    fallback: Locator? = null,
): ReadingPosition? {
    if (restoring || book == null) return fallback?.let { ReadingPosition(it, null) }
    val locator = book.getLocatorForPage(page) ?: return fallback?.let { ReadingPosition(it, null) }
    val chapter = book.findChapterIndexForPage(page) ?: return ReadingPosition(locator, null)
    val percent = if (total > 0) this.page(chapter, book.charactersBeforePage(chapter, page), lastSpread) else 0f
    return ReadingPosition(locator, percent)
}

internal fun EpubBookProgress.verticalPosition(
    book: BookPaginator?,
    locator: Locator?,
    viewportPercent: Float?,
    page: Int,
    pageCount: Int,
    fallbackPercent: Float,
): ReadingPosition? {
    if (locator == null) return null
    val chapter = locator.chapterIndex
    val percent = when {
        viewportPercent != null -> viewportPercent
        book == null -> null
        total == 0L -> fallbackPercent
        else -> nativePage(chapter, book.charactersBeforePage(chapter, page), locator.charOffset, page == pageCount - 1)
    }
    return ReadingPosition(locator, percent)
}
