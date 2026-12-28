package io.github.fpqc.doxa.paginatedreader

import androidx.collection.LruCache

/**
 * The pager consumes whole, immutable chapters. A fixed file count lets a handful of
 * tiny endnotes displace almost every preview during a jump. Charge measured pages
 * instead. This is a working-set estimate, not an allocation count.
 *
 * Bound the number of tiny files and keep at least the existing twelve-chapter
 * window for very large files. In particular, a single oversize chapter must not
 * evict itself or trigger repeated layout of the two neighbouring chapters.
 */
internal class MeasuredChapterCache(heapBytes: Long) : LruCache<Int, List<Page>>(budget(heapBytes)) {
    private val maxCharge = budget(heapBytes) / 12

    override fun sizeOf(key: Int, value: List<Page>): Int =
        value.size.coerceIn(8, maxCharge)

    private companion object {
        // Scale down on small heaps. At most 288 entries even for one-page chapters.
        fun budget(heapBytes: Long): Int =
            12 * (heapBytes / (2L * 1024 * 1024)).coerceIn(32, 192).toInt()
    }
}
