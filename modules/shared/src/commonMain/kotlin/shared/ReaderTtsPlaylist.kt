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

/** Scan a live timeline once. A later slot can still contain the target itself. */
inline fun resolveSharedTtsContiguousPlaylistInsertPosition(
    targetChunkIndex: Int,
    itemCount: Int,
    chunkAt: (Int) -> Int,
): Int? {
    if (targetChunkIndex < 0) return null
    var contiguous = targetChunkIndex == 0
    var insertion = itemCount
    for (slot in 0 until itemCount) {
        val chunk = chunkAt(slot)
        if (chunk == targetChunkIndex) return null
        if (chunk == targetChunkIndex - 1) contiguous = true
        if (chunk > targetChunkIndex && insertion == itemCount) insertion = slot
    }
    return if (contiguous) insertion else null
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
