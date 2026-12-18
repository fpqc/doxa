package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.tts.ReaderSpeechRequests

internal class PendingSpeechPermission {
    private var request = -1L
    private var start: (() -> Unit)? = null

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

    fun clear() { start = null }
}
