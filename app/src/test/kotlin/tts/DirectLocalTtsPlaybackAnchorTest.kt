package io.github.fpqc.doxa.tts

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectLocalTtsPlaybackAnchorTest {
    @Test
    fun initialStartAndFastResumeWhileBufferingBothRequestPlayback() {
        assertTrue(shouldStartLocalTtsAnchor(Player.STATE_IDLE, playWhenReady = false))
        assertTrue(shouldStartLocalTtsAnchor(Player.STATE_BUFFERING, playWhenReady = false))
        assertTrue(shouldStartLocalTtsAnchor(Player.STATE_READY, playWhenReady = false))
    }

    @Test
    fun anotherChunkDoesNotRestartAnAlreadyRequestedStream() {
        assertFalse(shouldStartLocalTtsAnchor(Player.STATE_BUFFERING, playWhenReady = true))
        assertFalse(shouldStartLocalTtsAnchor(Player.STATE_READY, playWhenReady = true))
        assertTrue(shouldStartLocalTtsAnchor(Player.STATE_IDLE, playWhenReady = true))
        assertTrue(shouldStartLocalTtsAnchor(Player.STATE_ENDED, playWhenReady = true))
    }
}
