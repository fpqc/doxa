package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState

// Word ticks change only paint in paginated mode. Keep the CFI, utterance, playback
// controls and completion edges observable by the host. Navigation and saves read
// the exact offset directly from the lifecycle-bound state when invoked.
internal fun readerSpeechState(live: State<TtsState>, vertical: Boolean): State<TtsState> =
    if (vertical) live else derivedStateOf(structuralEqualityPolicy()) {
        val state = live.value
        if (state.currentWordStartOffset == -1 && state.currentWordEndOffset == -1) state
        else state.copy(currentWordStartOffset = -1, currentWordEndOffset = -1)
    }

internal fun playbackWordReader(live: State<TtsState>): (SharedPlaybackFragment) -> SharedPlaybackFragment =
    { band ->
        val state = live.value
        band.withWord(state.currentWordSourceCfi, state.currentWordStartOffset, state.currentWordEndOffset)
    }
