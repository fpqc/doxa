package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator

/** A drawer selection. Keep the stored locator for history even when its current page is unknown. */
internal class EpubSavedJump private constructor(
    val history: ReaderLocator,
    val chapter: Int,
    private val cfi: String,
    private val legacyBookmark: Locator?,
) {
    constructor(pin: Bookmark) : this(pin.locator, pin.chapterIndex, pin.cfi, androidLocatorCfiToLocator(pin.cfi))
    constructor(mark: UserHighlight) : this(mark.locator, mark.chapterIndex, mark.cfi, null)

    data class Landing(val page: Int?, val locator: Locator?, val chapterStart: Boolean = false)

    suspend fun resolve(
        mode: RenderMode,
        book: BookPaginator?,
        convert: suspend (Int, String) -> Locator?,
    ): Landing? {
        val locator = history.toAndroidLocatorOrNull() ?: legacyBookmark ?: convert(chapter, cfi)
        val page = locator?.let { book?.findStablePageForLocator(it) }
        if (page != null) return Landing(page, locator)
        val start = book?.findStableChapterStartPage(chapter)
        // Vertical can scroll to the text before a page is measured. The pager needs a stable page.
        return when (mode) {
            RenderMode.VERTICAL_SCROLL -> Landing(start, locator)
            RenderMode.PAGINATED -> start?.let { Landing(it, Locator(chapter, 0, 0), chapterStart = true) }
        }
    }
}
