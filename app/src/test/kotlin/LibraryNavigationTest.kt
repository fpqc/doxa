package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerDestination as D
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryNavigationTest {
    @Test fun freshAndDamagedPreferencesAlwaysProduceFourDistinctSlots() {
        val offline = D.entries - D.CATALOGS
        assertEquals(listOf(D.HOME, D.LIBRARY, D.SHELVES, D.AUDIOBOOKS), libraryShortcuts(null, offline))
        assertEquals(listOf(D.TAGS, D.HOME, D.LIBRARY, D.SHELVES),
            libraryShortcuts("TAGS,TAGS,CATALOGS,UNKNOWN", offline))
    }

    @Test fun replacementSurvivesReloadAndOccupiedChoiceSwaps() {
        val replaced = defaultShortcuts.chooseShortcut(1, D.TAGS)
        val restored = libraryShortcuts(replaced.joinToString(",") { it.name }, D.entries)
        assertEquals(listOf(D.HOME, D.TAGS, D.SHELVES, D.AUDIOBOOKS), restored)
        assertEquals(listOf(D.SHELVES, D.TAGS, D.HOME, D.AUDIOBOOKS), restored.chooseShortcut(0, D.SHELVES))
        assertEquals(listOf(D.TAGS, D.SHELVES, D.HOME, D.AUDIOBOOKS), restored.moveShortcut(0, 2))
    }
}
