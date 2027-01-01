package io.github.fpqc.doxa.tts

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import java.lang.reflect.Proxy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = android.app.Application::class)
class GeneratedSpeechWordsTest {
    private var reads = 0
    private var position = 0L
    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        check(method.name == "getCurrentPosition")
        reads++
        position
    } as Player
    private val state = MutableStateFlow(TtsPlaybackManager.TtsState())
    private fun item(source: String, timed: Boolean = true): MediaItem {
        val extras = Bundle().apply {
            putString("sourceCfi", source)
            if (timed) {
                putDoubleArray(KEY_WORD_TIMESTAMPS, doubleArrayOf(0.0, 0.125))
                putIntArray(KEY_WORD_OFFSETS, intArrayOf(2, 10))
            }
        }
        return MediaItem.Builder().setMediaMetadata(MediaMetadata.Builder().setExtras(extras).build()).build()
    }

    @Test fun wordFollowsSeeksAndStopRetiresPendingSample() = runTest {
        val words = GeneratedSpeechWords(backgroundScope, player, state, StandardTestDispatcher(testScheduler))
        words.follow(item("one"))
        runCurrent()
        assertEquals(2, state.value.currentWordStartOffset)
        position = 125
        advanceTimeBy(50)
        runCurrent()
        assertEquals(10, state.value.currentWordStartOffset)
        position = 124
        advanceTimeBy(50)
        runCurrent()
        assertEquals(2, state.value.currentWordStartOffset)
        words.follow(item("two"))
        words.stop()
        advanceTimeBy(500)
        assertEquals("one", state.value.currentWordSourceCfi)
        assertEquals(3, reads)
    }

    @Test fun untimedReplacementDoesNotPollOrPublishOldHighlight() = runTest {
        val words = GeneratedSpeechWords(backgroundScope, player, state, StandardTestDispatcher(testScheduler))
        words.follow(item("one"))
        words.follow(item("two", timed = false))
        advanceTimeBy(500)
        assertEquals(0, reads)
        assertNull(state.value.currentWordSourceCfi)
    }
}
