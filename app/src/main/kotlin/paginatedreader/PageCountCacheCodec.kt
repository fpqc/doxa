package io.github.fpqc.doxa.paginatedreader

internal typealias PageCountCacheSnapshot =
    io.github.fpqc.doxa.shared.reader.SharedPageCountCacheSnapshot

internal object PageCountCacheCodec {
    fun encode(counts: Map<Int, Int>, finalizedChapters: Set<Int>): String =
        io.github.fpqc.doxa.shared.reader.SharedPageCountCacheCodec.encode(counts, finalizedChapters)

    fun decode(raw: String?): PageCountCacheSnapshot =
        io.github.fpqc.doxa.shared.reader.SharedPageCountCacheCodec.decode(raw)
}
