package io.github.fpqc.doxa.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfZoomResetsTest {
    // Existing conditions, with a nonzero request on an enabled camera.
    private fun page(scale: Float, isScrollLocked: Boolean) =
        scale > 1f && !isScrollLocked

    private fun vertical(cameraZoom: Float, fitZoom: Float, isScrollLocked: Boolean) =
        cameraZoom > fitZoom && !isScrollLocked

    @Test fun paginatedCameraResetsOnlyAboveOneWhenUnlocked() {
        assertEquals(false, page(1f, false))
        assertEquals(true, page(1.01f, false))
        assertEquals(false, page(2f, true))
    }

    @Test fun scrollingCameraUsesFitRatherThanAbsoluteZoom() {
        assertEquals(false, vertical(1.3f, 1.3f, false))
        assertEquals(false, vertical(1.1f, 1.3f, false))
        assertEquals(true, vertical(.8f, .7f, false))
        assertEquals(false, vertical(.8f, .7f, true))
    }
}
