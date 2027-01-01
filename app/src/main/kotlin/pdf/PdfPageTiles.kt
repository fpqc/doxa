package io.github.fpqc.doxa.pdf

import android.graphics.Rect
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
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import timber.log.Timber

private const val PDF_TILE_SIZE_DP = 256
private const val PDF_TARGET_TILE_BITMAP_SIZE_PX = 768
private const val PDF_MAX_VISIBLE_TILE_COUNT = 12
private const val PDF_TILE_IDLE_RENDER_DELAY_MS = 60L

private val pdfHighResTileRenderMutex = Mutex()

@OptIn(FlowPreview::class)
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
    coroutineScope: CoroutineScope,
) {
    val tileSizeDp = PDF_TILE_SIZE_DP.dp
    val tileSizePx = with(LocalDensity.current) { tileSizeDp.toPx().toInt() }
    val latestEffectiveScale by rememberUpdatedState(effectiveScale)
    val latestEffectiveOffset by rememberUpdatedState(effectiveOffset)
    val latestSpreadCameraProvider by rememberUpdatedState(spreadCameraProvider)
    val latestIsScrolling by rememberUpdatedState(isScrolling)
    val latestIsAutoScrollPlaying by rememberUpdatedState(isAutoScrollPlaying)
    val latestShouldPauseHighResTileRendering by rememberUpdatedState(shouldPauseHighResTileRendering)

    LaunchedEffect(
        this,
        needsTilingNow,
        actualBitmapWidthPx,
        actualBitmapHeightPx,
        canvasWidthPx.floatValue,
        canvasHeightPx.floatValue,
        isVerticalScroll,
        virtualPage,
        isActivePage,
        spreadCameraProvider
    ) {
        var lastTileDiagLogMs = 0L
        if (!needsTilingNow) {
            if (tiles.isNotEmpty()) {
                if (isVerticalScroll) {
                    PdfVerticalPerfLog.d(
                        "tile-clear page=$pageIndex reason=tiling-disabled count=${tiles.size} scale=${PdfVerticalPerfLog.f(latestEffectiveScale)}"
                    )
                }
                val oldTiles = tiles
                tiles = emptyList()
                withContext(Dispatchers.IO) {
                    oldTiles.forEach { PdfBitmapPool.recycle(it.bitmap) }
                }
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

        if (!isPdfPage) {
            if (tiles.isNotEmpty()) {
                if (isVerticalScroll) {
                    PdfVerticalPerfLog.d(
                        "tile-clear page=$pageIndex reason=virtual-page count=${tiles.size}"
                    )
                }
                val oldTiles = tiles
                tiles = emptyList()
                withContext(Dispatchers.IO) {
                    oldTiles.forEach { PdfBitmapPool.recycle(it.bitmap) }
                }
            }
            return@LaunchedEffect
        }

        try {
            page = withContext(Dispatchers.IO) { pdfDocumentItem.openPage(pdfPageIndex) }
            if (isVerticalScroll) {
                PdfVerticalPerfLog.d(
                    "tile-loop-open page=$pageIndex pdfPage=$pdfPageIndex bitmap=${actualBitmapWidthPx}x$actualBitmapHeightPx " +
                        "screen=${PdfVerticalPerfLog.xy(screenWidth, screenHeight)} scale=${PdfVerticalPerfLog.f(latestEffectiveScale)}"
                )
            }

            snapshotFlow {
                val rect = visibleScreenRect()
                val observedScale = latestEffectiveScale
                val observedSpreadCamera = latestSpreadCameraProvider?.invoke()
                val pauseMarker = if (latestShouldPauseHighResTileRendering) 1 else 0
                if (isVerticalScroll && rect != null) {
                    val qTop = rect.top / (tileSizePx / 2)
                    val qLeft = rect.left / (tileSizePx / 2)
                    val qBottom = rect.bottom / (tileSizePx / 2)
                    val qRight = rect.right / (tileSizePx / 2)
                    listOf(qTop, qLeft, qBottom, qRight, (pdfZoomRenderScale(observedScale) * 10f).roundToInt(), pauseMarker)
                } else if (!isVerticalScroll) {
                    // Spread mode: the visible region comes from the shared Row
                    // camera (the transform the user actually sees). Per-page
                    // inversion with offset=Zero would resolve every pan/zoom
                    // position to the page center — the "only the center goes
                    // high-res" bug.
                    val pxTl: Float
                    val pyTl: Float
                    val pxBr: Float
                    val pyBr: Float
                    val observedSpreadCamera = latestSpreadCameraProvider?.invoke()
                    if (observedSpreadCamera != null) {
                        val spreadRect = pdfSpreadVisiblePageRect(
                            camera = observedSpreadCamera,
                            centeringOffsetX = centeringOffsetX,
                            centeringOffsetY = centeringOffsetY,
                        )
                        pxTl = spreadRect.left
                        pyTl = spreadRect.top
                        pxBr = spreadRect.right
                        pyBr = spreadRect.bottom
                    } else {
                        val observedOffset = latestEffectiveOffset
                        val pivotX = screenWidth / 2f
                        val pivotY = screenHeight / 2f
                        pxTl = (((0 - observedOffset.x) - pivotX) / observedScale + pivotX) - centeringOffsetX
                        pyTl = (((0 - observedOffset.y) - pivotY) / observedScale + pivotY) - centeringOffsetY
                        pxBr = (((screenWidth - observedOffset.x) - pivotX) / observedScale + pivotX) - centeringOffsetX
                        pyBr = (((screenHeight - observedOffset.y) - pivotY) / observedScale + pivotY) - centeringOffsetY
                    }

                    val qTop = pyTl.toInt() / (tileSizePx / 2)
                    val qLeft = pxTl.toInt() / (tileSizePx / 2)
                    val qBottom = pyBr.toInt() / (tileSizePx / 2)
                    val qRight = pxBr.toInt() / (tileSizePx / 2)
                    listOf(qTop, qLeft, qBottom, qRight, (pdfZoomRenderScale(observedScale) * 10f).roundToInt(), pauseMarker)
                } else {
                    null
                }
            }.conflate().collectLatest { _ ->

                val tileCalcStart = System.nanoTime()
                if (!isActive) return@collectLatest

                val renderScale = pdfZoomRenderScale(latestEffectiveScale)
                val renderOffset = latestEffectiveOffset
                val logicalTileSizePx = minOf(
                    tileSizePx,
                    (PDF_TARGET_TILE_BITMAP_SIZE_PX / renderScale).toInt().coerceAtLeast(64)
                )

                val currentVisibleRect = visibleScreenRect()

                val pxTl: Float
                val pxBr: Float
                val pyTl: Float
                val pyBr: Float

                if (isVerticalScroll) {
                    if (currentVisibleRect != null) {
                        pxTl = currentVisibleRect.left.toFloat()
                        pyTl = currentVisibleRect.top.toFloat()
                        pxBr = currentVisibleRect.right.toFloat()
                        pyBr = currentVisibleRect.bottom.toFloat()
                    } else {
                        if (tiles.isNotEmpty()) {
                            val oldTiles = tiles
                            tiles = emptyList()
                            withContext(Dispatchers.IO) {
                                oldTiles.forEach { PdfBitmapPool.recycle(it.bitmap) }
                            }
                        }
                        return@collectLatest
                    }
                } else {
                    val spreadCamera = latestSpreadCameraProvider?.invoke()
                    if (spreadCamera != null) {
                        // Same Row-camera inversion as the snapshot key above:
                        // tiles must cover the viewport the user actually sees.
                        val spreadRect = pdfSpreadVisiblePageRect(
                            camera = spreadCamera,
                            centeringOffsetX = centeringOffsetX,
                            centeringOffsetY = centeringOffsetY,
                        )
                        pxTl = spreadRect.left
                        pyTl = spreadRect.top
                        pxBr = spreadRect.right
                        pyBr = spreadRect.bottom
                    } else {
                        val pivotX = screenWidth / 2f
                        val pivotY = screenHeight / 2f

                        pxTl = (((0 - renderOffset.x) - pivotX) / renderScale + pivotX) - centeringOffsetX
                        pyTl = (((0 - renderOffset.y) - pivotY) / renderScale + pivotY) - centeringOffsetY
                        pxBr = (((screenWidth - renderOffset.x) - pivotX) / renderScale + pivotX) - centeringOffsetX
                        pyBr = (((screenHeight - renderOffset.y) - pivotY) / renderScale + pivotY) - centeringOffsetY
                    }
                }

                val visibleBitmapRect = Rect(pxTl.toInt(), pyTl.toInt(), pxBr.toInt(), pyBr.toInt())
                val inset = if (renderScale > 2f) 0 else -logicalTileSizePx
                visibleBitmapRect.inset(inset, inset)

                val candidateTileIds = mutableSetOf<Int>()
                val cols = (actualBitmapWidthPx + logicalTileSizePx - 1) / logicalTileSizePx
                val startCol = (visibleBitmapRect.left / logicalTileSizePx).coerceAtLeast(0)
                val endCol = ((visibleBitmapRect.right + logicalTileSizePx - 1) / logicalTileSizePx).coerceAtMost(cols)
                val startRow = (visibleBitmapRect.top / logicalTileSizePx).coerceAtLeast(0)
                val endRow = ((visibleBitmapRect.bottom + logicalTileSizePx - 1) / logicalTileSizePx).coerceAtMost(
                    (actualBitmapHeightPx + logicalTileSizePx - 1) / logicalTileSizePx
                )

                for (row in startRow until endRow) {
                    for (col in startCol until endCol) {
                        candidateTileIds.add(row * cols + col)
                    }
                }
                val visibleCenterX = visibleBitmapRect.exactCenterX()
                val visibleCenterY = visibleBitmapRect.exactCenterY()
                val requiredTileIds = candidateTileIds
                    .sortedBy { tileId ->
                        val row = tileId / cols
                        val col = tileId % cols
                        val dx = (col * logicalTileSizePx + logicalTileSizePx / 2f) - visibleCenterX
                        val dy = (row * logicalTileSizePx + logicalTileSizePx / 2f) - visibleCenterY
                        dx * dx + dy * dy
                    }
                    .take(PDF_MAX_VISIBLE_TILE_COUNT)
                    .toSet()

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
                    return@collectLatest
                }

                if (tilesToRecycleIds.isNotEmpty()) {
                    val (tilesToRecycle, tilesToKeep) = tiles.partition { it.tileId in tilesToRecycleIds }
                    tiles = tilesToKeep
                    withContext(Dispatchers.IO) {
                        tilesToRecycle.forEach { PdfBitmapPool.recycle(it.bitmap) }
                    }
                }

                if (requiredTileIds != validCurrentTileIds) {
                    if (tilesToRenderIds.isNotEmpty()) {
                        if (shouldLogHighResTile) {
                            PdfVerticalPerfLog.d(
                                "tile-render-queued mode=$tileLogMode page=$pageIndex missing=${tilesToRenderIds.size} scale=${PdfVerticalPerfLog.f(renderScale)} delay=${PDF_TILE_IDLE_RENDER_DELAY_MS}ms"
                            )
                        }
                        delay(PDF_TILE_IDLE_RENDER_DELAY_MS)
                        if (!isActive) return@collectLatest
                        if (latestShouldPauseHighResTileRendering) {
                            if (shouldLogHighResTile) {
                                PdfVerticalPerfLog.d(
                                    "tile-render-canceled mode=$tileLogMode page=$pageIndex reason=motion-resumed missing=${tilesToRenderIds.size} scale=${PdfVerticalPerfLog.f(latestEffectiveScale)}"
                                )
                            }
                            return@collectLatest
                        }
                        if (pdfZoomRenderScale(latestEffectiveScale) != renderScale) {
                            if (shouldLogHighResTile) {
                                PdfVerticalPerfLog.d(
                                    "tile-render-canceled mode=$tileLogMode page=$pageIndex reason=scale-changed-before-native missing=${tilesToRenderIds.size} queuedScale=${PdfVerticalPerfLog.f(renderScale)} latestScale=${PdfVerticalPerfLog.f(latestEffectiveScale)}"
                                )
                            }
                            return@collectLatest
                        }

                        val renderStartNanos = PdfVerticalPerfLog.nowNanos()
                        val renderedTiles = withContext(Dispatchers.IO) {
                            val newTiles = mutableListOf<PdfTile>()
                            tilesToRenderIds.forEach { tileId ->
                                if (!isActive) return@forEach

                                PdfiumEngineProvider.awaitBackgroundPdfiumTurn()
                                yield()

                                val row = tileId / cols
                                val col = tileId % cols
                                val tileRect = Rect(
                                    col * logicalTileSizePx,
                                    row * logicalTileSizePx,
                                    minOf((col + 1) * logicalTileSizePx, actualBitmapWidthPx),
                                    minOf((row + 1) * logicalTileSizePx, actualBitmapHeightPx)
                                )
                                val tileRenderScale = renderScale
                                val tileRenderWidth = (tileRect.width() * tileRenderScale).toInt().coerceAtLeast(1)
                                val tileRenderHeight = (tileRect.height() * tileRenderScale).toInt().coerceAtLeast(1)

                                val tileBitmap = PdfBitmapPool.get(tileRenderWidth, tileRenderHeight)

                                val fullPageRenderWidth = (actualBitmapWidthPx * tileRenderScale).toInt()
                                val fullPageRenderHeight = (actualBitmapHeightPx * tileRenderScale).toInt()
                                val tileRenderX = (col * logicalTileSizePx * tileRenderScale).toInt()
                                val tileRenderY = (row * logicalTileSizePx * tileRenderScale).toInt()

                                val tilePage = page
                                if (tilePage == null) {
                                    PdfBitmapPool.recycle(tileBitmap)
                                    return@forEach
                                }

                                var didRenderTile = false
                                val tileRenderWaitStartNanos = PdfVerticalPerfLog.nowNanos()
                                var singleTileStartNanos = tileRenderWaitStartNanos
                                pdfHighResTileRenderMutex.withLock {
                                    val tileRenderWaitMs = PdfVerticalPerfLog.elapsedMs(tileRenderWaitStartNanos)
                                    if (shouldLogHighResTile && tileRenderWaitMs >= 16L) {
                                        PdfVerticalPerfLog.d(
                                            "tile-render-wait mode=$tileLogMode page=$pageIndex tile=$tileId duration=${tileRenderWaitMs}ms"
                                        )
                                    }
                                    if (!isActive) return@withLock
                                    if (latestShouldPauseHighResTileRendering) {
                                        if (shouldLogHighResTile) {
                                            PdfVerticalPerfLog.d(
                                                "tile-render-canceled mode=$tileLogMode page=$pageIndex reason=motion-started-before-native tile=$tileId scale=${PdfVerticalPerfLog.f(latestEffectiveScale)}"
                                            )
                                        }
                                        return@withLock
                                    }
                                    if (pdfZoomRenderScale(latestEffectiveScale) != renderScale) {
                                        if (shouldLogHighResTile) {
                                            PdfVerticalPerfLog.d(
                                                "tile-render-canceled mode=$tileLogMode page=$pageIndex reason=scale-changed-at-native tile=$tileId queuedScale=${PdfVerticalPerfLog.f(renderScale)} latestScale=${PdfVerticalPerfLog.f(latestEffectiveScale)}"
                                            )
                                        }
                                        return@withLock
                                    }
                                    singleTileStartNanos = PdfVerticalPerfLog.nowNanos()
                                    tilePage.renderPageBitmap(
                                        bitmap = tileBitmap,
                                        startX = -tileRenderX,
                                        startY = -tileRenderY,
                                        drawSizeX = fullPageRenderWidth,
                                        drawSizeY = fullPageRenderHeight,
                                        renderAnnot = true
                                    )
                                    didRenderTile = true
                                }
                                if (!didRenderTile) {
                                    PdfBitmapPool.recycle(tileBitmap)
                                    return@forEach
                                }
                                val singleTileMs = PdfVerticalPerfLog.elapsedMs(singleTileStartNanos)
                                if (shouldLogHighResTile && singleTileMs >= 16L) {
                                    PdfVerticalPerfLog.d(
                                        "tile-render-slow mode=$tileLogMode page=$pageIndex tile=$tileId duration=${singleTileMs}ms " +
                                            "tileBitmap=${tileBitmap.width}x${tileBitmap.height} full=${fullPageRenderWidth}x$fullPageRenderHeight scale=${PdfVerticalPerfLog.f(tileRenderScale)}"
                                    )
                                }

                                newTiles += PdfTile(tileBitmap, tileRect, tileId, renderScale)
                            }
                            newTiles
                        }
                        val renderMs = PdfVerticalPerfLog.elapsedMs(renderStartNanos)
                        if (shouldLogHighResTile) {
                            PdfVerticalPerfLog.d(
                                "tile-render-finished mode=$tileLogMode page=$pageIndex requested=${tilesToRenderIds.size} rendered=${renderedTiles.size} " +
                                    "duration=${renderMs}ms scale=${PdfVerticalPerfLog.f(renderScale)} stillScrolling=$latestIsScrolling paused=$latestShouldPauseHighResTileRendering"
                            )
                        }

                        if (!isActive) {
                            withContext(Dispatchers.IO) {
                                renderedTiles.forEach { PdfBitmapPool.recycle(it.bitmap) }
                            }
                            return@collectLatest
                        }
                        if (renderedTiles.isNotEmpty() && latestShouldPauseHighResTileRendering) {
                            if (shouldLogHighResTile) {
                                PdfVerticalPerfLog.d(
                                    "tile-render-discarded mode=$tileLogMode page=$pageIndex reason=motion-before-commit rendered=${renderedTiles.size} scale=${PdfVerticalPerfLog.f(latestEffectiveScale)}"
                                )
                            }
                            withContext(Dispatchers.IO) {
                                renderedTiles.forEach { PdfBitmapPool.recycle(it.bitmap) }
                            }
                            return@collectLatest
                        }
                        if (renderedTiles.isNotEmpty() && pdfZoomRenderScale(latestEffectiveScale) != renderScale) {
                            if (shouldLogHighResTile) {
                                PdfVerticalPerfLog.d(
                                    "tile-render-discarded mode=$tileLogMode page=$pageIndex reason=scale-changed-before-commit rendered=${renderedTiles.size} queuedScale=${PdfVerticalPerfLog.f(renderScale)} latestScale=${PdfVerticalPerfLog.f(latestEffectiveScale)}"
                                )
                            }
                            withContext(Dispatchers.IO) {
                                renderedTiles.forEach { PdfBitmapPool.recycle(it.bitmap) }
                            }
                            return@collectLatest
                        }

                        if (renderedTiles.isNotEmpty()) {
                            val renderedIds = renderedTiles.map { it.tileId }.toSet()
                            val replacedTiles = tiles.filter { it.tileId in renderedIds }
                            tiles = tiles.filterNot { it.tileId in renderedIds } + renderedTiles

                            if (replacedTiles.isNotEmpty()) {
                                coroutineScope.launch(Dispatchers.IO) {
                                    replacedTiles.forEach { PdfBitmapPool.recycle(it.bitmap) }
                                }
                            }
                        }
                    }
                }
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
