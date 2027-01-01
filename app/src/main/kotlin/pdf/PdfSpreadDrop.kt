package io.github.fpqc.doxa.pdf

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

/** Mirrors the centered Row. Document direction is already encoded in displayOrder.
 * Only the host's layout direction can still mirror the physical slots. */
internal fun pdfSpreadSheets(
    displayOrder: List<Int>,
    width: Float,
    height: Float,
    gap: Float,
    layoutRtl: Boolean,
    aspect: (Int) -> Float,
): Map<Int, Rect> {
    val order = if (layoutRtl) displayOrder.asReversed() else displayOrder
    val sizes = order.map { page ->
        val ratio = aspect(page).takeIf { it.isFinite() && it > 0f } ?: 1f
        val w = pdfSpreadPageSlotWidth(width, height, gap, order.size, ratio)
        Size(w, w / ratio)
    }
    var left = (width - sizes.sumOf { it.width.toDouble() }.toFloat() - gap * (order.size - 1)) / 2f
    return buildMap {
        order.forEachIndexed { i, page ->
            val size = sizes[i]
            put(page, Rect(Offset(left, (height - size.height) / 2f), size))
            left += size.width + gap
        }
    }
}

// Use distance to the sheet edge, not its center. Facing pages can have different widths.
internal fun Map<Int, Rect>.pdfDropPage(centerX: Float): Int? =
    entries.minByOrNull { (_, sheet) -> maxOf(sheet.left - centerX, centerX - sheet.right, 0f) }?.key

internal fun Rect.pdfTextBoxDrop(topLeft: Offset, relative: Size, padding: Float): Rect {
    fun position(coordinate: Float, extent: Float, relativeExtent: Float): Float {
        val last = (1f - relativeExtent).coerceAtLeast(0f)
        val inset = (padding / extent).coerceAtMost(last / 2f)
        return (coordinate / extent).coerceIn(inset, last - inset)
    }
    val x = position(topLeft.x - left, width, relative.width)
    val y = position(topLeft.y - top, height, relative.height)
    return Rect(Offset(x, y), relative)
}
