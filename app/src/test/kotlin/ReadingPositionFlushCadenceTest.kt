package io.github.fpqc.doxa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingPositionFlushCadenceTest {
    @Test
    fun `folder sidecars flush every two minutes`() {
        val interval = CLOUD_READING_POSITION_FLUSH_INTERVAL_MILLIS
        assertTrue("flush interval must not be shorter than a minute, was $interval", interval >= 60_000L)
        assertTrue(
            "flush interval must stay within five minutes, was $interval",
            interval <= 5L * 60L * 1_000L,
        )
        assertEquals(2L * 60L * 1_000L, interval)
    }
}