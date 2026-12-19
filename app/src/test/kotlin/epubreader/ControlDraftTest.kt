package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.fpqc.doxa.shared.ReaderToolbarPreferences
import org.junit.Assert.*
import org.junit.Test

class ControlDraftTest {
    private val original = ControlLayout.fromLegacy(ReaderToolbarPreferences(
        hiddenToolIds = setOf("brightness"), bottomToolIds = setOf("toc")))
    private val d = ControlDraft(original)
    private val c = ReaderTool.BRIGHTNESS.control
    private val space = BarSpace(12, 7)

    @Test fun cancelDoesNotCommitADrag() {
        d.grabbed = c
        d.target = Placement(Place.TOP, 0)
        d.cancel()
        d.release(space)
        assertFalse(d.changed)
        assertFalse(d.canUndo)
    }

    @Test fun editorSupportsEveryMoveWithoutDragging() {
        d.resize(c)
        for (p in listOf(Place.TOP, Place.BOTTOM, Place.AVAILABLE, Place.SHADE)) {
            d.move(c, Placement(p, 0), space)
            assertEquals(c, d.layout[p].first())
            assertEquals(c, d.selected)
            assertTrue(c in d.layout.wide)
        }
        repeat(5) { d.undo() }
        assertEquals(original, d.layout)
        assertFalse(d.canUndo)
    }

    @Test fun swapOnlyOverOccupiedButtonAndUndoRestoresBothTools() {
        val full = BarSpace(4, 1)
        val bar = Place.BOTTOM
        d.bounds[ControlSlot(bar)] = Rect(0f, 100f, 400f, 150f)
        val toc = ReaderTool.TOC.control
        d.bounds[ControlSlot(bar, toc)] = Rect(120f, 100f, 168f, 148f)
        assertNull(d.locate(c, Offset(60f, 110f), full))
        d.grabbed = c
        d.target = d.locate(c, Offset(140f, 123f), full)
        assertEquals(toc, d.target?.swap)
        d.release(full)
        assertEquals(Place.BOTTOM, d.layout.home(c))
        assertEquals(Place.SHADE, d.layout.home(toc))
        d.undo()
        assertEquals(original, d.layout)
    }
}
