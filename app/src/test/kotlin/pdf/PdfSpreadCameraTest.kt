package io.github.fpqc.doxa.pdf

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSpreadCameraTest {
    private val viewport = IntSize(800, 600)
    private val pan = Offset(25f, 10f)

    @Test fun pinchPreservesPivotInEitherPaneAtBaseOrZoomed() {
        for (x in listOf(200f, 600f)) {
            val gesture = PdfSpreadGesture(1f, Offset.Zero, false, 8f)
            val pivot = Offset(x, 125f)
            val relative = pivot - Offset(400f, 300f)
            assertFalse(gesture.update(1, 1f, pan, pivot, viewport))
            for (ratio in listOf(2f, 1.25f)) {
                assertTrue(gesture.update(2, ratio, Offset.Zero, pivot, viewport))
                assertEquals(relative, relative * gesture.scale + gesture.offset)
            }
        }
    }

    @Test fun promotionToPinchDiscardsPanVelocityAndClampsZoomOut() {
        val gesture = PdfSpreadGesture(2f, Offset.Zero, false, 8f)
        assertFalse(gesture.update(1, 1f, Offset(2f, 1f), Offset.Unspecified, viewport))
        assertTrue(gesture.update(1, 1f, pan, Offset.Unspecified, viewport))
        assertTrue(gesture.panning)
        assertEquals(pan, gesture.offset)
        assertTrue(gesture.update(2, .25f, Offset.Zero, Offset(300f, 150f), viewport))
        assertFalse(gesture.panning)
        assertEquals(1f, gesture.scale, .001f)
        assertEquals(Offset.Zero, gesture.offset)
        assertFalse(gesture.update(1, 1f, pan, Offset.Unspecified, viewport))
    }

    @Test fun lockReservesSingleFingerDragsEvenAfterTwoFingerPan() {
        val gesture = PdfSpreadGesture(2f, Offset.Zero, true, 8f)
        assertFalse(gesture.update(1, 1f, pan, Offset.Unspecified, viewport))
        assertTrue(gesture.update(2, 1f, pan, Offset.Unspecified, viewport))
        assertFalse(gesture.update(1, 1f, pan, Offset.Unspecified, viewport))
        assertEquals(pan, gesture.offset)
    }
}
