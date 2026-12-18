package com.aryan.reader.epubreader

import com.aryan.reader.epub.SourcePoint
import com.aryan.reader.epub.TocSection
import com.aryan.reader.paginatedreader.BookPaginator
import com.aryan.reader.paginatedreader.Locator
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/** Two headings may share a sheet. A marker mid-page leaves that page
 * in both sections. A marker at the first word starts a fresh page count. */
internal fun sectionPages(first: Int, next: Int?, nextAtTop: Boolean, total: Int): IntRange {
    val last = if (next == null) total - 1 else if (nextAtTop) next - 1 else next
    return first..maxOf(first, last)
}

internal data class ReaderSection(val marker: TocSection, val pages: IntRange) {
    fun label(visible: List<Int>): String {
        val numbers = visible.filter { it in pages }.map { it - pages.first + 1 }
        if (numbers.isEmpty()) return marker.title
        val position = if (numbers.size == 1) numbers.first().toString() else "${numbers.first()}-${numbers.last()}"
        return "${marker.title} ($position/${pages.last - pages.first + 1})"
    }
}

/** Cache only the current section. Resolving every marker on open would
 * force the paginator to materialize unrelated documents. */
internal class ReaderSections(private val book: BookPaginator) {
    private var cached: ReaderSection? = null
    private var count = -1

    suspend fun at(locator: Locator, preferred: SourcePoint?): ReaderSection? {
        val sources = book.layoutSources ?: return null
        try {
            val toc = sources.toc()
            val point = preferred ?: sources.capture(locator) ?: return null
            val marker = toc.active(point) ?: return null
            val size = book.totalPageCount
            cached?.takeIf { count == size && it.marker == marker }?.let { return it }
            suspend fun resolve(start: SourcePoint) = sources.resolve(start, nearest = true)?.let {
                book.findStablePageForLocator(it)?.let { page -> page to it }
            }
            val first = resolve(marker.start)?.first ?: return null
            val next = toc.next(marker.start)?.let { resolve(it.start) ?: return null }
            val atTop = next != null && book.getLocatorForPage(next.first) == next.second
            val pages = sectionPages(first, next?.first, atTop, size)
            return ReaderSection(marker, pages).also { cached = it; count = size }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Timber.w(error, "Unable to resolve section for reader footer")
            return null
        }
    }
}
