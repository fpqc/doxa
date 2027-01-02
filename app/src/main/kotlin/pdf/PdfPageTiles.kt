package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.shared.pdf.pdfZoomRenderScale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import timber.log.Timber

private const val PDF_TILE_SIZE_DP = 256
private const val PDF_TILE_IDLE_RENDER_DELAY_MS = 60L


@Composable
internal fun PdfPageRaster.TileEffect(
    pdfDocumentItem: ReaderDocument,
    pageIndex: Int,
    virtualPage: VirtualPage?,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    needsTilingNow: Boolean,
    canvasWidthPx: FloatState,
    canvasHeightPx: FloatState,
    centeringOffsetX: Float,
    centeringOffsetY: Float,
    isVerticalScroll: Boolean,
    isActivePage: Boolean,
    spreadCameraProvider: (() -> PdfSpreadCameraContext?)?,
    visibleScreenRect: () -> IntRect?,
    effectiveScale: Float,
    effectiveOffset: Offset,
    isScrolling: Boolean,
    isAutoScrollPlaying: Boolean,
    shouldPauseHighResTileRendering: Boolean,
) {
    val tileSizeDp = PDF_TILE_SIZE_DP.dp
    val tileSizePx = with(LocalDensity.current) { tileSizeDp.toPx().toInt() }
    val latestVisibleRect by rememberUpdatedState(visibleScreenRect)
    val latestEffectiveOffset by rememberUpdatedState(effectiveOffset)
    val latestSpreadCameraProvider by rememberUpdatedState(spreadCameraProvider)
    val scrolling = rememberUpdatedState(isScrolling)
    val autoScroll = rememberUpdatedState(isAutoScrollPlaying)
    val paused = rememberUpdatedState(shouldPauseHighResTileRendering)
    val scale = rememberUpdatedState(effectiveScale)

    LaunchedEffect(
        this,
        pdfDocumentItem, pdfPageIndex, isPdfPage, tileSizePx, centeringOffsetX, centeringOffsetY,
        needsTilingNow, actualBitmapWidthPx, actualBitmapHeightPx,
        canvasWidthPx.floatValue, canvasHeightPx.floatValue,
        isVerticalScroll, virtualPage, isActivePage,
        spreadCameraProvider
    ) {
        if (!needsTilingNow || !isPdfPage) {
            if (tiles.isNotEmpty()) {
                val oldTiles = tiles
                tiles = emptyList()
                oldTiles.returnToPool()
            }
            return@LaunchedEffect
        }
        val screenWidth = canvasWidthPx.floatValue
        val screenHeight = canvasHeightPx.floatValue

        if (actualBitmapWidthPx == 0 || actualBitmapHeightPx == 0 || screenWidth == 0f || screenHeight == 0f) {
            if (isVerticalScroll) {
                PdfVerticalPerfLog.w(
                    "tile-skip page=$pageIndex reason=empty-dimensions bitmap=${actualBitmapWidthPx}x$actualBitmapHeightPx screen=${PdfVerticalPerfLog.xy(screenWidth, screenHeight)}"
                )
            }
            return@LaunchedEffect
        }

        var page: ReaderPage? = null
        val viewport = PdfTileViewport(screenWidth, screenHeight, centeringOffsetX, centeringOffsetY, tileSizePx)
        fun visibleRegion() = viewport.visible(
            isVerticalScroll,
            if (isVerticalScroll) latestVisibleRect() else null,
            if (isVerticalScroll) null else latestSpreadCameraProvider?.invoke(),
            scale.value,
            latestEffectiveOffset,
        )

        try {
            withContext(Dispatchers.IO) { page = pdfDocumentItem.openPage(pdfPageIndex) }
            val tilePage = page ?: return@LaunchedEffect
            if (isVerticalScroll) {
                PdfVerticalPerfLog.d(
                    "tile-loop-open page=$pageIndex pdfPage=$pdfPageIndex bitmap=${actualBitmapWidthPx}x$actualBitmapHeightPx " +
                        "screen=${PdfVerticalPerfLog.xy(screenWidth, screenHeight)} scale=${PdfVerticalPerfLog.f(scale.value)}"
                )
            }
            val pass = PdfTilePass(this@TileEffect, tilePage, tileSizePx, pageIndex, isVerticalScroll,
                scrolling, autoScroll, paused, scale)
            snapshotFlow {
                viewport.observation(visibleRegion(), scale.value, paused.value)
            }.conflate().collectLatest {
                pass.update(visibleRegion())
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Timber.e(e, "Error during tiling process for page $pageIndex")
        } finally {
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    try {
                        page?.close()
                    } catch (e: Exception) {
                        Timber.w("Error closing tile page: ${e.message}")
                    }
                }
            }
        }
    }
}

private class PdfTilePass(
    private val raster: PdfPageRaster,
    private val tilePage: ReaderPage,
    private val tileSizePx: Int,
    private val pageIndex: Int,
    private val isVerticalScroll: Boolean,
    scrolling: androidx.compose.runtime.State<Boolean>,
    autoScroll: androidx.compose.runtime.State<Boolean>,
    paused: androidx.compose.runtime.State<Boolean>,
    scale: androidx.compose.runtime.State<Float>,
) {
    private val latestIsScrolling by scrolling
    private val latestIsAutoScrollPlaying by autoScroll
    private val latestShouldPauseHighResTileRendering by paused
    private val latestEffectiveScale by scale
    private var lastTileDiagLogMs = 0L

    suspend fun update(visible: androidx.compose.ui.geometry.Rect?) = with(raster) {
        val tileCalcStart = System.nanoTime()
        if (visible == null) {
            val oldTiles = tiles
            tiles = emptyList()
            oldTiles.returnToPool()
            return@with
        }
        val renderScale = pdfZoomRenderScale(latestEffectiveScale)
        val grid = PdfTileGrid(actualBitmapWidthPx, actualBitmapHeightPx, tileSizePx, renderScale, visible)
        val visibleBitmapRect = grid.visibleBitmapRect
        val requiredTileIds = grid.requiredIds()
        val currentTileIds = tiles.map { it.tileId }.toSet()

        val validCurrentTileIds = tiles.filter { it.renderScale == renderScale }.map { it.tileId }.toSet()
        // Freeze while in motion: keep drawn tiles, defer render + recycle until idle.
        val tilePlan = planPdfHighResTileUpdate(
            requiredTileIds = requiredTileIds,
            validCurrentTileIds = validCurrentTileIds,
            currentTileIds = currentTileIds,
            motionPaused = latestShouldPauseHighResTileRendering,
        )
        val tilesToRenderIds = tilePlan.toRender
        val tilesToRecycleIds = tilePlan.toRecycle

        val duration = (System.nanoTime() - tileCalcStart) / 1_000_000f
        val nowMs = System.currentTimeMillis()
        val shouldLogHighResTile = isVerticalScroll || (!isVerticalScroll && renderScale > 1f)
        val shouldLogTileSample = shouldLogHighResTile && nowMs - lastTileDiagLogMs >= PdfVerticalPerfLog.SAMPLE_INTERVAL_MS
        val tileLogMode = if (isVerticalScroll) "vertical" else "pagination"
        if (shouldLogTileSample) {
            lastTileDiagLogMs = nowMs
            PdfVerticalPerfLog.d(
                "tile-scan mode=$tileLogMode page=$pageIndex scale=${PdfVerticalPerfLog.f(renderScale)} scrolling=$latestIsScrolling pause=$latestShouldPauseHighResTileRendering auto=$latestIsAutoScrollPlaying " +
                    "visible=$visibleBitmapRect required=${requiredTileIds.size} render=${tilesToRenderIds.size} recycle=${tilesToRecycleIds.size} " +
                    "cached=${tiles.size} calcMs=${PdfVerticalPerfLog.f(duration)}"
            )
        }
        if (duration > 2f) {
            Timber.tag("PdfPerformance").d(
                "Page $pageIndex | Tile Calc took ${duration}ms | Tiles Needed: ${requiredTileIds.size}"
            )
        }

        // Freeze the tile set while in motion (pan/zoom/fling/scroll):
        // keep already-sharp tiles drawn instead of dropping to low-res.
        // New renders and recycling resume once idle.
        if (latestShouldPauseHighResTileRendering) {
            if (shouldLogTileSample) {
                PdfVerticalPerfLog.d(
                    "tile-render-paused mode=$tileLogMode page=$pageIndex reason=motion scale=${PdfVerticalPerfLog.f(renderScale)} " +
                        "missing=${tilesToRenderIds.size} current=${tiles.size}"
                )
            }
            return@with
        }

        if (tilesToRecycleIds.isNotEmpty()) {
            val (tilesToRecycle, tilesToKeep) = tiles.partition { it.tileId in tilesToRecycleIds }
            tiles = tilesToKeep
            tilesToRecycle.returnToPool()
        }
        if (tilesToRenderIds.isEmpty()) return@with
        render(grid, tilesToRenderIds, tileLogMode, shouldLogHighResTile, renderScale)
    }

    private suspend fun render(
        grid: PdfTileGrid, tilesToRenderIds: Set<Int>, tileLogMode: String, shouldLogHighResTile: Boolean,
        renderScale: Float,
    ) {
        if (shouldLogHighResTile) {
            PdfVerticalPerfLog.d(
                "tile-render-queued mode=$tileLogMode page=$pageIndex missing=${tilesToRenderIds.size} scale=${PdfVerticalPerfLog.f(renderScale)} delay=${PDF_TILE_IDLE_RENDER_DELAY_MS}ms"
            )
        }
        delay(PDF_TILE_IDLE_RENDER_DELAY_MS)
        if (!kotlin.coroutines.coroutineContext.isActive) return
        if (latestShouldPauseHighResTileRendering) {
            if (shouldLogHighResTile) {
                PdfVerticalPerfLog.d(
                    "tile-render-canceled mode=$tileLogMode page=$pageIndex reason=motion-resumed missing=${tilesToRenderIds.size} scale=${PdfVerticalPerfLog.f(latestEffectiveScale)}"
                )
            }
            return
        }
        if (pdfZoomRenderScale(latestEffectiveScale) != renderScale) {
            if (shouldLogHighResTile) {
                PdfVerticalPerfLog.d(
                    "tile-render-canceled mode=$tileLogMode page=$pageIndex reason=scale-changed-before-native missing=${tilesToRenderIds.size} queuedScale=${PdfVerticalPerfLog.f(renderScale)} latestScale=${PdfVerticalPerfLog.f(latestEffectiveScale)}"
                )
            }
            return
        }

        val renderStartNanos = PdfVerticalPerfLog.nowNanos()
        val batch = PdfTileBatch()
        try {
            fun stillCurrent() = !latestShouldPauseHighResTileRendering &&
                pdfZoomRenderScale(latestEffectiveScale) == renderScale
            batch.render(tilePage, grid, tilesToRenderIds, pageIndex, tileLogMode, shouldLogHighResTile, ::stillCurrent)
            val renderMs = PdfVerticalPerfLog.elapsedMs(renderStartNanos)
            if (shouldLogHighResTile) {
                PdfVerticalPerfLog.d(
                    "tile-render-finished mode=$tileLogMode page=$pageIndex requested=${tilesToRenderIds.size} rendered=${batch.size} " +
                        "duration=${renderMs}ms scale=${PdfVerticalPerfLog.f(renderScale)} stillScrolling=$latestIsScrolling paused=$latestShouldPauseHighResTileRendering"
                )
            }
            if (kotlin.coroutines.coroutineContext.isActive && stillCurrent() && batch.size > 0) batch.publish(raster)
        } finally {
            batch.release()
        }
    }
}
