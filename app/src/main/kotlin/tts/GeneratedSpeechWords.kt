package io.github.fpqc.doxa.tts

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Keep position reads and highlight writes on the player looper. A prefetch flush
 * changes the synthesis generation without retiring the playing item. */
@UnstableApi
internal class GeneratedSpeechWords(
    private val scope: CoroutineScope,
    private val player: Player,
    private val state: MutableStateFlow<TtsPlaybackManager.TtsState>,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main,
) {
    private var tracking: Job? = null

    fun stop() {
        tracking?.cancel()
        tracking = null
    }

    fun follow(item: MediaItem?) {
        stop()
        val extras = item?.mediaMetadata?.extras ?: return
        val source = extras.getString("sourceCfi") ?: return
        val times = extras.getDoubleArray(KEY_WORD_TIMESTAMPS) ?: return
        val offsets = extras.getIntArray(KEY_WORD_OFFSETS) ?: return
        if (times.isEmpty() || times.size != offsets.size) return
        tracking = scope.launch(dispatcher) {
            while (true) {
                val position = player.currentPosition
                val index = times.indexOfLast { (it * 1000).toLong() <= position }
                if (index >= 0) {
                    val offset = offsets[index]
                    state.update {
                        if (it.currentWordSourceCfi == source && it.currentWordStartOffset == offset) it
                        else it.copy(currentWordSourceCfi = source, currentWordStartOffset = offset, currentWordEndOffset = -1)
                    }
                }
                delay(50)
            }
        }
    }
}
