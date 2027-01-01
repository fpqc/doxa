package io.github.fpqc.doxa.audiobook

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Only the most recent player opening can select a book or start it on a delayed connection. */
internal class ImportedBookOpen(
    private val scope: CoroutineScope,
    private val state: StateFlow<AudiobookPlaybackState>,
) {
    private var pending: Job? = null

    fun select(bookId: String, load: () -> Unit, autoPlay: (() -> Unit)?): Job {
        cancel()
        return scope.launch {
            if (!state.first { it.connected || it.error != null }.connected) return@launch
            load()
            if (autoPlay == null) return@launch
            val selected = state.first { !it.connected || it.error != null || it.bookId == bookId }
            if (selected.connected && selected.error == null && !selected.isPlaying) autoPlay()
        }.also { pending = it }
    }

    fun cancel() {
        pending?.cancel()
        pending = null
    }
}
