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

import android.content.Context
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.logMediaTransport
import io.github.fpqc.doxa.shared.LocalTtsInterruptionAction
import io.github.fpqc.doxa.shared.LocalTtsInterruptionEvent
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/** Android speech, its queue and its focus/anchor lifetime stay together. */
@UnstableApi
internal class DeviceSpeechPlayback(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val player: Player,
    private val program: SpeechProgram,
    private val projectedDestination: suspend (Int, Int, Int) -> Int?,
) : DirectLocalTtsListener, DirectLocalTtsAudioFocusListener {
    private val directLocalTtsPlayer = DirectLocalTtsPlayer(appContext, this)
    private val directLocalAudioFocusManager = DirectLocalTtsAudioFocusManager(appContext, this)
    private val directLocalPlaybackAnchor = DirectLocalTtsPlaybackAnchor(appContext)
    private val deviceFocus = DeviceSpeechFocus(
        scope, program::current, directLocalAudioFocusManager::requestFocus,
        resume = { held -> startLocalChunk(held.chunkIndex, held.spokenStartOffset, program.advance()) },
        exhausted = { held ->
            Timber.tag(TTS_LOCAL_SPEAK_DIAG_TAG).w("focus-retry-exhausted chunk=${held.chunkIndex}")
            program.state.update { it.copy(
                isLoading = false,
                isPlaying = false,
                errorMessage = appContext.getString(R.string.tts_error_playback, "audio focus")
            ) }
        },
    )
    private var localSpeechRate = 1f
    private var localSpeechPitch = 1f
    private val deviceQueue = DeviceSpeechQueue()

    val interrupted get() = directLocalAudioFocusManager.isInterruptionActive()
    val focusHeld get() = directLocalAudioFocusManager.isFocusHeld()
    val parameters get() = androidx.media3.common.PlaybackParameters(localSpeechRate, localSpeechPitch)

    fun configure(speed: Float, pitch: Float) {
        localSpeechRate = speed
        localSpeechPitch = pitch
    }

    fun start(index: Int, generation: Int, paused: Boolean, listen: Boolean) {
        directLocalTtsPlayer.refreshVoice(listen)
        deviceFocus.reset()
        deviceQueue.reset()
        if (paused) {
            publishLocalChunkState(index, isLoading = false, isPlaying = false)
            program.notifyReaderReady()
        } else startLocalChunk(index, 0, generation)
    }

    fun changeVoice(index: Int, generation: Int, fromDevice: Boolean, listen: Boolean, play: Boolean) {
        directLocalTtsPlayer.stop()
        directLocalTtsPlayer.refreshVoice(listen)
        deviceFocus.clearHeld()
        if (fromDevice) deviceQueue.pause() else deviceQueue.reset()
        if (play) startLocalChunk(index, deviceQueue.offset, generation)
        else if (!fromDevice) publishLocalChunkState(index, isLoading = false, isPlaying = false)
    }

    fun play() {
        if (!PlaybackHandoff.canPublish(PlaybackHost.SPEECH)) return
        if (program.state.value.isPlaying) return
        val chunkIndex = program.state.value.currentChunkIndex.takeIf { it in program.chunks.indices } ?: return
        if (!directLocalAudioFocusManager.requestFocus()) {
            Timber.tag(TTS_LOCAL_SPEAK_DIAG_TAG).i("play-from-transport blocked: audio focus not granted")
            logMediaTransport("tts-transport-play-blocked", "reason=focus-not-granted")
            return
        }
        val generation = program.advance()
        startLocalChunk(chunkIndex, deviceQueue.offset, generation)
    }

    fun pause() {
        deviceFocus.reset()
        pauseLocalSpeech()
    }

    fun abandonFocus() = directLocalAudioFocusManager.abandonFocus()

    fun stop(userInitiated: Boolean) {
        if (userInitiated) directLocalTtsPlayer.shutdown() else directLocalTtsPlayer.stop()
        directLocalAudioFocusManager.abandonFocus()
        directLocalPlaybackAnchor.pause()
        deviceFocus.reset()
        deviceQueue.reset()
    }

    fun release() {
        directLocalAudioFocusManager.abandonFocus()
        directLocalPlaybackAnchor.release()
        directLocalTtsPlayer.release()
    }

    private fun pauseLocalSpeech() {
        program.advance()
        directLocalTtsPlayer.stop()
        directLocalPlaybackAnchor.pause()
        deviceQueue.pause()
        deviceFocus.clearHeld()
        program.state.update { it.copy(isPlaying = false, isLoading = false) }
        Timber.tag(TTS_LOCAL_SPEAK_DIAG_TAG).i(
            "pause chunk=${program.state.value.currentChunkIndex} resumeOffset=${deviceQueue.offset}"
        )
    }

    fun skip(direction: Int) {
        val currentIndex = program.state.value.currentChunkIndex
        val generation = program.generation()
        scope.launch(Dispatchers.Main.immediate) {
            val target = projectedDestination(currentIndex, direction, generation) ?: return@launch
            if (!program.current(generation) || !program.deviceActive) return@launch
            if (target in program.chunks.indices) skipLocalTo(target)
        }
    }

    private fun skipLocalTo(targetIndex: Int) {
        val shouldPlay = program.state.value.isPlaying || program.state.value.isLoading
        val generation = program.advance()
        directLocalTtsPlayer.stop()
        deviceQueue.reset()
        if (shouldPlay) {
            startLocalChunk(targetIndex, 0, generation)
        } else {
            publishLocalChunkState(targetIndex, isLoading = false, isPlaying = false)
            updateLocalMediaItem(targetIndex)
        }

    }

    fun restart() {
        if (!program.deviceActive || !program.state.value.isPlaying) return
        val chunkIndex = program.state.value.currentChunkIndex.takeIf { it in program.chunks.indices } ?: return
        val generation = program.advance()
        directLocalTtsPlayer.stop()
        startLocalChunk(chunkIndex, deviceQueue.offset, generation)
    }

    private fun startLocalChunk(chunkIndex: Int, spokenStartOffset: Int, generation: Int) {
        if (!PlaybackHandoff.canPublish(PlaybackHost.SPEECH)) return
        val chunk = program.chunks.getOrNull(chunkIndex) ?: return
        val spokenText = chunk.spokenText.ifBlank { chunk.text }
        val safeOffset = spokenStartOffset.coerceIn(0, spokenText.length)
        val utterance = deviceQueue.begin(generation, chunkIndex, safeOffset)
        if (safeOffset >= spokenText.length) {
            handleLocalChunkDone(utterance)
            return
        }
        if (!directLocalAudioFocusManager.requestFocus()) {
            Timber.tag(TTS_LOCAL_SPEAK_DIAG_TAG).i(
                "speak-blocked-no-focus chunk=$chunkIndex generation=$generation"
            )
            logMediaTransport("tts-speak-blocked-no-focus", "chunk=$chunkIndex generation=$generation")
            publishLocalChunkState(chunkIndex, true, false, safeOffset)
            deviceFocus.hold(utterance)
            return
        }
        deviceFocus.clearHeld()
        directLocalPlaybackAnchor.start()
        publishLocalChunkState(chunkIndex, true, false, safeOffset)
        updateLocalMediaItem(chunkIndex)
        val id = utterance.engineId()
        Timber.tag(TTS_LOCAL_SPEAK_DIAG_TAG).i(
            "speak-request id=$id chars=${spokenText.length - safeOffset}"
        )
        directLocalTtsPlayer.speak(
            text = spokenText.substring(safeOffset),
            utteranceId = id,
            rate = localSpeechRate,
            pitch = localSpeechPitch,
            queueMode = android.speech.tts.TextToSpeech.QUEUE_FLUSH
        )
        if (program.dispatch == null) enqueueLocalLookahead()
    }

    private fun enqueueLocalLookahead() {
        val next = deviceQueue.lookahead(program.chunks.size) ?: return
        val chunk = program.chunks[next.chunkIndex]
        val spokenText = chunk.spokenText.ifBlank { chunk.text }
        directLocalPlaybackAnchor.start()
        directLocalTtsPlayer.speak(
            text = spokenText,
            utteranceId = next.engineId(),
            rate = localSpeechRate,
            pitch = localSpeechPitch,
            queueMode = android.speech.tts.TextToSpeech.QUEUE_ADD
        )
    }

    private fun publishLocalChunkState(
        chunkIndex: Int, isLoading: Boolean, isPlaying: Boolean, spokenOffset: Int = 0,
    ) {
        val chunk = program.chunks.getOrNull(chunkIndex) ?: return
        program.state.update { it.atUnit(chunk).copy(
            isLoading = isLoading,
            isPlaying = isPlaying,
            currentText = chunk.text,
            errorMessage = null,
            currentChunkIndex = chunkIndex,
            totalChunks = program.chunks.size,
            bookProgressPercent = program.publication.progress(program.chunks, chunkIndex),
            sourceCfi = chunk.sourceCfi,
            startOffsetInSource = chunk.startOffsetInSource,
            currentWordSourceCfi = chunk.sourceCfi,
            currentWordEndOffset = -1,
            currentWordStartOffset = resolveLocalTtsSourceOffset(
                chunk.startOffsetInSource, spokenOffset, 0, chunk.spokenText.ifBlank { chunk.text } == chunk.text,
            ),
            sessionFinished = false
        ) }
    }

    private fun updateLocalMediaItem(chunkIndex: Int) {
        val chunk = program.chunks.getOrNull(chunkIndex) ?: return
        player.setMediaItem(program.publication.mediaItem(appContext, chunk, chunkIndex, program.chunks, audioFile = null))
    }

    override fun onReady(generation: Int, chunkIndex: Int) {
        scope.launch(Dispatchers.Main) {
            if (!program.current(generation) || program.mode != TtsMode.BASE) return@launch
            Timber.tag(TTS_LOCAL_SPEAK_DIAG_TAG).i("ready generation=$generation chunk=$chunkIndex")
        }
    }

    override fun onStart(utterance: LocalTtsUtterance) {
        scope.launch(Dispatchers.Main) {
            if (!program.current(utterance.generation) || program.mode != TtsMode.BASE) return@launch
            if (!deviceQueue.start(utterance)) return@launch
            if (program.dispatch == null) enqueueLocalLookahead()
            publishLocalChunkState(utterance.chunkIndex, false, true, utterance.spokenStartOffset)
            program.notifyReaderReady()
            updateLocalMediaItem(utterance.chunkIndex)
        }
    }

    override fun onRangeStart(utterance: LocalTtsUtterance, start: Int, end: Int) {
        scope.launch(Dispatchers.Main) {
            if (!program.current(utterance.generation) || program.mode != TtsMode.BASE) return@launch
            if (utterance.chunkIndex != program.state.value.currentChunkIndex) return@launch
            val chunk = program.chunks.getOrNull(utterance.chunkIndex) ?: return@launch
            if (!deviceQueue.range(utterance, start, chunk.spokenText.ifBlank { chunk.text }.length)) return@launch
            val sourceOffset = resolveLocalTtsSourceOffset(
                sourceStartOffset = chunk.startOffsetInSource,
                spokenStartOffset = utterance.spokenStartOffset,
                rangeStart = start,
                visibleTextMatchesSpokenText = chunk.spokenText.ifBlank { chunk.text } == chunk.text
            )
            program.state.update { it.copy(
                currentWordSourceCfi = chunk.sourceCfi,
                currentWordStartOffset = sourceOffset,
                currentWordEndOffset = localWordEnd(
                    chunk.startOffsetInSource, utterance.spokenStartOffset, start, end,
                    chunk.text, chunk.spokenText
                )
            ) }
        }
    }

    override fun onDone(utterance: LocalTtsUtterance) {
        scope.launch(Dispatchers.Main) {
            if (!program.current(utterance.generation) || program.mode != TtsMode.BASE) return@launch
            handleLocalChunkDone(utterance)
        }
    }

    private fun handleLocalChunkDone(utterance: LocalTtsUtterance) {
        scope.launch(Dispatchers.Main.immediate) {
            if (!deviceQueue.done(utterance)) return@launch
            val queued = program.dispatch == null && deviceQueue.hasNext
            val next = projectedDestination(utterance.chunkIndex, 1, utterance.generation) ?: return@launch
            if (!program.current(utterance.generation) || !program.deviceActive) return@launch
            if (next !in program.chunks.indices) completeLocalSpeech()
            else if (queued) enqueueLocalLookahead()
            else startLocalChunk(next, 0, program.advance())
        }
    }

    private fun completeLocalSpeech() {
        deviceQueue.reset()
        directLocalPlaybackAnchor.pause()
        program.state.update { it.copy(
            isLoading = false,
            isPlaying = false,
            currentWordSourceCfi = null,
            currentWordStartOffset = -1,
            currentWordEndOffset = -1,
            sessionFinished = true,
            completionRequest = if (it.sessionFinished) it.completionRequest else ReaderSpeechRequests.current(),
            completionCount = nextTtsCompletionCount(it.completionCount, it.sessionFinished)
        ) }
        Timber.tag(TTS_LOCAL_SPEAK_DIAG_TAG).i("session-finished")
    }

    override fun onError(utterance: LocalTtsUtterance?, errorCode: Int) {
        scope.launch(Dispatchers.Main) {
            if (!program.deviceActive || utterance == null ||
                !program.current(utterance.generation) || !deviceQueue.owns(utterance)) return@launch
            // Invalidate the queued lookahead too. Otherwise onStart can silently
            // skip the failed sentence and clear the error again.
            pause()
            directLocalAudioFocusManager.abandonFocus()
            program.state.update { it.copy(
                errorMessage = appContext.getString(localSpeechErrorMessage(errorCode), errorCode)
            ) }
        }
    }

    override fun onLocalTtsInterruptionBegan() {
        if (!PlaybackHandoff.canPublish(PlaybackHost.SPEECH)) return
        if (program.state.value.playbackSource == "READER") {
            ReaderSpeechRequests.interruptedBook = program.publication.bookId
            program.visibleReader()?.interruption(true)
        }
        if (!program.deviceActive) return
        val action = deviceFocus.transition(
            LocalTtsInterruptionEvent.Began(playbackWasActive = program.state.value.isPlaying || program.state.value.isLoading)
        )
        Timber.tag(TTS_LOCAL_SPEAK_DIAG_TAG).i("interruption-began action=$action")
        logMediaTransport(
            "tts-interruption-began",
            "action=$action"
        )
        if (action == LocalTtsInterruptionAction.PAUSE) {
            pauseLocalSpeech()
        }
    }

    override fun onLocalTtsFocusLost() {
        // The focus listener runs on the main looper. Invalidate queued utterances before
        // an engine completion can advance the chunk or request focus again.
        if (!program.deviceActive) return
        program.notifyReaderPause()
        ReaderSpeechRequests.interruptedBook = null
        program.visibleReader()?.interruption(false)
        val action = deviceFocus.transition(LocalTtsInterruptionEvent.PermanentLoss)
        if (action == LocalTtsInterruptionAction.PAUSE) pauseLocalSpeech()
    }

    override fun onLocalTtsInterruptionEnded(canResume: Boolean) {
        ReaderSpeechRequests.interruptedBook = null
        program.visibleReader()?.interruption(false)
        val action = deviceFocus.transition(
            LocalTtsInterruptionEvent.Ended(systemAllowsResume = canResume)
        )
        Timber.tag(TTS_LOCAL_SPEAK_DIAG_TAG).i("interruption-ended canResume=$canResume action=$action")
        logMediaTransport(
            "tts-interruption-ended",
            "canResume=$canResume action=$action"
        )
        if (program.readerSuppressesPlayback()) return
        if (action == LocalTtsInterruptionAction.RESUME) {
            play()
        } else if (canResume) {
            // The interruption began while nothing was playing (a chapter had just ended),
            // so the policy has nothing to resume; the held chunk still has to be spoken.
            deviceFocus.resumeHeld()
        }
    }

    override fun onLocalTtsOutputBecameNoisy() {
        if (!program.deviceActive) return
        program.notifyReaderPause()
        val action = deviceFocus.transition(
            LocalTtsInterruptionEvent.OutputBecameNoisy(playbackWasActive = program.state.value.isPlaying || program.state.value.isLoading)
        )
        Timber.tag(TTS_LOCAL_SPEAK_DIAG_TAG).i("interruption-noisy action=$action")
        logMediaTransport("tts-interruption-noisy", "action=$action")
        if (action == LocalTtsInterruptionAction.PAUSE) {
            pauseLocalSpeech()
        }
    }

}
