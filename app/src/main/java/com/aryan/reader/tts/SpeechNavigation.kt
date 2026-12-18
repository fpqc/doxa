package com.aryan.reader.tts

internal fun resolveTtsChunkSkipTarget(
    currentChunkIndex: Int,
    totalChunks: Int,
    direction: Int
): Int? = com.aryan.reader.shared.resolveSharedTtsChunkSkipTarget(
    currentChunkIndex = currentChunkIndex,
    totalChunks = totalChunks,
    direction = direction,
)

internal fun resolveTtsStartChunkIndex(
    requestedChunkIndex: Int,
    totalChunks: Int
): Int = com.aryan.reader.shared.resolveSharedTtsStartChunkIndex(requestedChunkIndex, totalChunks)

internal fun resolveTtsTranscriptWindow(currentIndex: Int, chunkCount: Int): Pair<Int, IntRange> =
    com.aryan.reader.shared.resolveSharedTtsTranscriptWindow(currentIndex, chunkCount)

internal fun resolveReusableTtsPlaylistIndex(
    playlistIndex: Int?,
    direction: Int
): Int? = com.aryan.reader.shared.resolveSharedTtsReusablePlaylistIndex(
    playlistIndex = playlistIndex,
    direction = direction,
)

internal fun shouldAdvanceToTtsPlaylistChunk(
    currentChunkIndex: Int,
    playlistChunkIndex: Int?,
    skippedChunkIndices: Set<Int> = emptySet()
): Boolean {
    return playlistChunkIndex == resolveNextPlayableTtsChunkIndex(
        currentChunkIndex = currentChunkIndex,
        totalChunks = maxOf(playlistChunkIndex?.plus(1) ?: 0, currentChunkIndex + 2),
        skippedChunkIndices = skippedChunkIndices
    )
}

internal fun shouldStartTtsTransitionPrefetch(
    currentGeneration: Int,
    deferredGeneration: Int
): Boolean {
    return currentGeneration != deferredGeneration
}
