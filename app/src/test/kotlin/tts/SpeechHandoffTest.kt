package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.PlaybackPriority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechHandoffTest {
    private val playback = PlaybackPriority()

    @Test fun explicitStartWinsButAQueuedCommandCannotComeBackAfterAnotherPlay() {
        var pauses = 0
        playback.claim(PlaybackHost.LISTEN)
        playback.register(PlaybackHost.LISTEN) { pauses++ }
        val command = checkNotNull(playback.speechCommand(null, continuation = false, paused = false))
        assertEquals(1, pauses)
        assertTrue(playback.acceptsSpeechCommand(command))
        playback.claim(PlaybackHost.LISTEN)
        assertFalse(playback.acceptsSpeechCommand(command))
        playback.claim(PlaybackHost.SPEECH)
        assertFalse(playback.acceptsSpeechCommand(command))
    }

    @Test fun retargetsAndContinuationsDoNotTakeAudioOrRefreshAnEarlierReaderClaim() {
        playback.claim(PlaybackHost.SPEECH)
        val command = playback.version
        assertEquals(command, playback.speechCommand(42L, continuation = false, paused = false))
        assertEquals(command, playback.speechCommand(42L, continuation = false, paused = true))
        playback.claim(PlaybackHost.NARRATION)
        assertNull(playback.speechCommand(42L, continuation = false, paused = false))
        assertNull(playback.speechCommand(null, continuation = true, paused = false))
        assertNull(playback.speechCommand(null, continuation = false, paused = true))
        assertEquals(PlaybackHost.NARRATION, playback.owner.value)
    }
}
