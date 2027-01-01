package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.pdf.pdfZoomRenderScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

private val pdfHighResTileRenderMutex = Mutex()

internal suspend fun List<PdfTile>.returnToPool() {
    if (isEmpty()) return
    withContext(NonCancellable + Dispatchers.IO) {
        forEach { PdfBitmapPool.recycle(it.bitmap) }
    }
}

// Keep ownership on the caller's side of the dispatcher boundary. Cancellation
// can discard the result of withContext even after every native render finished.
internal class PdfTileBatch {
    private val pending = mutableListOf<PdfTile>()
    val size get() = pending.size

    fun borrow(grid: PdfTileGrid, tileId: Int): PdfTile {
        val rect = grid.bounds(tileId)
        val width = (rect.width() * grid.renderScale).toInt().coerceAtLeast(1)
        val height = (rect.height() * grid.renderScale).toInt().coerceAtLeast(1)
        return PdfTile(PdfBitmapPool.get(width, height), rect, tileId, grid.renderScale).also(pending::add)
    }

    fun publish(raster: PdfPageRaster) {
        val ids = pending.mapTo(mutableSetOf()) { it.tileId }
        val (replaced, retained) = raster.tiles.partition { it.tileId in ids }
        raster.tiles = retained + pending
        pending.clear()
        pending.addAll(replaced)
    }

    suspend fun release() {
        pending.returnToPool()
        pending.clear()
    }

    suspend fun render(
        tilePage: ReaderPage,
        grid: PdfTileGrid,
        tilesToRenderIds: Set<Int>,
        pageIndex: Int,
        tileLogMode: String,
        shouldLogHighResTile: Boolean,
        stillCurrent: () -> Boolean,
    ) = withContext(Dispatchers.IO) {
        val renderScale = grid.renderScale
        val fullPageRenderWidth = (grid.width * renderScale).toInt()
        val fullPageRenderHeight = (grid.height * renderScale).toInt()
        for (tileId in tilesToRenderIds) {
            PdfiumEngineProvider.awaitBackgroundPdfiumTurn()
            yield()
            val tileRenderWaitStartNanos = PdfVerticalPerfLog.nowNanos()
            pdfHighResTileRenderMutex.withLock {
                val tileRenderWaitMs = PdfVerticalPerfLog.elapsedMs(tileRenderWaitStartNanos)
                if (shouldLogHighResTile && tileRenderWaitMs >= 16L) {
                    PdfVerticalPerfLog.d(
                        "tile-render-wait mode=$tileLogMode page=$pageIndex tile=$tileId duration=${tileRenderWaitMs}ms"
                    )
                }
                if (!isActive || !stillCurrent()) return@withContext
                val tile = borrow(grid, tileId)
                val singleTileStartNanos = PdfVerticalPerfLog.nowNanos()
                tilePage.renderPageBitmap(
                    bitmap = tile.bitmap,
                    startX = -(tile.renderRect.left * renderScale).toInt(),
                    startY = -(tile.renderRect.top * renderScale).toInt(),
                    drawSizeX = fullPageRenderWidth,
                    drawSizeY = fullPageRenderHeight,
                    renderAnnot = true
                )
                val singleTileMs = PdfVerticalPerfLog.elapsedMs(singleTileStartNanos)
                if (shouldLogHighResTile && singleTileMs >= 16L) {
                    PdfVerticalPerfLog.d(
                        "tile-render-slow mode=$tileLogMode page=$pageIndex tile=$tileId duration=${singleTileMs}ms " +
                            "tileBitmap=${tile.bitmap.width}x${tile.bitmap.height} full=${fullPageRenderWidth}x$fullPageRenderHeight scale=${PdfVerticalPerfLog.f(renderScale)}"
                    )
                }
            }
        }
    }
}
