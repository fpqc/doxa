// PaginatedReader.kt
@file:Suppress("VariableNeverRead")

package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.unit.isSpecified
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.epubreader.UserHighlight
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.pdf.HighlightNoteBadgeBounds
import io.github.fpqc.doxa.shared.pdf.highlightNoteBadgeBounds
import io.github.fpqc.doxa.shared.ui.PaintableHighlight
import io.github.fpqc.doxa.shared.ui.drawHighlightNoteBadge
import io.github.fpqc.doxa.shared.ui.SharedNativeHighlightPaintPlan
import kotlinx.coroutines.flow.first
import timber.log.Timber

private data class EmphasisMarkInfo(val center: Offset, val radius: Float, val color: Color)
private data class HighlightDrawInfo(val path: Path, val color: Color, val style: HighlightStyle, val range: IntRange)
private data class UnderlineDrawInfo(val path: Path?, val effect: PathEffect?, val minX: Float, val maxX: Float, val y: Float, val decoStyle: String, val decoColor: Color)

@Composable
internal fun paragraphDrawing(
    block: TextContentBlock, pageIndex: Int,
    textLayoutResult: TextLayoutResult?, text: AnnotatedString,
    style: TextStyle, themeTextColor: Color,
    activeSelection: PaginatedSelection?,
    highlightRanges: Map<String, List<IntRange>>,
    noteBadgeEndOffsets: Map<String, Int>,
    highlightById: Map<String, UserHighlight>,
    speechPaint: ParagraphSpeechPaint?,
    latestTextLayoutResult: State<TextLayoutResult?>,
): Modifier {
    val density = LocalDensity.current
    val cachedHighlights = rememberHighlightPaths(block, highlightRanges, highlightById, textLayoutResult)

    val noteBadgeDraws = rememberNoteBadgeBounds(textLayoutResult, noteBadgeEndOffsets, highlightById)

    val cachedEmphasisMarks = rememberEmphasis(block, textLayoutResult, text, style, density)

    val cachedUnderlines = rememberUnderlines(block, textLayoutResult, text, style)
    val rubyDraws = rememberHorizontalRubyDraws(
        layoutResult = textLayoutResult,
        rubies = block.rubies,
        baseColor = style.color.takeIf { it.isSpecified } ?: themeTextColor,
        baseFontFamily = style.fontFamily,
        baseFontSize = textLayoutResult?.layoutInput?.style?.fontSize?.takeIf { it.isSpecified }
            ?: style.fontSize
    )

    val noteBadgeDrawer = Modifier.drawWithContent {
        drawContent()
        noteBadgeDraws.forEach { bounds -> drawHighlightNoteBadge(bounds) }
    }

    val customDrawer = Modifier.drawBehind {
        val drawStartTime = System.currentTimeMillis()

        textLayoutResult?.let { layoutResult ->
            if (activeSelection != null) {
                val currentBlockAbs = getTextBlockCharOffset(block)
                val isSelectedOnPage = isBlockSelectedOnPage(block, pageIndex, activeSelection)
                val isStart =
                    pageIndex == activeSelection.startPageIndex &&
                        block.blockIndex == activeSelection.startBlockIndex &&
                        currentBlockAbs == activeSelection.startBlockCharOffset
                val isEnd =
                    pageIndex == activeSelection.endPageIndex &&
                        block.blockIndex == activeSelection.endBlockIndex &&
                        currentBlockAbs == activeSelection.endBlockCharOffset

                if (isSelectedOnPage) {
                    val sOffset = if (isStart) activeSelection.startOffset else 0
                    val eOffset = if (isEnd) activeSelection.endOffset else layoutResult.layoutInput.text.length

                    if (sOffset < eOffset) {
                        try {
                            val path = layoutResult.getPathForRange(sOffset, eOffset)
                            drawPath(path, Color(0xFF1976D2).copy(alpha = 0.3f))
                        } catch (e: Exception) {
                            Timber.tag("DecorationsDiag").e(e, "Highlight path out of bounds")
                        }
                    }
                }
            }

            val layout = textLayoutResult
            cachedHighlights.forEach { highlight ->
                when (highlight.style) {
                    HighlightStyle.BACKGROUND -> drawPath(highlight.path, highlight.color, blendMode = BlendMode.SrcOver)
                    HighlightStyle.UNDERLINE,
                    HighlightStyle.WAVY_UNDERLINE,
                    HighlightStyle.STRIKETHROUGH -> {
                        drawPaginatedHighlightLineStyle(layout, highlight.range, highlight.color, highlight.style)
                    }
                }
            }

            cachedEmphasisMarks.forEach { mark ->
                drawCircle(mark.color, mark.radius, mark.center, style = Stroke(1f))
            }

            drawRubyDraws(rubyDraws)

            drawUnderlines(cachedUnderlines)
        }
        val drawDuration = System.currentTimeMillis() - drawStartTime
        if (drawDuration > 5) {
            Timber.tag("DecorationsDiag").w("Modifier.drawBehind took ${drawDuration}ms for block ${block.blockIndex}")
        }
    }
    return customDrawer
        .then(if (speechPaint == null) Modifier else Modifier.drawBehind {
            latestTextLayoutResult.value?.let { drawParagraphSpeech(it, speechPaint) }
        })
        .then(noteBadgeDrawer)
}

@Composable
private fun rememberHighlightPaths(
    block: TextContentBlock, highlightRanges: Map<String, List<IntRange>>,
    highlightById: Map<String, UserHighlight>, textLayoutResult: TextLayoutResult?,
): List<HighlightDrawInfo> {
    // What the cached paint below actually depends on.
    //
    // Ranges are ids and offsets, which a recolour does not change, so keying the cache on them alone
    // meant a recolour left every key equal: Compose skipped the block and the highlight kept its old
    // colour on screen even though the model had the new one. The colour and style are resolved
    // *inside* the cache, so they have to appear in its identity. Only the highlights this block
    // paints are folded in, so editing an unrelated highlight does not invalidate every block.
    val highlightPaintKey = remember(highlightRanges, highlightById) {
        paginatedHighlightPaintKey(highlightRanges, highlightById)
    }
    // Ranges are resolved by the caller against the whole chapter and arrive ready to paint. Resolving
    // them here instead, per block, is what let a sentence repeated across a chapter paint on every
    // block holding a copy of it.
    return remember(block, highlightRanges, textLayoutResult, highlightPaintKey) {
        val startTime = System.currentTimeMillis()
        val paths = mutableListOf<HighlightDrawInfo>()
        val layout = textLayoutResult
        if (layout != null && highlightRanges.isNotEmpty()) {
            // One plan for both platforms. Merging same-colour, same-style ranges here means an
            // overlap is filled once instead of once per highlight, so two translucent highlights over
            // the same words no longer compound into a darker patch than either one alone.
            val paintable = highlightRanges.mapNotNull { (highlightId, ranges) ->
                highlightById[highlightId]?.let { PaintableHighlight(it, ranges) }
            }
            val plan = SharedNativeHighlightPaintPlan.build(paintable)
            for (group in plan.groups) {
                for (range in group.ranges) {
                    try {
                        val path = layout.getPathForRange(range.first, range.last + 1)
                        paths.add(HighlightDrawInfo(path, group.color, group.style, range))
                    } catch (e: Exception) {
                        Timber.tag("DecorationsDiag").e(e, "Highlight path out of bounds")
                    }
                }
            }

        }
        val duration = System.currentTimeMillis() - startTime
        if (duration > 5) {
            Timber.tag("DecorationsDiag").w("Calculated highlight paths for block ${block.blockIndex} in ${duration}ms")
        }
        paths
    }
}

@Composable
private fun rememberNoteBadgeBounds(
    textLayoutResult: TextLayoutResult?, noteBadgeEndOffsets: Map<String, Int>,
    highlightById: Map<String, UserHighlight>,
) = remember(textLayoutResult, noteBadgeEndOffsets, highlightById) {
        val layout = textLayoutResult
        if (layout == null || noteBadgeEndOffsets.isEmpty()) {
            emptyList<HighlightNoteBadgeBounds>()
        } else {
            val layoutTextLength = layout.layoutInput.text.length
            if (layoutTextLength == 0) {
                emptyList()
            } else {
                noteBadgeEndOffsets.mapNotNull { (highlightId, endOffset) ->
                    val highlight = highlightById[highlightId]
                    if (highlight == null || highlight.note.isNullOrBlank()) {
                        null
                    } else {
                        try {
                            val lastIndex = (endOffset - 1).coerceIn(0, layoutTextLength - 1)
                            val characterBox = layout.getBoundingBox(lastIndex)
                            val line = layout.getLineForOffset(lastIndex)
                            val lineTop = layout.getLineTop(line)
                            val lineHeight = layout.getLineBottom(line) - lineTop
                            highlightNoteBadgeBounds(
                                right = characterBox.right,
                                lineTop = lineTop,
                                lineHeight = lineHeight,
                                // The highlight's fill covers the whole line box, so there is no
                                // leading above it to borrow: the mark stays inside the fill.
                                leadingAbove = 0f,
                            )
                        } catch (error: Exception) {
                            Timber.tag("DecorationsDiag").e(error, "Note badge out of bounds")
                            null
                        }
                    }
                }
            }
        }
    }

@Composable
private fun rememberEmphasis(
    block: TextContentBlock, textLayoutResult: TextLayoutResult?, text: AnnotatedString,
    style: TextStyle, density: Density,
) = remember(textLayoutResult, text, style.color, density) {
        val startTime = System.currentTimeMillis()
        val marks = mutableListOf<EmphasisMarkInfo>()
        val layout = textLayoutResult
        if (layout != null) {
            val emphasisAnnotations = text.getStringAnnotations("TextEmphasis", 0, text.length)
            if (emphasisAnnotations.isNotEmpty()) {
                with(density) { // Provides the scope for .toPx()
                    emphasisAnnotations.forEach { annotation ->
                        val emphasis = parseEmphasisAnnotation(annotation.item, style.color)
                        val markColor = if (emphasis.color.isSpecified) emphasis.color else style.color
                        val markSize = layout.layoutInput.style.fontSize.toPx() * 0.3f
                        for (offset in annotation.start until annotation.end) {
                            if (offset >= text.text.length || text.text[offset].isWhitespace()) continue
                            try {
                                val boundingBox = layout.getBoundingBox(offset)
                                val center = Offset(
                                    boundingBox.center.x,
                                    if (emphasis.position == "under") boundingBox.bottom + markSize * 0.1f
                                    else boundingBox.top - markSize * 0.1f
                                )
                                marks.add(EmphasisMarkInfo(center, markSize / 2, markColor))
                            } catch (e: Exception) {
                                Timber.tag("DecorationsDiag").e(e, "Emphasis mark out of bounds")
                            }
                        }
                    }
                }
            }
        }
        val duration = System.currentTimeMillis() - startTime
        if (duration > 5) {
            Timber.tag("DecorationsDiag").w("Calculated emphasis marks for block ${block.blockIndex} in ${duration}ms")
        }
        marks
    }

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawUnderlines(cachedUnderlines: List<UnderlineDrawInfo>) {
    cachedUnderlines.forEach { line ->
        when (line.decoStyle) {
            "wavy" -> {
                line.path?.let { p ->
                    drawPath(p, color = line.decoColor, style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            "dashed", "dotted" -> {
                drawLine(
                    color = line.decoColor,
                    start = Offset(line.minX, line.y),
                    end = Offset(line.maxX, line.y),
                    strokeWidth = if (line.decoStyle == "dotted") 2.dp.toPx() else 1.dp.toPx(),
                    cap = if (line.decoStyle == "dotted") StrokeCap.Round else StrokeCap.Butt,
                    pathEffect = line.effect
                )
            }
            else -> { // Solid or Double
                drawLine(
                    color = line.decoColor,
                    start = Offset(line.minX, line.y),
                    end = Offset(line.maxX, line.y),
                    strokeWidth = 1.dp.toPx()
                )
                if (line.decoStyle == "double") {
                    drawLine(
                        color = line.decoColor,
                        start = Offset(line.minX, line.y + 2.dp.toPx()),
                        end = Offset(line.maxX, line.y + 2.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberUnderlines(
    block: TextContentBlock, textLayoutResult: TextLayoutResult?,
    text: AnnotatedString, style: TextStyle,
): List<UnderlineDrawInfo> {
    val density = LocalDensity.current
    return remember(textLayoutResult, text, style.color, density) {
        val startTime = System.currentTimeMillis()
        val lines = mutableListOf<UnderlineDrawInfo>()
        val layout = textLayoutResult
        if (layout != null) {
            val customUnderlines = text.getStringAnnotations("CustomUnderline", 0, text.length)
            if (customUnderlines.isNotEmpty()) {
                val maxIdx = maxOf(0, text.length - 1)
                val groupedUnderlines = customUnderlines.groupBy { it.item }
                val mergedUnderlines = mutableListOf<AnnotatedString.Range<String>>()

                groupedUnderlines.forEach { (item, annotations) ->
                    val sorted = annotations.sortedBy { it.start }
                    var currentStart = -1
                    var currentEnd = -1

                    for (ann in sorted) {
                        if (currentStart == -1) {
                            currentStart = ann.start
                            currentEnd = ann.end
                        } else if (ann.start <= currentEnd) {
                            currentEnd = maxOf(currentEnd, ann.end)
                        } else {
                            mergedUnderlines.add(AnnotatedString.Range(item, currentStart, currentEnd))
                            currentStart = ann.start
                            currentEnd = ann.end
                        }
                    }
                    if (currentStart != -1) {
                        mergedUnderlines.add(AnnotatedString.Range(item, currentStart, currentEnd))
                    }
                }

                with(density) {
                    mergedUnderlines.forEach { annotation ->
                        val parts = annotation.item.split('|')
                        val decoStyle = parts.getOrNull(0) ?: "solid"
                        val colorStr = parts.getOrNull(1) ?: "Unspecified"
                        val decoColor = if (colorStr != "Unspecified") Color(colorStr.toULong()) else style.color

                        val safeStart = annotation.start.coerceIn(0, text.length)
                        val safeEnd = annotation.end.coerceIn(0, text.length)
                        if (safeStart < safeEnd) {
                            val startLine = layout.getLineForOffset(safeStart.coerceIn(0, maxIdx))
                            val endLine = layout.getLineForOffset((safeEnd - 1).coerceIn(0, maxIdx))

                            for (line in startLine..endLine) {
                                val lineStart = layout.getLineStart(line)
                                val lineEnd = layout.getLineEnd(line, visibleEnd = true)

                                val intersectionStart = maxOf(safeStart, lineStart)
                                val intersectionEnd = minOf(safeEnd, lineEnd)

                                var actualStart = intersectionStart
                                while (actualStart < intersectionEnd && text[actualStart].isWhitespace()) {
                                    actualStart++
                                }

                                var actualEnd = intersectionEnd
                                while (actualEnd > actualStart && text[actualEnd - 1].isWhitespace()) {
                                    actualEnd--
                                }

                                if (actualStart < actualEnd) {
                                    var minX = Float.POSITIVE_INFINITY
                                    var maxX = Float.NEGATIVE_INFINITY
                                    for (i in actualStart until actualEnd) {
                                        try {
                                            val box = layout.getBoundingBox(i)
                                            minX = minOf(minX, box.left, box.right)
                                            maxX = maxOf(maxX, box.left, box.right)
                                        } catch (e: Exception) {
                                            Timber.tag("DecorationsDiag").e(e, "Underline box out of bounds")
                                        }
                                    }

                                    if (minX < maxX && !minX.isInfinite() && !maxX.isInfinite()) {
                                        val baseline = layout.getLineBaseline(line)
                                        val defaultOffset = layout.layoutInput.style.fontSize.toPx() * 0.1f
                                        val requestedOffset = parts.getOrNull(2)?.toFloatOrNull()?.dp?.toPx()
                                        val y = baseline + (requestedOffset ?: defaultOffset)

                                        var underlinePath: Path? = null
                                        var effect: PathEffect? = null

                                        when (decoStyle) {
                                            "wavy" -> {
                                                underlinePath = Path()
                                                underlinePath.moveTo(minX, y)
                                                val waveLength = 4.dp.toPx()
                                                val amplitude = 1.dp.toPx()
                                                var currentX = minX
                                                var isUp = true

                                                while (currentX < maxX) {
                                                    val nextX = minOf(currentX + waveLength / 2f, maxX)
                                                    val midX = currentX + (nextX - currentX) / 2f
                                                    val cpY = if (isUp) y - amplitude else y + amplitude
                                                    underlinePath.quadraticTo(midX, cpY, nextX, y)
                                                    currentX = nextX
                                                    isUp = !isUp
                                                }
                                            }
                                            "dashed" -> {
                                                effect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                                            }
                                            "dotted" -> {
                                                effect = PathEffect.dashPathEffect(floatArrayOf(1f, 4.dp.toPx()))
                                            }
                                        }

                                        lines.add(UnderlineDrawInfo(underlinePath, effect, minX, maxX, y, decoStyle, decoColor))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val duration = System.currentTimeMillis() - startTime
        if (duration > 5) {
            Timber.tag("DecorationsDiag").w("Calculated custom underlines for block ${block.blockIndex} in ${duration}ms")
        }
        lines
    }

}
