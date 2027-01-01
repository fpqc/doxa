package io.github.fpqc.doxa.tts

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** One per service instance. Ordinary Stop leaves the manager available for the next book. */
internal class TtsPlaybackLifetime(dispatcher: CoroutineDispatcher = Dispatchers.IO) {
    private val owner = SupervisorJob()
    private val playback = SupervisorJob(owner)
    val scope = CoroutineScope(dispatcher + playback)
    private val disposal = CoroutineScope(dispatcher + owner)

    // Only the service's main thread initiates release.
    var released = false
        private set

    /** Files already removed from the playlist maps cannot be recovered by the final sweep. */
    fun disposeDetached(delete: () -> Unit) {
        disposal.launch { delete() }
    }

    fun release(stop: () -> Unit, clearRemaining: suspend () -> Unit) {
        if (released) return
        released = true
        try {
            stop()
        } finally {
            playback.cancel()
            disposal.launch {
                // Producers may still be unwinding. Never wait for them on the player looper.
                playback.join()
                clearRemaining()
            }
            owner.complete()
        }
    }
}
