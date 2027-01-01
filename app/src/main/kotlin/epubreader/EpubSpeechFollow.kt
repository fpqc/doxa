package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState

/** Book-local viewing policy. The speech service owns playback and the Sync
 * controller owns transport. Browsing while detached affects neither. */
internal class EpubSpeechFollow(
    syncEnabled: Boolean,
    private val savedViewport: MutableState<SpeechViewport>,
) {
    private val enabled = mutableStateOf(syncEnabled)
    val syncState: State<Boolean> get() = enabled
    val viewport by savedViewport
    val follows get() = viewport.follows(enabled.value)
    fun followsPages(showBars: Boolean) = follows && (!enabled.value || !showBars)

    // A sentence can change inside the same CFI before Compose cancels its old
    // effect. Word highlights alone must never restart a slow page lookup.
    fun currentFor(start: TtsState, live: TtsState): Boolean =
        follows && !live.sessionEndedByStop &&
            start.bookId == live.bookId && start.bookTitle == live.bookTitle &&
            start.playbackSource == live.playbackSource && start.chapterIndex == live.chapterIndex &&
            start.sourceCfi == live.sourceCfi && start.startOffsetInSource == live.startOffsetInSource

    // Distinguish repeated requests for the same reason across a suspended lookup.
    enum class Reason { Restore, Resume, Overlay }
    inner class Request(val reason: Reason) {
        val current get() = pending === this && follows
        fun currentFor(start: TtsState, live: TtsState): Boolean =
            pending === this && this@EpubSpeechFollow.currentFor(start, live)

        fun finish() {
            if (pending === this) cancel()
        }
    }

    var pending by mutableStateOf<Request?>(null)
        private set
    private var restored = false

    fun restore() {
        if (restored) return
        restored = true
        if (follows && pending == null) pending = Request(Reason.Restore)
    }

    fun resume() {
        if (follows) pending = Request(Reason.Resume)
    }

    fun cancel() {
        pending = null
    }

    fun browse(active: Boolean) {
        savedViewport.value = viewport.browse(enabled.value, active)
        if (!follows) cancel()
    }

    fun start() {
        cancel()
        savedViewport.value = SpeechViewport.Attached
    }

    fun returnToSpeech() {
        savedViewport.value = SpeechViewport.Attached
        pending = Request(Reason.Overlay)
    }

    fun sync(on: Boolean) {
        enabled.value = on
        if (on) returnToSpeech() else savedViewport.value = SpeechViewport.Attached
    }
}
