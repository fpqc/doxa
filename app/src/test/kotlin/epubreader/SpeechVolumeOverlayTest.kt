package io.github.fpqc.doxa.epubreader

import android.view.KeyEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechVolumeOverlayTest {
    @Test fun passesKeysThroughAndExtendsOneBoundedPulse() = runTest {
        var frames = 0
        val overlay = SpeechVolumeOverlay(this) { frames++ }
        assertFalse(overlay.onKey(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP))
        assertFalse(overlay.onKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        advanceTimeBy(300)
        assertEquals(0, frames)
        assertFalse(overlay.onKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN))
        advanceTimeBy(300)
        assertEquals(10, frames)
        assertFalse(overlay.onKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP))
        advanceTimeBy(5000)
        assertEquals(130, frames)
    }

    @Test fun leavingPlaybackStopsRedraws() = runTest {
        var frames = 0
        val overlay = SpeechVolumeOverlay(backgroundScope) { frames++ }
        overlay.onKey(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)
        advanceTimeBy(60)
        backgroundScope.cancel()
        advanceTimeBy(5000)
        assertEquals(2, frames)
    }
}
