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

internal fun shouldStopTtsPrefetchAfterMissingChunk(
    isLoaded: Boolean,
    playlistIndex: Int?
): Boolean {
    return !isLoaded && playlistIndex == null
}

internal fun shouldSkipExistingTtsPrefetchLoop(
    currentChunkIndex: Int,
    lastPrefetchIndex: Int,
    isLoopActive: Boolean,
    nextChunkLoaded: Boolean,
    nextChunkPrefetching: Boolean
): Boolean {
    return currentChunkIndex == lastPrefetchIndex &&
        isLoopActive &&
        (nextChunkLoaded || nextChunkPrefetching)
}

internal fun canExposeTtsChunkInPlaylist(
    targetChunkIndex: Int,
    playlistChunkIds: List<Int>
): Boolean = com.aryan.reader.shared.canExposeSharedTtsChunkInPlaylist(
    targetChunkIndex = targetChunkIndex,
    playlistChunkIds = playlistChunkIds,
)

internal fun resolveContiguousTtsPlaylistInsertPosition(
    targetChunkIndex: Int,
    playlistChunkIds: List<Int>
): Int? = com.aryan.reader.shared.resolveSharedTtsContiguousPlaylistInsertPosition(
    targetChunkIndex = targetChunkIndex,
    playlistChunkIds = playlistChunkIds,
)

internal fun shouldWaitForInFlightTtsSkip(
    direction: Int,
    isTargetPrefetching: Boolean,
    targetPlaylistIndex: Int?
): Boolean = com.aryan.reader.shared.shouldWaitForSharedInFlightTtsSkip(
    direction = direction,
    isTargetPrefetching = isTargetPrefetching,
    targetPlaylistIndex = targetPlaylistIndex,
)

@Suppress("UNUSED_PARAMETER")
internal fun resolveNextPlayableTtsChunkIndex(
    currentChunkIndex: Int,
    totalChunks: Int,
    skippedChunkIndices: Set<Int>
): Int? {
    if (totalChunks <= 0 || currentChunkIndex !in -1 until totalChunks) return null
    return (currentChunkIndex + 1).takeIf { it in 0 until totalChunks }
}
