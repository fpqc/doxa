package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState

/** One pane. Only the live playback controls need every utterance and word tick. */
internal class PdfSpeechChrome {
    var playback by mutableStateOf(TtsState())
        private set
    var sessionActive by mutableStateOf(false)
        private set
    var playingOrLoading by mutableStateOf(false)
        private set
    val speakerId by derivedStateOf(structuralEqualityPolicy()) { playback.speakerId }

    // The split reader shares one controller. A different pane may start reading
    // during drawer dismissal, even if this book owned playback at focus loss.
    suspend fun loseFocus(
        bookId: String,
        closeDrawer: suspend () -> Unit,
        currentBook: () -> String?,
        stop: () -> Unit,
    ) {
        val owned = playback.bookId == bookId
        closeDrawer()
        if (owned && currentBook() == bookId) stop()
    }

    fun update(state: TtsState, belongsToPane: Boolean, autoPaging: Boolean) {
        playback = state
        sessionActive = belongsToPane && (
            autoPaging || (state.playbackSource == "READER" && (state.currentText != null || state.isLoading))
        )
        playingOrLoading = belongsToPane && (state.isPlaying || state.isLoading || autoPaging)
    }
}
