package io.github.fpqc.doxa.shared

const val MAX_TTS_CHUNK_GENERATION_FAILURES = 2

/**
 * Only a forward skip can reuse the playlist item already at [playlistIndex];
 * a backward skip has to seek, and a negative index is not a real item.
 */
fun resolveSharedTtsReusablePlaylistIndex(
    playlistIndex: Int?,
    direction: Int,
): Int? {
    if (direction != 1) return null
    return playlistIndex?.takeIf { it >= 0 }
}

/**
 * A chunk may join the playlist once its predecessor is already there, so the
 * playlist never ends up with a hole the auto-advance would have to skip.
 * Chunk 0 is always exposable since it has no predecessor.
 */
fun canExposeSharedTtsChunkInPlaylist(
    targetChunkIndex: Int,
    playlistChunkIds: List<Int>,
): Boolean {
    if (targetChunkIndex < 0) return false
    if (targetChunkIndex in playlistChunkIds) return true
    return targetChunkIndex == 0 || (targetChunkIndex - 1) in playlistChunkIds
}

/**
 * Where [targetChunkIndex] would be inserted to keep the playlist sorted, or
 * null when it must not be added (not exposable yet, or already present).
 */
fun resolveSharedTtsContiguousPlaylistInsertPosition(
    targetChunkIndex: Int,
    playlistChunkIds: List<Int>,
): Int? {
    if (!canExposeSharedTtsChunkInPlaylist(targetChunkIndex, playlistChunkIds)) return null
    if (targetChunkIndex in playlistChunkIds) return null
    val largerIndex = playlistChunkIds.indexOfFirst { it > targetChunkIndex }
    return if (largerIndex >= 0) largerIndex else playlistChunkIds.size
}

/**
 * A forward skip must wait while its target is still being prefetched and has
 * no playlist slot yet; otherwise the seek would land on stale audio.
 */
fun shouldWaitForSharedInFlightTtsSkip(
    direction: Int,
    isTargetPrefetching: Boolean,
    targetPlaylistIndex: Int?,
): Boolean {
    return direction == 1 && isTargetPrefetching && targetPlaylistIndex == null
}

/** Give up on a chunk after [maxFailures] attempts rather than retrying forever. */
fun shouldGiveUpSharedTtsChunkGeneration(
    failureCount: Int,
    maxFailures: Int = MAX_TTS_CHUNK_GENERATION_FAILURES,
): Boolean {
    return failureCount >= maxFailures
}
