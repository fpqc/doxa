package io.github.fpqc.doxa.tts

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.util.UnstableApi
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Opt in with -e speech true on an idle Test profile with device speech configured.
 * Exercises the reader service across source boundaries without a library row or saved position. */
@OptIn(UnstableApi::class)
class ReaderBackgroundSpeechTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun localPlaybackCrossesSourcesAfterTwoBackgroundPauses() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("speech") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = compose.activity
        val routing = activity.getSharedPreferences("media_button_routing", Context.MODE_PRIVATE)
        val previous = routing.getString("last_playback_service", null)
        val id = "speech-test-${UUID.randomUUID()}"
        val chunks = List(12) { index ->
            TtsChunk(
                text = "Marker $index. The lighthouse stands beside the harbor.",
                sourceCfi = "/4/${2 * (index % 4 + 1)}",
                startOffsetInSource = 0,
                sentenceId = ((index / 4).toLong() shl 32) + index,
                sectionTitle = "Chapter ${index / 4 + 1}",
            )
        }
        lateinit var controller: TtsController
        instrumentation.runOnMainSync { controller = TtsController(activity) }

        suspend fun awaitChunk(index: Int, playing: Boolean, timeout: Long = 30_000L) {
            val state = withTimeoutOrNull(timeout) {
                controller.ttsState.first { state ->
                    state.bookId == id && (state.errorMessage != null || state.sessionFinished ||
                        (!state.isLoading && state.isPlaying == playing && state.currentChunkIndex >= index))
                }
            } ?: error("Timed out awaiting chunk $index playing=$playing, last chunk=${controller.ttsState.value.currentChunkIndex}")
            check(state.errorMessage == null && !state.sessionFinished) { "Playback failed or ended before chunk $index" }
            assertTrue(state.bookStream)
            assertEquals(TtsPlaybackManager.TtsMode.BASE.name, state.ttsMode)
            assertEquals(index, state.currentChunkIndex)
            assertEquals(index / 4, state.chapterIndex)
            assertEquals(chunks[index].text, state.currentText)
        }

        try {
            instrumentation.runOnMainSync {
                controller.start(
                    chunks = chunks,
                    bookTitle = "Background speech test",
                    chapterTitle = chunks.first().sectionTitle,
                    coverImageUri = null,
                    bookId = id,
                    chapterIndex = 0,
                    totalChapters = 3,
                    ttsMode = TtsPlaybackManager.TtsMode.BASE,
                )
            }
            runBlocking {
                awaitChunk(0, true)
                instrumentation.runOnMainSync { assertTrue(activity.moveTaskToBack(true)) }
                for (index in listOf(2, 5)) {
                    awaitChunk(index, true)
                    instrumentation.runOnMainSync { controller.pause() }
                    awaitChunk(index, false, 5_000)
                    delay(600)
                    assertEquals(index, controller.ttsState.value.currentChunkIndex)
                    assertTrue(!controller.ttsState.value.isPlaying)
                    instrumentation.runOnMainSync { controller.resume() }
                    awaitChunk(index, true, 10_000)
                }
                awaitChunk(8, true)
                // A Listen claim must pause the live service even without an audio-focus event.
                instrumentation.runOnMainSync { PlaybackHandoff.claim(PlaybackHost.LISTEN) }
                awaitChunk(8, false, 5_000)
                delay(600)
                assertEquals(PlaybackHost.LISTEN, PlaybackHandoff.owner.value)
                assertEquals(8, controller.ttsState.value.currentChunkIndex)
                assertTrue(!controller.ttsState.value.isPlaying)
                instrumentation.runOnMainSync { controller.resume() }
                awaitChunk(8, true, 10_000)
                assertEquals(PlaybackHost.SPEECH, PlaybackHandoff.owner.value)
                awaitChunk(9, true)
            }
        } finally {
            val stopped = CompletableDeferred<Unit>()
            try {
                instrumentation.runOnMainSync { controller.stop { stopped.complete(Unit) } }
                runBlocking { withTimeout(5_000) { stopped.await() } }
            } finally {
                try {
                    instrumentation.runOnMainSync { controller.release() }
                } finally {
                    check(routing.edit().putString("last_playback_service", previous).commit())
                }
            }
        }
    }
}
