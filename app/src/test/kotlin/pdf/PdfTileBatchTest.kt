package io.github.fpqc.doxa.pdf

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class PdfTileBatchTest {
    private val grid = PdfTileGrid(600, 600, 64, 3f, Rect(0f, 0f, 600f, 600f))

    @Test fun actualZoomControlsSinglePageBounds() {
        val viewport = PdfTileViewport(900f, 900f, 10f, 20f, 64)
        val visible = viewport.visible(false, null, null, 1.5f, Offset(30f, 0f))
        assertEquals(Rect(120f, 130f, 720f, 730f), visible)
        assertNull(viewport.visible(true, null, null, 1.5f, Offset.Zero))
        val rect = IntRect(1, 2, 10, 20)
        assertEquals(Rect(1f, 2f, 10f, 20f), viewport.visible(true, rect, null, 1.5f, Offset.Zero))
    }

    @Test fun centerFirstWithCappedWorkAndClippedEdges() {
        assertEquals(12, grid.requiredIds().size)
        assertEquals(44, grid.requiredIds().first())
        assertEquals(android.graphics.Rect(576, 576, 600, 600), grid.bounds(99))
    }

    @Test fun cancellationBeforePublicationReturnsBorrowedBuffer() = runBlocking {
        PdfBitmapPool.clear()
        val batch = PdfTileBatch()
        val tile = batch.borrow(grid, 0)
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                batch.release()
            }
        }
        job.cancelAndJoin()
        assertSame(tile.bitmap, PdfBitmapPool.get(192))
    }

    @Test fun publicationOnlyReturnsDisplacedBuffer() = runBlocking {
        PdfBitmapPool.clear()
        val raster = PdfPageRaster("batch-test")
        val batch = PdfTileBatch()
        val first = batch.borrow(grid, 0)
        batch.publish(raster)
        batch.release()
        val second = batch.borrow(grid, 0)
        assertNotSame(first.bitmap, second.bitmap)
        batch.publish(raster)
        batch.release()
        assertSame(second, raster.tiles.single())
        assertSame(first.bitmap, PdfBitmapPool.get(192))
    }
}
