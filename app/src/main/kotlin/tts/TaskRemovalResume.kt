package io.github.fpqc.doxa.tts

import android.content.Context
import io.github.fpqc.doxa.SourceResume
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.TtsChunk

/** The service can outlive both the reader and its pending viewport writes. Keep a
 * local restart point even when Android kills the process without a callback. */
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
        write(context, requireNotNull(state.bookId), point, flush = true)
    }

    internal fun write(context: Context, book: String, point: SourcePoint, flush: Boolean) {
        val edit = prefs(context).edit().putString(book,
            "${System.currentTimeMillis()}:${point.sourceIndex}:${point.offset}")
        if (!flush) edit.apply()
        else if (!edit.commit()) timber.log.Timber.w("Could not save Read Aloud resume point at task removal")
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

/** Speech units never span paragraph blocks. A long block can have several units.
 * Coalesce word callbacks and short units without saving a synthetic word offset. */
internal class SpeechCheckpointWriter {
    private var book: String? = null
    private var block: String? = null
    private var last: SourcePoint? = null

    fun next(state: TtsPlaybackManager.TtsState, units: List<TtsChunk>): SourcePoint? {
        val point = TaskRemovalResume.checkpoint(state, units, TaskRemovalResume.detachedBook != state.bookId)
        if (point == null) {
            if (state.sessionFinished || state.bookId != book || TaskRemovalResume.detachedBook == book) last = null
            return null
        }
        val previous = last
        if (previous != null && state.bookId == book && previous.sourceIndex == point.sourceIndex) {
            if (point.offset == previous.offset) return null
            if (!state.sourceCfi.isNullOrBlank() && state.sourceCfi == block &&
                point.offset - previous.offset in 1 until 1000) return null
        }
        book = state.bookId
        block = state.sourceCfi
        last = point
        return point
    }

    fun observe(context: Context, state: TtsPlaybackManager.TtsState, units: List<TtsChunk>) {
        val point = next(state, units) ?: return
        try {
            TaskRemovalResume.write(context, requireNotNull(state.bookId), point, flush = false)
        } catch (failure: RuntimeException) {
            last = null
            timber.log.Timber.w(failure, "Could not checkpoint Read Aloud")
        }
    }
}
