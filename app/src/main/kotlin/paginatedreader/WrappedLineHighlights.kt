package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.UserHighlight
import io.github.fpqc.doxa.shared.pdf.highlightNoteBadgeBounds
import io.github.fpqc.doxa.shared.ui.PaintableHighlight
import io.github.fpqc.doxa.shared.ui.SharedNativeHighlightPaintPlan
import io.github.fpqc.doxa.shared.ui.drawHighlightNoteBadge
import io.github.fpqc.doxa.shared.ui.primaryHighlightHitAt

// Each float width region can span multiple paragraphs. Clip saved
// block-local ranges to each line and shift to region offsets for both paint and taps.
internal class WrappedLineHighlights private constructor(
    private val marks: List<PaintableHighlight>,
    private val noteEnds: List<Int>,
) {
    private val plan = SharedNativeHighlightPaintPlan.build(marks)

    fun draw(scope: DrawScope, layout: TextLayoutResult) = with(scope) {
        for (group in plan.groups) for (range in group.ranges) {
            if (group.style == HighlightStyle.BACKGROUND) {
                drawPath(layout.getPathForRange(range.first, range.last + 1), group.color)
            } else drawPaginatedHighlightLineStyle(layout, range, group.color, group.style)
        }
    }

    fun drawNotes(scope: DrawScope, layout: TextLayoutResult) {
        for (index in noteEnds) {
            val row = layout.getLineForOffset(index)
            val top = layout.getLineTop(row)
            highlightNoteBadgeBounds(
                right = layout.getBoundingBox(index).right, lineTop = top,
                lineHeight = layout.getLineBottom(row) - top, leadingAbove = 0f
            )?.let { scope.drawHighlightNoteBadge(it) }
        }
    }

    fun hit(layout: TextLayoutResult, position: Offset): Pair<UserHighlight, Rect>? {
        val hit = primaryHighlightHitAt(layout.getOffsetForPosition(position), marks) ?: return null
        val bounds = layout.getPathForRange(hit.range.first, hit.range.last + 1).getBounds()
        return if (bounds.contains(position)) hit.highlight to bounds else null
    }

    companion object {
        fun resolve(page: PaginatedPageHighlights, blockIndex: Int, start: Int, length: Int, regionOffset: Int): WrappedLineHighlights? {
            if (page.highlights.isEmpty()) return null
            val ends = mutableListOf<Int>()
            val marks = page.highlights.mapNotNull { mark ->
                val ranges = page.rangesByHighlight[mark.id]?.get(blockIndex) ?: return@mapNotNull null
                val clipped = ranges.mapNotNull { range ->
                    val left = maxOf(range.first - start, 0)
                    val right = minOf(range.last - start, length - 1)
                    if (left <= right) (left + regionOffset)..(right + regionOffset) else null
                }
                if (clipped.isEmpty()) return@mapNotNull null
                val end = page.noteEndsByHighlight[mark.id]
                if (!mark.note.isNullOrBlank() && end?.first == blockIndex) {
                    val last = end.second - start - 1 + regionOffset
                    if (clipped.any { last in it }) ends.add(last)
                }
                PaintableHighlight(mark, clipped)
            }
            return if (marks.isEmpty()) null else WrappedLineHighlights(marks, ends)
        }
    }
}
