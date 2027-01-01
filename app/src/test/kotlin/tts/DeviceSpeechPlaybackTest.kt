package io.github.fpqc.doxa.tts

import android.app.Application
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class DeviceSpeechPlaybackTest {
    @Test fun silentOnlyUnitFinishesBeforeAnyEngineStart() = runTest {
        val program = SpeechProgram(MutableStateFlow(TtsPlaybackManager.TtsState()), TtsPlaybackManager.TtsMode.BASE)
        program.begin(
            listOf(TtsChunk("", "silent", 0)), TtsBookMetadata(), TtsPlaybackManager.TtsMode.BASE,
            "device", "READER", continuation = false,
        )
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            error("Unexpected player operation ${method.name}")
        } as Player
        val output = DeviceSpeechPlayback(RuntimeEnvironment.getApplication(), this, player, program) { _, _, _ -> 1 }
        try {
            output.start(0, program.advance(), paused = false, listen = false)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(program.state.value.sessionFinished)
            assertFalse(program.state.value.isLoading)
            assertEquals(1L, program.state.value.completionCount)
        } finally {
            output.stop(userInitiated = true)
            output.release()
        }
    }

    @Test fun pendingSkipAndEngineCallbacksCannotReplaceNewPausedVoice() = runTest {
        val program = SpeechProgram(MutableStateFlow(TtsPlaybackManager.TtsState()), TtsPlaybackManager.TtsMode.BASE)
        program.chunks = listOf(TtsChunk("One", "a", 0), TtsChunk("Two", "b", 10))
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            error("Unexpected player operation ${method.name}")
        } as Player
        val target = CompletableDeferred<Int>()
        var waiting = false
        val output = DeviceSpeechPlayback(RuntimeEnvironment.getApplication(), this, player, program) { _, _, _ ->
            waiting = true
            target.await()
        }
        try {
            val generation = program.advance()
            output.start(0, generation, paused = true, listen = false)
            assertEquals("One", program.state.value.currentText)
            output.skip(1)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(waiting)
            output.changeVoice(0, program.advance(), fromDevice = true, listen = false, play = false)
            val replacement = program.state.value
            val late = LocalTtsUtterance(generation, 1, 0)
            output.onStart(late)
            output.onRangeStart(late, 0, 3)
            output.onDone(late)
            output.onError(late, -1)
            target.complete(1)
            shadowOf(Looper.getMainLooper()).idle()
            assertSame(replacement, program.state.value)
            assertFalse(program.state.value.isPlaying)
        } finally {
            target.cancel()
            output.stop(userInitiated = true)
            output.release()
        }
    }
}
