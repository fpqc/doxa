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

    @Test fun insertionUsesRepackedRowCentresAndScrollOrigin() {
        val a = Control("a")
        val b = Control("b")
        val wide = Control("wide")
        val p = Place.SHADE
        val drag = ControlDraft(ControlLayout(Place.entries.associateWith {
            if (it == p) listOf(a, wide, b) else emptyList()
        }, setOf(wide)))
        drag.bounds[ControlSlot(p)] = Rect(0f, 0f, 216f, 300f)
        drag.bounds[ControlSlot(p, a)] = Rect(8f, 8f, 104f, 80f)
        fun locate(x: Float, y: Float) = drag.locate(b, Offset(x, y), space)?.index
        assertEquals(1, locate(155f, 44f))
        assertEquals(2, locate(55f, 198f))
        drag.rtl = true
        assertEquals(1, locate(55f, 44f))
        drag.bounds[ControlSlot(p, a)] = Rect(8f, -148f, 104f, -76f)
        assertEquals(2, locate(155f, 44f))
    }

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

    @Test fun listPreviewsUseTheSavedWidthAndNeverMutateTheDraft() {
        val key = ReaderTool.TOC.control
        val before = original.resize(key)
        val drag = ControlDraft(before)
        drag.grabbed = key
        drag.target = Placement(Place.SHADE, 1)
        val preview = requireNotNull(drag.preview(Place.SHADE, space))
        assertEquals(key, preview[Place.SHADE][1])
        assertTrue(key in preview.wide)
        assertEquals(before, drag.layout)
        assertFalse(drag.canUndo)
        assertEquals(preview, drag.preview(Place.BOTTOM, space))
        drag.release(space)
        assertEquals(preview, drag.layout)
        drag.undo()
        assertEquals(before, drag.layout)
    }

    @Test fun dragScrollDependsOnEdgeAndStaysInsideTheTarget() {
        val area = Rect(0f, 30f, 180f, 200f)
        assertTrue(dragScrollSpeed(area, Offset(50f, 33f), 40f) < 0)
        assertTrue(dragScrollSpeed(area, Offset(50f, 199f), 40f) > 0)
        assertEquals(0f, dragScrollSpeed(area, Offset(190f, 199f), 40f))
        assertEquals(0f, dragScrollSpeed(area, Offset(50f, 100f), 40f))
    }

    @Test fun swapOnlyOverOccupiedButtonAndUndoRestoresBothTools() {
        val full = BarSpace(4, 1)
        val bar = Place.BOTTOM
        d.bounds[ControlSlot(bar)] = Rect(0f, 100f, 400f, 150f)
        val toc = ReaderTool.TOC.control
        d.bounds[ControlSlot(bar, toc)] = Rect(120f, 100f, 168f, 148f)
        assertNull(d.locate(c, Offset(60f, 110f), full))
        assertEquals(toc, d.locate(c, Offset(174f, 92f), full)?.swap)
        assertNull(d.locate(c, Offset(174f, 84f), full))
        d.grabbed = c
        d.target = d.locate(c, Offset(140f, 123f), full)
        assertEquals(toc, d.target?.swap)
        val swap = requireNotNull(d.preview(bar, full))
        assertEquals(swap, d.preview(Place.SHADE, full))
        assertEquals(Place.SHADE, swap.home(toc))
        assertEquals(Place.BOTTOM, swap.home(c))
        assertEquals(original, d.layout)
        d.release(full)
        assertEquals(Place.BOTTOM, d.layout.home(c))
        assertEquals(Place.SHADE, d.layout.home(toc))
        d.undo()
        assertEquals(original, d.layout)
    }
}
