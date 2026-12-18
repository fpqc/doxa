package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.shared.SharedTtsChunkRef
import io.github.fpqc.doxa.shared.findTtsChunkResumeIndex as sharedFindTtsChunkResumeIndex
import io.github.fpqc.doxa.shared.findTtsChunkStartIndex as sharedFindTtsChunkStartIndex

private fun TtsChunk.toRef() = SharedTtsChunkRef(
    sourceCfi = sourceCfi,
    startOffsetInSource = startOffsetInSource,
    text = text
)

private fun List<TtsChunk>.toRefs() = map { it.toRef() }

internal fun findTtsChunkStartIndex(
    chunks: List<TtsChunk>,
    target: TtsChunk?
): Int? = sharedFindTtsChunkStartIndex(chunks.toRefs(), target?.toRef())

internal fun findTtsChunkResumeIndex(
    chunks: List<TtsChunk>,
    sourceCfi: String?,
    startOffsetInSource: Int,
    currentText: String?,
    currentChunkIndexFallback: Int
): Int? = sharedFindTtsChunkResumeIndex(
    chunks = chunks.toRefs(),
    sourceCfi = sourceCfi,
    startOffsetInSource = startOffsetInSource,
    currentText = currentText,
    currentChunkIndexFallback = currentChunkIndexFallback
)
