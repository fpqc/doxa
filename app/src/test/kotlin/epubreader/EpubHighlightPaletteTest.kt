package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubHighlightPaletteTest {
    private val initial = listOf(1, 2, 3, 4)
    private val writes = mutableListOf<List<Int>>()
    private val palette = EpubHighlightPalette(initial) { writes += it }

    @Test fun dialogCommitsOneCompleteSnapshot() {
        val edited = mutableListOf(5, 6, 7, 8)
        palette.save(edited)
        edited.clear()
        assertEquals(listOf(5, 6, 7, 8), palette.colors)
        assertEquals(listOf(palette.colors), writes)
    }

    @Test fun dismissalDoesNotCommitAndReopenShowsTheLastSavedColors() {
        val saved = listOf(4, 3, 2, 1)
        palette.open()
        assertTrue(palette.visible)
        palette.save(saved)
        assertTrue(!palette.visible)
        palette.open()
        palette.dismiss()
        assertTrue(!palette.visible)
        palette.open()
        assertEquals(saved, palette.colors)
        assertEquals(listOf(saved), writes)
    }

    @Test fun invalidOrUnchangedEditsDoNotWrite() {
        palette.save(listOf(5))
        palette.save(initial)
        assertTrue(writes.isEmpty())
        assertEquals(initial, palette.colors)
    }
}
