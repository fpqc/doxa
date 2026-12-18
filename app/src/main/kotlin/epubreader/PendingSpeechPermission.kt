package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.tts.ReaderSpeechRequests

internal class PendingSpeechPermission {
    private var request = -1L
    private var start: (() -> Unit)? = null

    var showRationale by mutableStateOf(false)
        private set

    fun request(canStart: Boolean, rationale: () -> Boolean, launch: () -> Unit, start: () -> Unit) {
        if (canStart) {
            clear()
            start()
            return
        }
        queue(start)
        showRationale = rationale()
        if (!showRationale) launch()
    }

    fun hideRationale() { showRationale = false }

    fun queue(action: () -> Unit) {
        request = ReaderSpeechRequests.next()
        start = action
    }

    fun onDetach(previous: Long, detached: Long) {
        if (request == previous) request = detached
    }

    fun complete() {
        val action = start
        clear()
        if (ReaderSpeechRequests.valid(request)) action?.invoke()
    }

    fun clear() {
        hideRationale()
        start = null
    }
}
