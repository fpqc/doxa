package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdfPageGeometryTest {
    private val width = mutableFloatStateOf(500f)
    private val height = mutableFloatStateOf(800f)
    private val raster = PdfPageRaster("first").apply {
        actualBitmapWidthPx = 300
        actualBitmapHeightPx = 400
    }

    @Test
    fun retainedDragCallbacksUseLivePlacementAndCameraInBothDirections() {
        val camera = PdfPageCamera(1f to Offset.Zero)
        val geometry = PdfPageGeometry(width, height, raster, camera)
        val draw = geometry::contentToScreen
        val hit = geometry::screenToContent
        val point = Offset(100f, 150f)
        assertEquals(Offset(200f, 350f), draw(point))
        width.floatValue = 600f
        raster.actualBitmapHeightPx = 500
        camera.offset = Offset(6f, 12f)
        camera.scale = 2f
        assertEquals(Offset(206f, 212f), draw(point))
        assertEquals(point, hit(draw(point)))
    }

    @Test
    fun spreadUsesSlotDimensionsButNoLocalCameraAfterReplacement() {
        val first = PdfPageGeometry(width, height, raster, null)
        assertEquals(Offset(100f, 200f), first.contentToScreen(Offset.Zero))
        val next = PdfPageRaster("second").apply {
            actualBitmapWidthPx = 500
            actualBitmapHeightPx = 600
        }
        val replacement = PdfPageGeometry(width, height, next, null)
        assertEquals(Offset.Zero, replacement.screenToContent(Offset(0f, 100f)))
    }
}
