package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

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

    // Distinguish repeated requests for the same reason across a suspended lookup.
    enum class Reason { Restore, Resume, Overlay }
    inner class Request(val reason: Reason) {
        val current get() = pending === this && follows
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

    fun attach() {
        savedViewport.value = SpeechViewport.Attached
    }

    fun returnToSpeech() {
        attach()
        pending = Request(Reason.Overlay)
    }

    fun sync(on: Boolean) {
        enabled.value = on
        if (on) returnToSpeech() else attach()
    }
}
