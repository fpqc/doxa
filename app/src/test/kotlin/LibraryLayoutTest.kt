package io.github.fpqc.doxa

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryLayoutTest {
    @Test fun restoresExistingChoicesAndDefaultsOnlyNewLibrariesToSmallRows() {
        assertEquals(LibraryLayout.SMALL_ROWS, LibraryLayout.restore(null, null))
        assertEquals(LibraryLayout.LARGE_ROWS, LibraryLayout.restore(null, true))
        assertEquals(LibraryLayout.GRID, LibraryLayout.restore(null, false))
        assertEquals(LibraryLayout.SMALL_ROWS, LibraryLayout.restore("unknown", null))
        for (layout in LibraryLayout.entries) {
            for (legacy in listOf(null, false, true)) {
                assertEquals(layout, LibraryLayout.restore(layout.name, legacy))
            }
        }
    }
}
