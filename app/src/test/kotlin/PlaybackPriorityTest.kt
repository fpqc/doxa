package io.github.fpqc.doxa

import io.github.fpqc.doxa.PlaybackHost.*
import org.junit.Assert.*
import org.junit.Test

class PlaybackPriorityTest {
    @Test fun registrationAndClosingDoNotStartOrResumePlayback() {
        val actions = mutableListOf<String>()
        val priority = PlaybackPriority { actions += "cancel speech" }
        val close = priority.register(LISTEN) { actions += "pause Listen" }
        priority.claim(LISTEN)
        priority.register(SPEECH) { actions += "pause speech" }
        assertTrue(actions.isEmpty())
        assertFalse(priority.canPublish(SPEECH))
        priority.claim(SPEECH)
        close()
        assertEquals(SPEECH, priority.owner.value)
        priority.claim(NARRATION)
        assertEquals(listOf("pause Listen", "cancel speech", "pause speech"), actions)
        assertFalse(priority.canPublish(LISTEN))
        assertFalse(priority.canPublish(SPEECH))
    }

    @Test fun lateStartsMustCheckTheCommandEvenWhenTheSameHostWinsAgain() {
        val priority = PlaybackPriority()
        priority.claim(LISTEN)
        val first = priority.version
        priority.claim(SPEECH)
        priority.claim(LISTEN)
        assertNotEquals(first, priority.version)
        val second = priority.version
        priority.claim(LISTEN)
        assertNotEquals(second, priority.version)
        assertTrue(priority.canPublish(LISTEN))
    }

    @Test fun unregisterDuringHandoffCannotRemoveReplacementOrReviveAnOldCommand() {
        val priority = PlaybackPriority()
        lateinit var close: () -> Unit
        close = priority.register(SPEECH) {
            close()
            priority.claim(NARRATION)
        }
        var pauses = 0
        priority.register(NARRATION) { pauses++ }
        priority.claim(LISTEN)
        assertEquals(NARRATION, priority.owner.value)
        assertEquals(0, pauses)
        priority.claim(SPEECH)
        assertEquals(1, pauses)
    }
}
