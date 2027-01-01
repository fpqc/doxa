package io.github.fpqc.doxa.tts

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TTS_FOREGROUND_IDLE_GRACE_MS = 15_000L

/** Main looper only. A fallback start has one chance to stop an unclaimed foreground service. */
internal class TtsForegroundIdleStop(
    private val scope: CoroutineScope,
    private val playbackInactive: () -> Boolean,
    private val stop: (startId: Int) -> Unit,
) {
    private var playbackExpected = false
    private var pending: Job? = null

    fun arm(startId: Int) {
        pending?.cancel()
        pending = scope.launch {
            delay(TTS_FOREGROUND_IDLE_GRACE_MS)
            pending = null
            if (!playbackExpected && playbackInactive()) stop(startId)
        }
    }

    fun preparing() {
        playbackExpected = true
        cancelPending()
    }

    fun stopped() {
        playbackExpected = false
        cancelPending()
    }

    private fun cancelPending() {
        pending?.cancel()
        pending = null
    }
}
