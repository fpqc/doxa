package io.github.fpqc.doxa

import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class PlaybackHost { SPEECH, LISTEN, NARRATION }

/**
 * Serialize commands on the player looper. Opening a sheet, preparing media and gaining
 * audio focus never claim playback. Pausing keeps ownership so Play resumes the same host.
 * No stack of former owners is kept: a displaced player needs a new explicit Play.
 */
internal open class PlaybackPriority(private val invalidateSpeech: () -> Unit = {}) {
    private class Registration(val host: PlaybackHost, val yieldPlayback: () -> Unit)
    private val listeners = mutableSetOf<Registration>()
    private val selected = MutableStateFlow<PlaybackHost?>(null)
    val owner = selected.asStateFlow()

    @Volatile var version: Long = 0L
        private set

    fun register(host: PlaybackHost, yieldPlayback: () -> Unit): () -> Unit {
        val registration = Registration(host, yieldPlayback)
        listeners.add(registration)
        return { listeners.remove(registration) }
    }

    fun canPublish(host: PlaybackHost) = owner.value.let { it == null || it == host }

    fun claim(host: PlaybackHost) {
        val command = ++version
        val previous = selected.value
        selected.value = host
        if (command != version) return
        if (previous == PlaybackHost.SPEECH && host != previous) invalidateSpeech()
        // A callback may unregister itself or trigger another explicit command.
        for (listener in listeners.toList()) {
            if (command != version) return
            if (listener.host != host && listener in listeners) listener.yieldPlayback()
        }
    }
}

internal object PlaybackHandoff : PlaybackPriority(ReaderSpeechRequests::invalidate)
