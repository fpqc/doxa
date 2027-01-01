package io.github.fpqc.doxa.tts

import android.app.Application
import android.media.AudioManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class DeviceSpeechFocusRequestTest {
    @Test fun abandonedRequestCannotInterruptReplacementPlayback() {
        val app = RuntimeEnvironment.getApplication()
        val audio = shadowOf(requireNotNull(app.getSystemService(AudioManager::class.java)))
        val events = mutableListOf<String>()
        val focus = DirectLocalTtsAudioFocusManager(app, object : DirectLocalTtsAudioFocusListener {
            override fun onLocalTtsInterruptionBegan() { events.add("pause") }
            override fun onLocalTtsInterruptionEnded(canResume: Boolean) { events.add("gain") }
            override fun onLocalTtsFocusLost() { events.add("loss") }
            override fun onLocalTtsOutputBecameNoisy() { events.add("noisy") }
        })
        try {
            assertTrue(focus.requestFocus())
            val old = audio.lastAudioFocusRequest.listener
            focus.abandonFocus()
            assertTrue(focus.requestFocus())
            val active = audio.lastAudioFocusRequest.listener
            old.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
            old.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
            old.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
            assertTrue(events.toString(), events.isEmpty())
            assertTrue(focus.isFocusHeld())
            active.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
            active.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
            assertEquals(listOf("pause", "gain"), events)
        } finally {
            focus.abandonFocus()
        }
    }
}
