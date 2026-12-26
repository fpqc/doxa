package io.github.fpqc.doxa.tts

import android.content.Context
import io.github.fpqc.doxa.SourceResume
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.TtsChunk

/** The service can outlive both the reader and its pending viewport writes. Only
 * bridge that gap on task dismissal, never on a normal pause or notification stop. */
internal object TaskRemovalResume {
    // Main looper only. A deliberately detached reader owns its browsing position.
    var detachedBook: String? = null

    fun checkpoint(state: TtsPlaybackManager.TtsState, units: List<TtsChunk>, attached: Boolean): SourcePoint? {
        if (state.playbackSource != "READER" || !state.bookStream || !state.isPlaying ||
            state.sessionFinished || state.bookId.isNullOrBlank() || !attached) return null
        val unit = units.getOrNull(state.currentChunkIndex) ?: return null
        val source = unit.sourceIndex ?: return null
        val start = unit.authored?.start ?: return null
        if (source != state.chapterIndex || source < 0 || start < 0 || state.sourceCfi != unit.sourceCfi ||
            state.startOffsetInSource != unit.startOffsetInSource) return null
        return SourcePoint(source, start)
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("reader_task_resume", Context.MODE_PRIVATE)

    fun save(context: Context, state: TtsPlaybackManager.TtsState, units: List<TtsChunk>) {
        val point = checkpoint(state, units, detachedBook != state.bookId) ?: return
        // No service coroutine is guaranteed to run after stopSelf. Persist a single
        // small record before returning, without waiting for the reader's coroutine scope.
        if (!prefs(context).edit().putString(state.bookId,
                "${System.currentTimeMillis()}:${point.sourceIndex}:${point.offset}").commit()) {
            timber.log.Timber.w("Could not save Read Aloud resume point at task removal")
        }
    }

    fun decode(value: String, modified: Long): SourceResume? {
        val parts = value.split(':')
        if (parts.size != 3 || (parts[0].toLongOrNull() ?: return null) <= modified) return null
        val source = parts[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val offset = parts[2].toIntOrNull()?.takeIf { it >= 0 } ?: return null
        return SourceResume.authored(SourcePoint(source, offset))
    }

    fun take(context: Context, item: RecentFileItem?): SourceResume? {
        val book = item ?: return null
        val store = prefs(context)
        val raw = store.getString(book.bookId, null) ?: return null
        store.edit().remove(book.bookId).apply()
        return decode(raw, book.readingPositionModifiedTimestamp)
    }
}
