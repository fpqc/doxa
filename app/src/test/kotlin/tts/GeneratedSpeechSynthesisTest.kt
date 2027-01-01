package io.github.fpqc.doxa.tts

import android.app.Application
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import java.io.File
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class GeneratedSpeechSynthesisTest {
    private val calls = mutableListOf<Int>()
    private val published = mutableListOf<Int>()
    private val errors = mutableListOf<String?>()
    private var generation = 1
    private val state = MutableStateFlow(TtsPlaybackManager.TtsState(isLoading = true))
    private fun plan(index: Int) = GeneratedSpeechPlan(
        index, TtsChunk("line $index", "cfi", 0), 4, TtsBookMetadata(bookTitle = "Title"),
        "voice", TtsPlaybackManager.TtsMode.CLOUD,
    )
    private fun ready(index: Int) = TtsAudioData(File("cached_chunk_$index"), "", null)
    private fun missing() = TtsAudioData(null, null, null, "missing")

    private fun TestScope.synthesis(audio: suspend (Int) -> TtsAudioData): GeneratedSpeechSynthesis {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val lifetime = TtsPlaybackLifetime(dispatcher)
        val cache = GeneratedSpeechCache(lifetime, dispatcher)
        val item = MediaItem.Builder().setMediaId("0").build()
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "getMediaItemCount" -> 1
                "getMediaItemAt", "getCurrentMediaItem" -> item
                else -> error(method.name)
            }
        } as Player
        val playlist = GeneratedSpeechPlaylist(player, cache, { it == generation }) { _, _ -> null }
        return GeneratedSpeechSynthesis(
            lifetime, cache, playlist, state,
            { _, _, index, _, _, _, _ -> calls.add(index); audio(index) },
            { error("missing title") },
            { result -> errors.add(result.toString()) },
            dispatcher, dispatcher,
        )
    }

    private fun GeneratedSpeechSynthesis.start() {
        val ticket = generation
        prefetch(0, 4, { ticket == generation }, ::plan) { index, _ -> published.add(index) }
    }

    @Test fun missingSuccessorBlocksTailAndRetriesOnlyWhileBuffering() = runTest {
        val speech = synthesis { if (calls.size == 1) missing() else ready(it) }
        speech.start()
        advanceTimeBy(1000)
        assertEquals(listOf(1), calls)
        assertTrue(errors.isEmpty())
        runCurrent()
        assertEquals(listOf(1, 1, 2, 3), calls)
        assertEquals(listOf(1, 2, 3), published)
        assertTrue(speech.pending.isEmpty())
    }

    @Test fun cancelRetiresMissingRetryEvenWithinSameGeneration() = runTest {
        val speech = synthesis { missing() }
        speech.start()
        runCurrent()
        speech.cancel()
        advanceTimeBy(1001)
        assertEquals(listOf(1), calls)
    }

    @Test fun noRetryAfterBufferingEnds() = runTest {
        val speech = synthesis { missing() }
        speech.start()
        runCurrent()
        state.value = state.value.copy(isLoading = false)
        advanceTimeBy(1001)
        assertEquals(listOf(1), calls)
    }

    @Test fun providerLimitIsNotTreatedAsMissingAudio() = runTest {
        val speech = synthesis { missing().copy(error = "RATE_LIMITED:1") }
        val result = speech.prepare(plan(0), GeneratedSpeechPlan.Use.FIRST) { true }
        assertTrue(result is GeneratedSpeechPlan.Result.Blocked)
        assertEquals(1000L, testScheduler.currentTime)
        assertNull(speech.prepare(plan(0), GeneratedSpeechPlan.Use.RETRY) { true })
        assertEquals(1000L, testScheduler.currentTime)
        assertEquals(2, errors.size)
    }

    @Test fun heldOldGenerationCannotUnregisterOrPublishOverReplacement() = runTest {
        val old = CompletableDeferred<Unit>()
        val replacement = CompletableDeferred<Unit>()
        val speech = synthesis {
            if (calls.size == 1) withContext(NonCancellable) { old.await() }
            else replacement.await()
            ready(it)
        }
        speech.start()
        runCurrent()
        generation++
        speech.cancel()
        speech.start()
        runCurrent()
        old.complete(Unit)
        runCurrent()
        assertTrue(published.isEmpty())
        assertTrue(1 in speech.pending)
        replacement.complete(Unit)
        runCurrent()
        assertEquals(listOf(1, 1, 2, 3), calls)
        assertEquals(listOf(1, 2, 3), published)
    }
}
