package io.github.fpqc.doxa

import io.github.fpqc.doxa.epubreader.TestSharedPreferences
import io.github.fpqc.doxa.shared.AppTabGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabPreferencesTest {
    private val open = AppTabState(
        isEnabled = true,
        fixedLayout = AppTabGroup(listOf("one", "two"), "two"),
        text = AppTabGroup(listOf("story"), "story"),
    )

    @Test
    fun `form factor supplies a default only until the user makes a choice`() {
        val prefs = TestSharedPreferences()
        assertFalse(prefs.readTabState(599).isEnabled)
        assertTrue(prefs.readTabState(600).isEnabled)
        prefs.persistTabState(open)
        assertFalse(prefs.contains("tabs_enabled"))
        assertEquals(open, prefs.readTabState(600))
        prefs.persistTabState(open, saveChoice = true)
        assertEquals(open, prefs.readTabState(360))
        prefs.persistTabState(AppTabState(isEnabled = false), saveChoice = true)
        assertEquals(AppTabState(isEnabled = false), prefs.readTabState(840))
    }

    @Test
    fun `disabled startup removes legacy lists and active ids without affecting reader restore`() {
        for (explicitOff in listOf(false, true)) {
            val prefs = TestSharedPreferences(
                "open_tab_ids" to """["one","two"]""",
                "active_tab_book_id" to "two",
                "open_text_tab_ids" to """["story"]""",
                "active_text_tab_book_id" to "story",
                "last_open_book_id" to "story",
                "last_open_file_type" to "EPUB",
                "startup_behavior" to "OPEN_LAST_READING",
            )
            if (explicitOff) prefs.edit().putBoolean("tabs_enabled", false).apply()
            val savedReader = prefs.getAll().filterKeys { "tab" !in it }
            assertEquals(AppTabState(isEnabled = false), prefs.readTabState(if (explicitOff) 840 else 360))
            assertEquals(savedReader, prefs.getAll().filterKeys { it != "tabs_enabled" })
            assertEquals(explicitOff, prefs.contains("tabs_enabled"))
            prefs.edit().putBoolean("tabs_enabled", true).apply()
            assertEquals(AppTabState(isEnabled = true), prefs.readTabState(360))
        }
    }

    @Test
    fun `disabled writes never retain tabs even with stale group data`() {
        val prefs = TestSharedPreferences()
        prefs.persistTabState(open, saveChoice = true)
        prefs.persistTabState(open.copy(isEnabled = false), saveChoice = true)
        assertEquals(mapOf("tabs_enabled" to false), prefs.getAll())
    }
}
