package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.epub.TocSection
import io.github.fpqc.doxa.epub.SourceToc
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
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

/** A file without internal markers needs no text lookup to identify its section. */
internal suspend fun SourceToc.sectionAt(index: Int, capture: suspend () -> SourcePoint?): TocSection? {
    val start = SourcePoint(index, 0)
    if (next(start)?.start?.sourceIndex != index) return active(start)
    return capture()?.let(::active)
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
            val marker = if (preferred != null) toc.active(preferred)
                else toc.sectionAt(locator.chapterIndex) { sources.capture(locator) }
            if (marker == null) return null
            val size = book.totalPageCount
            cached?.takeIf { count == size && it.marker == marker }?.let { return it }
            // Original document boundaries always start a new page. Looking up
            // the first text locator can skip a leading plate and evict the
            // visible source just to show the next section's page number.
            suspend fun resolve(start: SourcePoint): Pair<Int, Locator?>? {
                if (start.offset == 0) return book.chapterStartPageIndices[start.sourceIndex]?.let { it to null }
                val target = sources.resolve(start, nearest = true) ?: return null
                return book.findStablePageForLocator(target)?.let { it to target }
            }
            val first = resolve(marker.start)?.first ?: return null
            val next = toc.next(marker.start)?.let { resolve(it.start) ?: return null }
            val atTop = next != null && (next.second == null || book.getLocatorForPage(next.first) == next.second)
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
