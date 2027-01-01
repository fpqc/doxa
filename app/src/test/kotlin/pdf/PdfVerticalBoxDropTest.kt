package io.github.fpqc.doxa.pdf

import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfVerticalBoxDropTest {
    private fun page(index: Int, top: Int, height: Int) =
        PdfPageLayout(index, top, height, 100, 100.dp, height.dp)

    @Test
    fun zoomedBoxCenterIsInDocumentUnits() {
        val pages = listOf(page(0, 0, 100), page(1, 100, 100))
        assertEquals(1, pdfVerticalDropPage(pages, 130f, 40f, -40f, 2f)?.index)
        assertNull(pdfVerticalDropPage(pages, 130f, 40f, -40f, 0f))
    }

    @Test
    fun prefersContainingSheetToNearbyShortSheet() {
        val pages = listOf(page(0, 0, 800), page(1, 800, 100))
        assertEquals(0, pdfVerticalDropPage(pages, 760f, 40f, 0f, 1f)?.index)
    }

    @Test
    fun oversizedBoxNeverStartsPastAvailableSpace() {
        assertEquals(0f, pdfVerticalDropStart(0.5f, 1f, 0.1f))
        assertEquals(0.05f, pdfVerticalDropStart(0.5f, 0.9f, 0.1f), 0.0001f)
    }

    @Test
    fun lateDropCannotMoveOrClearNewDragOnSameBox() = runTest {
        val drag = PdfVerticalBoxDrag()
        var moved = false
        drag.begin("a")
        drag.finish(this) {
            delay(10)
            moved = true
        }
        delay(2)
        drag.begin("a")
        delay(20)
        assertEquals(false, moved)
        assertEquals("a", drag.draggingBoxId)
        drag.cancel()
        assertNull(drag.draggingBoxId)
    }
}
