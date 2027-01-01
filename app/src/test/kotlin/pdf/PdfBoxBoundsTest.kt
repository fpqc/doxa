package io.github.fpqc.doxa.pdf

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PdfBoxBoundsTest {
    private val initial = Rect(0f, .25f, .5f, .75f)
    private val bounds = PdfBoxBounds(initial, 400f, 800f)

    @Test
    fun cancelRestoresTheOriginalPreviewEvenWithoutAChangeToTheModel() {
        bounds.begin()
        bounds.preview(Rect.Zero)
        bounds.cancel()
        assertFalse(bounds.moving)
        assertEquals(Rect(0f, 200f, 200f, 600f), bounds.rect)
    }

    @Test
    fun cancelledDragAdoptsLatestExternalBoundsWithoutMovingUnderTheFinger() {
        bounds.begin()
        bounds.preview(Rect.Zero)
        bounds.synchronize(Rect(.5f, .5f, 1f, 1f))
        assertEquals(Rect.Zero, bounds.rect)
        bounds.cancel()
        assertEquals(Rect(200f, 400f, 400f, 800f), bounds.rect)
    }

    @Test
    fun successfulEndCommitsNormalizedBoundsAndIgnoresLateCancellation() {
        bounds.begin()
        bounds.preview(Rect(100f, 200f, 300f, 800f))
        assertEquals(Rect(.25f, .25f, .75f, 1f), bounds.finish())
        bounds.cancel()
        assertEquals(Rect(100f, 200f, 300f, 800f), bounds.rect)
    }
}
