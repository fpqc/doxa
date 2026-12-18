package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.shared.reduce
import io.github.fpqc.doxa.shared.LocalTtsInterruptionAction
import io.github.fpqc.doxa.shared.LocalTtsInterruptionState
import io.github.fpqc.doxa.shared.LocalTtsInterruptionEvent
import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectLocalTtsAudioFocusManagerTest {

    @Test
    fun permanentLossPausesImmediatelyAndGainCannotResume() {
        for (resumePending in listOf(false, true)) {
            val loss = LocalTtsInterruptionState(resumePending).reduce(LocalTtsInterruptionEvent.PermanentLoss)
            assertEquals(LocalTtsInterruptionAction.PAUSE, loss.action)
            assertEquals(LocalTtsInterruptionAction.NONE, loss.state.reduce(LocalTtsInterruptionEvent.Ended(true)).action)
        }
    }

    @Test
    fun `transient focus losses including duck map to a transient loss`() {
        assertEquals(
            DirectLocalTtsFocusChange.TRANSIENT_LOSS,
            resolveDirectLocalTtsFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        )
        assertEquals(
            DirectLocalTtsFocusChange.TRANSIENT_LOSS,
            resolveDirectLocalTtsFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        )
    }

    @Test
    fun `focus gain maps to regained`() {
        assertEquals(
            DirectLocalTtsFocusChange.REGAINED,
            resolveDirectLocalTtsFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        )
    }

    @Test
    fun `permanent focus loss maps to permanent loss`() {
        assertEquals(
            DirectLocalTtsFocusChange.PERMANENT_LOSS,
            resolveDirectLocalTtsFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        )
    }

    @Test
    fun `unknown focus changes are ignored`() {
        assertNull(resolveDirectLocalTtsFocusChange(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK))
        assertNull(resolveDirectLocalTtsFocusChange(-123))
    }
}
