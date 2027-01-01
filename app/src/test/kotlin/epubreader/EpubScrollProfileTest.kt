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
                updateMaxSpeed(5f)
                updateMinSpeed(9f)
            }
            reopen().apply {
                assertEquals(9f, autoScrollMaxSpeed, 0f)
                assertEquals(9f, autoScrollSpeed, 0f)
                updateMaxSpeed(2f)
            }
            reopen().apply {
                assertEquals(2f, autoScrollMinSpeed, 0f)
                assertEquals(2f, autoScrollSpeed, 0f)
            }
        }
    }

    @Test fun fixedBoundsClampRestoredAndRequestedSpeedsInBothProfiles() {
        saveAutoScrollMinSpeed(context, 3f)
        saveAutoScrollMaxSpeed(context, 3f)
        saveAutoScrollSpeed(context, 3.1f)
        saveAutoScrollLocalSettings(context, "book", 2.9f, 3f, 3f)
        reopen().apply {
            assertEquals(3f, autoScrollSpeed, 0f)
            updateSpeed(3.1f)
            assertEquals(3f, loadAutoScrollSpeed(context), 0f)
            onToggleAutoScrollMode(true)
            assertEquals(3f, autoScrollSpeed, 0f)
            updateSpeed(2.9f)
            assertEquals(3f, autoScrollSpeed, 0f)
        }
        reopen().apply {
            assertEquals(3f, autoScrollSpeed, 0f)
            updateMinSpeed(12f)
            assertEquals(10f, autoScrollMinSpeed, 0f)
            assertEquals(10f, autoScrollSpeed, 0f)
        }
    }
}
