package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingSpeechPermissionTest {
    private val pending = PendingSpeechPermission()
    private val events = mutableListOf<String>()

    @Test fun continuingOrGrantedStartSupersedesPendingPrompt() {
        pending.request(false, { true }, { error("launch") }) { events += "old" }
        pending.request(true, { error("rationale") }, { error("launch") }) { events += "start" }
        pending.complete()
        assertFalse(pending.showRationale)
        assertEquals(listOf("start"), events)
    }

    @Test fun systemResultResumesOnce() {
        pending.request(false, { false }, { events += "launch" }) { events += "start" }
        assertEquals(listOf("launch"), events)
        pending.complete()
        pending.complete()
        assertEquals(listOf("launch", "start"), events)
    }

    @Test fun notNowKeepsStartUntilResume() {
        pending.request(false, { true }, { error("launch") }) { events += "start" }
        assertTrue(pending.showRationale)
        pending.hideRationale()
        assertFalse(pending.showRationale)
        assertTrue(events.isEmpty())
        pending.complete()
        assertEquals(listOf("start"), events)
    }

    @Test fun dismissOrDisposeCancelsStart() {
        pending.request(false, { true }, { error("launch") }) { error("start") }
        pending.clear()
        assertFalse(pending.showRationale)
        pending.complete()
    }
}
