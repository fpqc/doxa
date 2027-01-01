package io.github.fpqc.doxa.epubreader

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

class EpubScrollProfileTest {
    private val prefs = TestSharedPreferences()
    private val settings = TestSharedPreferences()
    private val context = mockk<Context> {
        every { getSharedPreferences("reader_prefs", 0) } returns prefs
        every { getSharedPreferences(SETTINGS_PREFS_NAME, 0) } returns settings
    }

    private fun reopen() = EpubReaderAutoScrollSpeedState(context, "book")

    @Test fun disabledLocalProfileStaysDormantUntilReenabled() {
        reopen().apply {
            updateSpeed(2f)
            onToggleAutoScrollMode(true)
            updateSpeed(4f)
            onToggleAutoScrollMode(false)
        }
        reopen().apply {
            assertEquals(2f, autoScrollSpeed, 0f)
            onToggleAutoScrollMode(true)
            assertEquals(4f, autoScrollSpeed, 0f)
        }
    }

    @Test fun crossedBoundsPersistAsOneValidRangeInBothProfiles() {
        for (local in listOf(false, true)) {
            reopen().apply {
                onToggleAutoScrollMode(local)
                updateMinSpeed(12f)
            }
            reopen().apply {
                assertEquals(12f, autoScrollMaxSpeed, 0f)
                assertEquals(12f, autoScrollSpeed, 0f)
                updateMaxSpeed(2f)
            }
            reopen().apply {
                assertEquals(2f, autoScrollMinSpeed, 0f)
                assertEquals(2f, autoScrollSpeed, 0f)
            }
        }
    }
}
