package io.github.fpqc.doxa.paginatedreader.data

import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.epub.SourceToc

/** The ordered manifest owns only addresses, cumulative page starts and section markers.
 * An evicted record is a cache miss. Never substitute a materialized section. */
internal class IndexedBook(
    val toc: SourceToc,
    private val records: List<SourceAddress>,
    private val starts: IntArray,
    private val textStarts: LongArray,
    private val store: SourceArtifacts
) {
    val sourceCount get() = records.size
    val pageCount get() = starts.last()

    fun progress(point: SourcePoint, lastPage: Boolean = false): Float? =
        textStarts.sourceProgress(point, lastPage)

    fun firstPage(index: Int): Int = starts[index]

    fun source(index: Int): IndexedSource? = records.getOrNull(index)?.let { store.load(index, it) }
    fun rendered(index: Int): RenderedSource? = source(index)?.let(::RenderedSource)
    fun pages(index: Int): SourcePageMap? = records.getOrNull(index)?.let(store::cachedPages)

    fun sourceAt(page: Int): Int? {
        if (page !in 0 until pageCount) return null
        var low = 0
        var high = sourceCount
        while (low < high) {
            val middle = (low + high) ushr 1
            if (starts[middle + 1] <= page) low = middle + 1 else high = middle
        }
        return low
    }

    fun sentencesOn(page: Int): List<PageSentence>? {
        val index = sourceAt(page) ?: return null
        return pages(index)?.pages?.getOrNull(page - starts[index])
    }

    fun pageAt(point: SourcePoint): Int? {
        val binding = pages(point.sourceIndex) ?: return null
        binding.objectPages[point.offset]?.let { return starts[point.sourceIndex] + it }
        val pages = binding.pages
        val local = pages.indexOfFirst { spans ->
            spans.any { point.offset in it.sourceStart until it.sourceEnd }
        }
        return if (local < 0) null else starts[point.sourceIndex] + local
    }
}

internal fun LongArray.sourceProgress(point: SourcePoint, end: Boolean): Float? {
    val i = point.sourceIndex
    if (i !in 0 until lastIndex || point.offset > this[i + 1] - this[i]) return null
    return io.github.fpqc.doxa.shared.reader.mobileEpubCharacterProgress(
        last(), this[i], point.offset.toLong(), end
    )
}
