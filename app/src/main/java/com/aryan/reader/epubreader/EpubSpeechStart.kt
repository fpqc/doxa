package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.TtsChunk

/** A chapter queue and the index into that same queue, before spoken-word replacements. */
internal data class EpubSpeechStart(val chunks: List<TtsChunk>, val index: Int)

private fun TtsChunk.sliceFrom(offset: Int): TtsChunk {
    val suffix = text.substring((offset - startOffsetInSource).coerceIn(0, text.length))
    return copy(text = suffix, startOffsetInSource = offset, spokenText = suffix)
}

internal fun nativeSpeechChunk(
    chunks: List<TtsChunk>,
    sourceCfi: String?,
    offset: Int,
    wholeChunk: Boolean,
): TtsChunk? {
    val target = TtsChunk("", sourceCfi?.substringBefore(':').orEmpty(), offset)
    val index = findTtsChunkStartIndex(chunks, target) ?: chunks.indexOfFirst {
        offset >= it.startOffsetInSource && offset < it.startOffsetInSource + it.text.length
    }
    val chunk = chunks.getOrNull(index) ?: return null
    return if (wholeChunk || offset <= chunk.startOffsetInSource) chunk else chunk.sliceFrom(offset)
}

internal fun selectionSpeechStart(
    chunks: List<TtsChunk>,
    cfi: String,
    offset: Int,
    wholeChunk: Boolean,
    webIndex: Int? = null,
): EpubSpeechStart? {
    val index = webIndex ?: findTtsChunkStartIndex(chunks, TtsChunk("", cfi, offset)) ?: return null
    val chunk = chunks.getOrNull(index) ?: return null
    val queue = if (wholeChunk) chunks else chunks.toMutableList().also { it[index] = chunk.sliceFrom(offset) }
    return EpubSpeechStart(queue, index)
}

internal fun pageSpeechStart(chapter: List<TtsChunk>, firstVisible: TtsChunk?): EpubSpeechStart? {
    if (chapter.isEmpty() || firstVisible == null) return null
    val index = findTtsChunkStartIndex(chapter, firstVisible) ?: 0
    return EpubSpeechStart(chapter.withInitialChunkOverride(index, firstVisible), index)
}

// An unmatched WebView extraction is a complete playable queue, unlike a single page fragment.
internal fun webSpeechStart(chapter: List<TtsChunk>, extracted: List<TtsChunk>): EpubSpeechStart {
    val first = extracted.firstOrNull()
    val index = findTtsChunkStartIndex(chapter, first) ?: return EpubSpeechStart(extracted, 0)
    return EpubSpeechStart(chapter.withInitialChunkOverride(index, first), index)
}

internal fun List<TtsChunk>.withInitialChunkOverride(
    startChunkIndex: Int,
    initialChunk: TtsChunk?
): List<TtsChunk> {
    if (initialChunk == null || startChunkIndex !in indices) return this
    val existing = this[startChunkIndex]
    if (
        existing.text == initialChunk.text &&
        existing.sourceCfi == initialChunk.sourceCfi &&
        existing.startOffsetInSource == initialChunk.startOffsetInSource
    ) {
        return this
    }

    return toMutableList().also { chunks ->
        chunks[startChunkIndex] = initialChunk
    }
}
