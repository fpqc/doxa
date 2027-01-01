/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.tts

import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * A natural completion is an event, not a repeatable flag.
 *
 * ExoPlayer, a book-wide speech boundary, or a device utterance can finish a chapter.
 * A continuation carries the count forward so a repeated completion cannot advance twice.
 */
internal fun nextTtsCompletionCount(current: Long, alreadyFinished: Boolean): Long =
    if (alreadyFinished) current else current + 1

/** The two outputs share one cursor and request generation across voice changes. */
@UnstableApi
internal class SpeechProgram(
    val state: MutableStateFlow<TtsPlaybackManager.TtsState>,
    var mode: TtsMode,
) {
    private val version = AtomicInteger(0)
    fun advance() = version.incrementAndGet()
    fun generation() = version.get()
    fun current(generation: Int) = version.get() == generation

    var chunks: List<TtsChunk> = emptyList()
    @Volatile var publication = TtsBookMetadata()
    val generatedActive get() = mode == TtsMode.CLOUD && chunks.isNotEmpty()
    val deviceActive get() = mode == TtsMode.BASE && chunks.isNotEmpty()

    @Volatile var dispatch: SpeechDispatch? = null
        set(value) {
            field?.onFence = null
            if (SpeechDispatch.session.value === field || value != null) SpeechDispatch.session.value = value
            field = value
        }

    var readerLoadRequest: Long? = null

    fun begin(
        units: List<TtsChunk>,
        metadata: TtsBookMetadata,
        output: TtsMode,
        speakerId: String,
        playbackSource: String?,
        continuation: Boolean,
        stream: SpeechDispatch? = null,
    ) {
        chunks = units
        mode = output
        publication = metadata
        dispatch = stream
        // A continuation carries its last event forward so a watcher cannot replay the handoff.
        val previous = state.value.takeIf { continuation }
        state.value = TtsPlaybackManager.TtsState(
            isLoading = true,
            bookId = metadata.bookId,
            bookTitle = metadata.bookTitle,
            chapterTitle = metadata.chapterTitle,
            chapterIndex = metadata.chapterIndex,
            totalChapters = metadata.totalChapters,
            pageIndex = metadata.pageIndex,
            totalChunks = units.size,
            bookProgressPercent = metadata.progress(units, -1),
            speakerId = speakerId,
            playbackSource = playbackSource,
            ttsMode = output.name,
            currentText = previous?.currentText,
            bookStream = units.first().sentenceId != null,
            completionCount = previous?.completionCount ?: 0L,
            completionRequest = previous?.completionRequest,
        )
    }

    // Publish failure and stop together. StateFlow can coalesce a separate error update.
    fun stopped(userInitiated: Boolean, errorMessage: String?): TtsPlaybackManager.TtsState {
        val previous = state.value
        return TtsPlaybackManager.TtsState(
            sessionEndedByStop = userInitiated,
            errorMessage = errorMessage,
            speakerId = previous.speakerId,
            ttsMode = mode.name,
            // Watchers compare this counter with the last chapter end handled.
            completionCount = previous.completionCount,
        ).also { state.value = it }
    }

    val awaitingFirstChunk get() = state.value.let { it.isLoading && it.currentChunkIndex == -1 }

    /** A generated player can report a retired item's end before its replacement has a
     * cursor. A generation-checked silent device utterance can finish without onStart. */
    fun finish(index: Int) {
        if (index !in chunks.indices || (mode == TtsMode.CLOUD && awaitingFirstChunk)) return
        state.update { it.copy(
            isPlaying = false,
            isLoading = false,
            currentChunkIndex = index,
            totalChunks = chunks.size,
            bookProgressPercent = publication.progress(chunks, index),
            currentWordSourceCfi = null,
            currentWordStartOffset = -1,
            currentWordEndOffset = -1,
            sessionFinished = true,
            completionRequest = if (it.sessionFinished) it.completionRequest else ReaderSpeechRequests.current(),
            completionCount = nextTtsCompletionCount(it.completionCount, it.sessionFinished),
        ) }
    }

    fun notifyReaderReady() {
        val request = readerLoadRequest ?: return
        readerLoadRequest = null
        visibleReader()?.ready(request)
    }

    fun visibleReader() = ReaderSpeechRequests.reader(publication.bookId, state.value.playbackSource)
    fun readerSuppressesPlayback() =
        !PlaybackHandoff.canPublish(PlaybackHost.SPEECH) || visibleReader()?.suppressPlayback == true
    fun notifyReaderPause() {
        if (state.value.playbackSource == "READER") {
            ReaderSpeechRequests.invalidate()
            visibleReader()?.pause()
        }
    }
}
