package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.shared.pdf.SharedPdfRichListType
import org.junit.Assert.*
import org.junit.Test

class PdfBoxCursorTest {
    private val owner = PdfViewerTextBoxSurfaceState()
    private val boxes = mutableStateListOf(
        PdfTextBox("A", 0, Rect.Zero, "hello", Color.Black, Color.White, 14f, identity = null)
    )

    private fun toggle(): TextBoxPendingSelection {
        owner.applyTextBoxListType(boxes, "A", SharedPdfRichListType.BULLET)
        return requireNotNull(owner.pendingFor("A"))
    }

    @Test fun movingToAnotherBoxDoesNotHandItThePreviousCursor() {
        toggle()
        owner.reportSelection("B", TextRange(1))
        assertNull(owner.pendingFor("B"))
        assertNull(owner.pendingFor("A"))
        assertEquals(TextRange(boxes.first().text.length), owner.selectionFor(boxes.first()))
    }

    @Test fun acknowledgementOnlyConsumesTheMatchingEdit() {
        val first = toggle()
        val second = toggle()
        owner.acknowledge(first.token)
        assertEquals(second, owner.pendingFor("A"))
        owner.acknowledge(second.token)
        assertNull(owner.pendingFor("A"))
        assertEquals(second.range, owner.selectionFor(boxes.first()))
    }

    @Test fun changingDocumentsOrClearingSelectionDropsTheRequest() {
        toggle()
        assertNull(PdfViewerTextBoxSurfaceState().pendingFor("A"))
        owner.clearSelection()
        assertNull(owner.pendingFor("A"))
    }
}
