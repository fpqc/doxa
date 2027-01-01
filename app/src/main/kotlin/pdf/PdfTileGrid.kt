package io.github.fpqc.doxa.pdf

import android.graphics.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect as PageRect
import androidx.compose.ui.unit.IntRect
import io.github.fpqc.doxa.shared.pdf.pdfZoomRenderScale
import kotlin.math.roundToInt

private const val PDF_TARGET_TILE_BITMAP_SIZE_PX = 768
private const val PDF_MAX_VISIBLE_TILE_COUNT = 12

internal class PdfTileViewport(
    private val screenWidth: Float,
    private val screenHeight: Float,
    private val centeringOffsetX: Float,
    private val centeringOffsetY: Float,
    private val tileSizePx: Int,
) {
    // The camera uses the actual zoom. Only the output bitmap resolution is bucketed.
    fun visible(
        vertical: Boolean,
        rect: IntRect?,
        camera: PdfSpreadCameraContext?,
        scale: Float,
        offset: Offset,
    ): PageRect? {
        if (vertical) return rect?.let {
            PageRect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat())
        }
        return if (camera != null) {
            pdfSpreadVisiblePageRect(camera, centeringOffsetX, centeringOffsetY)
        } else {
            pdfSpreadVisiblePageRect(
                scale, offset, screenWidth, screenHeight, 0f, 0f, centeringOffsetX, centeringOffsetY,
            )
        }
    }

    fun observation(rect: PageRect?, scale: Float, paused: Boolean): List<Int>? {
        if (rect == null) return null
        val step = (tileSizePx / 2).coerceAtLeast(1)
        return listOf(
            rect.top.toInt() / step, rect.left.toInt() / step,
            rect.bottom.toInt() / step, rect.right.toInt() / step,
            (pdfZoomRenderScale(scale) * 10f).roundToInt(), if (paused) 1 else 0,
        )
    }
}

internal class PdfTileGrid(
    val width: Int,
    val height: Int,
    tileSizePx: Int,
    val renderScale: Float,
    visible: PageRect,
) {
    private val logicalTileSizePx = minOf(
        tileSizePx,
        (PDF_TARGET_TILE_BITMAP_SIZE_PX / renderScale).toInt().coerceAtLeast(64)
    )
    private val cols = (width + logicalTileSizePx - 1) / logicalTileSizePx

    val visibleBitmapRect = Rect(
        visible.left.toInt(), visible.top.toInt(), visible.right.toInt(), visible.bottom.toInt(),
    ).apply {
        if (renderScale <= 2f) inset(-logicalTileSizePx, -logicalTileSizePx)
    }

    fun requiredIds(): Set<Int> {
        val candidateTileIds = mutableListOf<Int>()
        val startCol = (visibleBitmapRect.left / logicalTileSizePx).coerceAtLeast(0)
        val endCol = ((visibleBitmapRect.right + logicalTileSizePx - 1) / logicalTileSizePx).coerceAtMost(cols)
        val startRow = (visibleBitmapRect.top / logicalTileSizePx).coerceAtLeast(0)
        val endRow = ((visibleBitmapRect.bottom + logicalTileSizePx - 1) / logicalTileSizePx).coerceAtMost(
            (height + logicalTileSizePx - 1) / logicalTileSizePx
        )

        for (row in startRow until endRow) {
            for (col in startCol until endCol) {
                candidateTileIds.add(row * cols + col)
            }
        }
        val visibleCenterX = visibleBitmapRect.exactCenterX()
        val visibleCenterY = visibleBitmapRect.exactCenterY()
        return candidateTileIds
            .sortedBy { tileId ->
                val row = tileId / cols
                val col = tileId % cols
                val dx = (col * logicalTileSizePx + logicalTileSizePx / 2f) - visibleCenterX
                val dy = (row * logicalTileSizePx + logicalTileSizePx / 2f) - visibleCenterY
                dx * dx + dy * dy
            }
            .take(PDF_MAX_VISIBLE_TILE_COUNT)
            .toSet()
    }

    fun bounds(tileId: Int): Rect {
        val row = tileId / cols
        val col = tileId % cols
        return Rect(
            col * logicalTileSizePx,
            row * logicalTileSizePx,
            minOf((col + 1) * logicalTileSizePx, width),
            minOf((row + 1) * logicalTileSizePx, height)
        )
    }
}
