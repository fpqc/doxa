package io.github.fpqc.doxa

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import io.mockk.verifySequence
import org.junit.Test

class LibraryLandingPreferencesTest {
    private val editor = mockk<SharedPreferences.Editor>(relaxed = true)
    private val prefs = mockk<SharedPreferences>().also { every { it.edit() } returns editor }

    @Test
    fun liveControlsNeverWriteLegacyPagesSearchOrProjectedShelfState() {
        prefs.saveLibrarySection(3)
        prefs.saveLibraryLayout(LibraryLayout.GRID)
        prefs.saveShelfListView(false)

        verifySequence {
            editor.putInt(KEY_UNIFIED_LIBRARY_SECTION, 3)
            editor.apply()
            editor.putString(KEY_LIBRARY_LAYOUT, "GRID")
            editor.apply()
            editor.putBoolean(KEY_UNIFIED_LIBRARY_SHELF_LIST_VIEW, false)
            editor.apply()
        }
    }

    @Test
    fun projectedAddModeDoesNotReopenTheShelfOrOverwriteOtherChoices() {
        prefs.saveShelfAddMode(true)
        verifySequence {
            editor.putBoolean(KEY_LAST_ADDING_BOOKS_TO_SHELF, true)
            editor.apply()
        }
    }
}
