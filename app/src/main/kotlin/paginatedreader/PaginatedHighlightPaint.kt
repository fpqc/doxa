package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import io.github.fpqc.doxa.epubreader.UserHighlight
import io.github.fpqc.doxa.shared.HighlightStyle

internal fun DrawScope.drawPaginatedHighlightLineStyle(
    layout: TextLayoutResult,
    range: IntRange,
    color: Color,
    style: HighlightStyle
) {
    val start = range.first.coerceIn(0, layout.layoutInput.text.length)
    val endExclusive = (range.last + 1).coerceIn(start, layout.layoutInput.text.length)
    if (endExclusive <= start) return
    val startLine = layout.getLineForOffset(start)
    val endLine = layout.getLineForOffset((endExclusive - 1).coerceAtLeast(start))
    for (line in startLine..endLine) {
        val lineStart = maxOf(start, layout.getLineStart(line))
        val lineEnd = minOf(endExclusive, layout.getLineEnd(line, visibleEnd = true))
        if (lineEnd <= lineStart) continue
        val bounds = layout.getPathForRange(lineStart, lineEnd).getBounds()
        if (bounds.width <= 0f || bounds.height <= 0f) continue
        val y = when (style) {
            HighlightStyle.STRIKETHROUGH -> bounds.top + bounds.height * 0.52f
            else -> bounds.bottom - bounds.height * 0.12f
        }
        if (style == HighlightStyle.WAVY_UNDERLINE) {
            val amplitude = (bounds.height * 0.08f).coerceIn(1.2f, 3.5f)
            val wavelength = (bounds.height * 0.62f).coerceIn(6f, 14f)
            val path = Path()
            var x = bounds.left
            path.moveTo(x, y)
            while (x < bounds.right) {
                val midX = (x + wavelength / 2f).coerceAtMost(bounds.right)
                val nextX = (x + wavelength).coerceAtMost(bounds.right)
                path.quadraticBezierTo(x + wavelength / 4f, y - amplitude, midX, y)
                path.quadraticBezierTo(x + wavelength * 0.75f, y + amplitude, nextX, y)
                x += wavelength
            }
            drawPath(path, color = color.copy(alpha = 0.92f), style = Stroke(width = (bounds.height * 0.06f).coerceIn(1.2f, 3f), cap = StrokeCap.Round))
        } else {
            drawLine(
                color = color.copy(alpha = 0.92f),
                start = Offset(bounds.left, y),
                end = Offset(bounds.right, y),
                strokeWidth = (bounds.height * 0.08f).coerceIn(1.5f, 4f),
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Identity of what a block's highlight paint is built from: which highlights, in what colour, with
 * what style.
 *
 * The paint cache used to be keyed on ranges alone. Ranges are ids and offsets, and a recolour
 * changes neither, so every key stayed equal, Compose skipped the block, and the highlight kept its
 * old colour on screen while the model already held the new one. The colour and style are resolved
 * *inside* the cached block, so they have to be part of its identity.
 *
 * Only the highlights this block actually paints are folded in, so editing an unrelated highlight
 * does not invalidate every block on the page. Ids are sorted so map iteration order cannot make the
 * key flap; `effectiveArgb` covers both named and custom palette colours.
 */
internal fun paginatedHighlightPaintKey(
    highlightRanges: Map<String, List<IntRange>>,
    highlightById: Map<String, UserHighlight>
): String = buildString {
    highlightRanges.keys.sorted().forEach { id ->
        val highlight = highlightById[id]
        append(id).append('=')
        append(highlight?.effectiveArgb ?: 0).append(':')
        append(highlight?.style?.id.orEmpty()).append(';')
    }
}
