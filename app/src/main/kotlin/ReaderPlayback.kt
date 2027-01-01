package io.github.fpqc.doxa

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.derivedStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.flow.StateFlow

/** Keep the suspended transport's saved cursor out of the active reader controls. */
@Composable
internal fun StateFlow<TtsState>.readerPlayback(): State<TtsState> {
    val speech = collectAsStateWithLifecycle()
    val owner = PlaybackHandoff.owner.collectAsStateWithLifecycle()
    return remember(speech, owner) {
        val inactive = TtsState()
        derivedStateOf {
            when (owner.value) {
                null, PlaybackHost.SPEECH -> speech.value
                else -> inactive
            }
        }
    }
}

internal fun requestReaderSpeech(): Long {
    PlaybackHandoff.claim(PlaybackHost.SPEECH)
    return ReaderSpeechRequests.next()
}
