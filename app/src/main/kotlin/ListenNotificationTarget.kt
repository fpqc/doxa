package io.github.fpqc.doxa

import androidx.annotation.MainThread
import io.github.fpqc.doxa.data.RecentFileItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** A Listen notification opens a sheet over any route, independent of pending reader opens. */
internal class ListenNotificationTarget(private val state: MutableStateFlow<ReaderScreenState>) {
    private class Request(val bookId: String)
    private var pending: Request? = null

    @MainThread
    suspend fun open(bookId: String, load: suspend (String) -> RecentFileItem?, missing: () -> String) {
        val request = Request(bookId)
        pending = request
        try {
            val item = load(bookId)
            if (pending !== request) return
            if (item != null) state.update { it.copy(pendingAudiobookTtsPlayerTarget = item) }
            else state.update { it.copy(errorMessage = missing()) }
        } finally {
            if (pending === request) pending = null
        }
    }

    @MainThread
    fun dismiss(bookId: String) {
        if (pending?.bookId == bookId) pending = null
        state.update {
            if (it.pendingAudiobookTtsPlayerTarget?.bookId == bookId) it.copy(pendingAudiobookTtsPlayerTarget = null)
            else it
        }
    }
}
