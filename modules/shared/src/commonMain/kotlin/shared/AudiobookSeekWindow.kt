package io.github.fpqc.doxa.shared

/** The thumb and time labels are relative. Playback, saved positions and bookmarks are absolute. */
internal data class AudiobookSeekWindow(val startMs: Long, val endMs: Long, val chapterIndex: Int?) {
    val durationMs get() = endMs - startMs
    fun elapsedMs(positionMs: Long) = positionMs.coerceIn(startMs, endMs) - startMs
    fun positionMs(elapsed: Float): Long = when {
        elapsed >= durationMs.toFloat() -> endMs
        else -> startMs + elapsed.toLong().coerceIn(0L, durationMs)
    }
}

internal fun List<SharedAudiobookChapter>.seekWindow(positionMs: Long, durationMs: Long): AudiobookSeekWindow {
    val book = AudiobookSeekWindow(0, durationMs.coerceAtLeast(0), null)
    val index = indexOfLast { it.startMs <= positionMs }
    val chapter = getOrNull(index) ?: return book
    val start = chapter.startMs
    val limit = minOf(getOrNull(index + 1)?.startMs ?: durationMs, durationMs)
    val end = minOf(chapter.endMs?.takeIf { it > start } ?: limit, limit)
    if (start < 0 || end <= start || positionMs > end || (positionMs == end && end < durationMs)) return book
    return AudiobookSeekWindow(start, end, index)
}
