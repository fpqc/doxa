package io.github.fpqc.doxa.paginatedreader

internal typealias PageCountCacheSnapshot =
    io.github.fpqc.doxa.shared.reader.SharedPageCountCacheSnapshot

internal object PageCountCacheCodec {
    fun encode(counts: Map<Int, Int>, finalizedChapters: Set<Int>): String =
        io.github.fpqc.doxa.shared.reader.SharedPageCountCacheCodec.encode(counts, finalizedChapters)

    fun decode(raw: String?): PageCountCacheSnapshot =
        io.github.fpqc.doxa.shared.reader.SharedPageCountCacheCodec.decode(raw)
}

// Each page cache already stores its measured count. On partial reopen the
// paginator merges that metadata into the snapshot. Double the interval to
// keep total serialized entries linear, always saving the complete layout.
internal fun shouldSavePageCounts(measured: Int, total: Int): Boolean =
    measured in 1..total && (measured == total || (measured and (measured - 1)) == 0)
