package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlaySpeechTuningTest {
    private val prefs = TestSharedPreferences("tts_speech_rate" to 1.5f, "tts_pitch" to 0.8f)
    private val commands = mutableListOf<Pair<Float, Float>>()
    private val tuning = OverlaySpeechTuning(prefs) { rate, pitch -> commands.add(rate to pitch) }

    @Test
    fun draggingRatePreviewsLocallyAndReleaseKeepsTheLatestPitch() {
        assertEquals(1.5f, tuning.rate)
        tuning.rate = 2f
        assertEquals(1.5f, prefs.getFloat("tts_speech_rate", 0f))
        assertTrue(commands.isEmpty())

        prefs.edit().putFloat("tts_pitch", 1.2f).apply()
        tuning.onSharedPreferenceChanged(prefs, "tts_pitch")
        assertEquals(1.2f, tuning.pitch)
        tuning.commitRate(tuning.rate)
        assertEquals(listOf(2f to 1.2f), commands)
        assertEquals(2f, prefs.getFloat("tts_speech_rate", 0f))
        assertEquals(1.2f, prefs.getFloat("tts_pitch", 0f))
    }

    @Test
    fun pitchResetKeepsAnExternalSpeedChangeEvenBeforeItsNotification() {
        prefs.edit().putFloat("tts_speech_rate", 2.2f).apply()
        tuning.commitPitch(1f)
        assertEquals(listOf(2.2f to 1f), commands)
        assertEquals(2.2f, prefs.getFloat("tts_speech_rate", 0f))
        assertEquals(1f, prefs.getFloat("tts_pitch", 0f))
        tuning.onSharedPreferenceChanged(prefs, "tts_speech_rate")
        assertEquals(2.2f, tuning.rate)
        assertEquals(1, commands.size)
    }

    @Test
    fun unrelatedChangesLeaveThePreviewAloneAndClearRestoresDefaults() {
        tuning.pitch = 1.7f
        tuning.onSharedPreferenceChanged(prefs, "theme")
        assertEquals(1.7f, tuning.pitch)
        prefs.edit().clear().apply()
        tuning.onSharedPreferenceChanged(prefs, null)
        assertEquals(1f, tuning.pitch)
        assertEquals(1f, tuning.rate)
        assertTrue(commands.isEmpty())
    }
}
