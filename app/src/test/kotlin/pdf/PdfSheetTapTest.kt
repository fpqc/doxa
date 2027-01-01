package io.github.fpqc.doxa.pdf

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import org.junit.Assert.*
import org.junit.Test

class PdfSheetTapTest {
    private val box = PdfTextBox("a", 2, Rect(.1f, .2f, .3f, .4f), "", Color.Black, Color.White, 16f)
    private val selected = mutableListOf<String>()
    private val created = mutableListOf<Triple<Int, Float, Float>>()

    private fun tap(x: Float, y: Float, page: Int = 2, width: Float = 1000f,
                    editing: Boolean = true, tool: InkType = InkType.TEXT, id: String? = null) =
        handlePdfSheetTextTap(
            page, x, y, width, 1000f, editing, tool, id, mapOf(2 to listOf(box)),
            { selected.add(it) }, { index, u, v -> created.add(Triple(index, u, v)) },
        )

    @Test fun paddedFrameWinsInMarginOnlyOnItsOwnSheet() {
        assertTrue(tap(99f, 300f))
        assertFalse(tap(99f, 300f, page = 3))
        assertTrue(tap(150f, 300f, page = 3))
        assertEquals(listOf("a"), selected)
        assertEquals(listOf(Triple(3, .15f, .3f)), created)
    }

    @Test fun editorEdgesAreInclusive() {
        assertTrue(tap(100f, 80f))
        assertTrue(tap(900f, 920f))
        assertFalse(tap(901f, 920f))
        assertFalse(tap(100f, 79f))
        assertEquals(2, created.size)
    }

    @Test fun invalidGeometryOrInactiveToolFallsThrough() {
        assertFalse(tap(Float.NaN, 300f))
        assertFalse(tap(200f, 300f, width = 0f))
        assertFalse(tap(200f, 300f, width = Float.POSITIVE_INFINITY))
        assertFalse(tap(200f, 300f, editing = false))
        assertFalse(tap(200f, 300f, tool = InkType.PEN))
        assertFalse(tap(200f, 300f, id = "a"))
        assertTrue(selected.isEmpty() && created.isEmpty())
    }
}
