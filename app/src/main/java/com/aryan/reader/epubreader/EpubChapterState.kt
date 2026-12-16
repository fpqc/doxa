package com.aryan.reader.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class EpubChapterConsumer { PAGED, NATIVE, WEB }

/** Native speech needs the vertical chunk boundaries. Only the WebView needs the markup. */
internal class EpubChapterState(private val consumer: EpubChapterConsumer) {
    private data class Prepared(
        val html: ChapterLoadingResult?,
        val count: Int,
        val target: Int,
        val top: Int
    )

    private var prepared by mutableStateOf<Prepared?>(null)
    val parsing get() = consumer == EpubChapterConsumer.WEB && prepared == null
    val count get() = prepared?.count ?: 0
    val chunks get() = prepared?.html?.chunks.orEmpty()
    val head get() = prepared?.html?.head.orEmpty()
    val starts get() = prepared?.html?.chunkElementStartIndices.orEmpty()
    val counts get() = prepared?.html?.chunkElementCounts.orEmpty()
    val target get() = prepared?.target ?: 0
    val top get() = prepared?.top ?: 0
    val loaded get() = initialReaderLoadedChunkCount(count, target)

    suspend fun prepare(atEnd: Boolean, load: suspend () -> ChapterLoadingResult) {
        clear()
        if (consumer == EpubChapterConsumer.PAGED) return
        val result = load()
        val last = result.chunks.lastIndex.coerceAtLeast(0)
        val start = if (atEnd) last else result.startChunkIndex.coerceIn(0, last)
        prepared = Prepared(
            result.takeIf { consumer == EpubChapterConsumer.WEB },
            result.chunks.size, start, if (atEnd) start else 0
        )
    }

    fun clear() {
        prepared = null
    }
}
