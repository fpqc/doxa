package io.github.fpqc.doxa.paginatedreader

import android.icu.text.BreakIterator
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.reader.RsvpWord

@Immutable
internal data class RsvpBackgroundHighlight(
    val chapterIndex: Int,
    val blockIndex: Int,
    val wordStart: Int,
    val wordEnd: Int,
    val pivotStart: Int,
    val pivotEnd: Int,
    val stopped: Boolean = false,
)

internal data class RsvpLocalHighlight(
    val wordStart: Int,
    val wordEnd: Int,
    val pivotStart: Int,
    val pivotEnd: Int,
    val stopped: Boolean,
)

internal fun RsvpWord.toBackgroundHighlight(stopped: Boolean = false): RsvpBackgroundHighlight {
    if (text.isEmpty()) {
        return RsvpBackgroundHighlight(spineIndex, blockIndex, charOffset, charOffset, charOffset, charOffset, stopped)
    }

    var index = safeOrpIndex
    var end = safeOrpEndIndex
    if (text.any { it.code >= 128 }) {
        val iterator = BreakIterator.getCharacterInstance()
        iterator.setText(text)
        val next = iterator.following(index).coerceIn(0, text.length)
        index = iterator.preceding(next).coerceIn(0, text.length)
        end = next
    }
    return RsvpBackgroundHighlight(spineIndex, blockIndex, charOffset, charEnd, charOffset + index, charOffset + end, stopped)
}

internal fun RsvpBackgroundHighlight.localRangeFor(
    chapterIndex: Int?,
    block: TextContentBlock,
): RsvpLocalHighlight? {
    if (chapterIndex == null || chapterIndex != this.chapterIndex || block.blockIndex != blockIndex) return null

    val blockStart = block.startCharOffsetInSource
    val blockEnd = blockStart + block.content.length
    val ws = maxOf(wordStart, blockStart)
    val we = minOf(wordEnd, blockEnd)
    if (ws >= we) return null

    val ps = pivotStart.coerceIn(ws, we)
    val pe = pivotEnd.coerceIn(ps, we)
    return RsvpLocalHighlight(ws - blockStart, we - blockStart, ps - blockStart, pe - blockStart, stopped)
}

internal val LocalRsvpBackgroundHighlight: ProvidableCompositionLocal<State<RsvpBackgroundHighlight?>> =
    staticCompositionLocalOf { mutableStateOf(null) }

internal val LocalReaderChapterIndex: ProvidableCompositionLocal<Int?> = compositionLocalOf { null }

internal fun Modifier.rsvpBackgroundHighlight(
    latestTextLayoutResult: State<TextLayoutResult?>,
    block: TextContentBlock,
    @Suppress("UNUSED_PARAMETER") themeBackgroundColor: Color,
    @Suppress("UNUSED_PARAMETER") themeTextColor: Color,
    isDarkTheme: Boolean,
    chapterIndex: Int?,
    highlightState: State<RsvpBackgroundHighlight?>,
    ttsWordState: State<TtsWordHighlight?>? = null,
    hitRegistry: RsvpWordHitRegistry? = null,
): Modifier = drawWithContent {
    drawContent()
    val mark = highlightState.value
    if (mark != null) {
        val local = mark.localRangeFor(chapterIndex, block) ?: return@drawWithContent
        val layout = latestTextLayoutResult.value ?: return@drawWithContent
        val textLen = layout.layoutInput.text.length
        val ws = local.wordStart.coerceIn(0, textLen)
        val we = local.wordEnd.coerceIn(0, textLen)
        val ps = local.pivotStart.coerceIn(0, textLen)
        val pe = local.pivotEnd.coerceIn(0, textLen)
        if (ws >= we) return@drawWithContent

        val windowFill = if (isDarkTheme) Color.White else Color(0xFF141414)
        val redColor = if (isDarkTheme) Color(0xFFD32F2F) else Color(0xFFFF5252)
        val borderColor = redColor.copy(alpha = if (mark.stopped) 1f else 0.9f)
        val pivotTint = redColor.copy(alpha = if (isDarkTheme) 0.16f else 0.22f)
        val padX = 3.5.dp.toPx()
        val padY = 1.5.dp.toPx()
        val radius = CornerRadius(5.dp.toPx())
        val border = Stroke(1.25.dp.toPx())
        val pivotRadius = CornerRadius(3.dp.toPx())
        val barHeight = 2.dp.toPx()

        for (line in layout.getLineForOffset(ws)..layout.getLineForOffset(we - 1)) {
            val segStart = maxOf(ws, layout.getLineStart(line))
            val segEnd = minOf(we, layout.getLineEnd(line, visibleEnd = true))
            if (segStart >= segEnd) continue
            val (segLeft, segRight) = layout.highlightHorizontalBounds(segStart, segEnd) ?: continue

            val lineTop = layout.getLineTop(line)
            val lineBottom = layout.getLineBottom(line)
            val winLeft = segLeft - padX
            val winRight = segRight + padX
            val winTop = lineTop - padY
            val winBottom = lineBottom + padY
            val windowOrigin = Offset(winLeft, winTop)
            val windowSize = Size(winRight - winLeft, winBottom - winTop)
            drawRoundRect(windowFill, windowOrigin, windowSize, radius)
            drawRoundRect(borderColor, windowOrigin, windowSize, radius, style = border)

            val pStart = maxOf(ps, segStart)
            val pEnd = minOf(pe, segEnd)
            val pivot = if (pStart < pEnd) layout.highlightHorizontalBounds(pStart, pEnd) else null
            if (pivot != null) {
                val (pLeft, pRight) = pivot
                drawRoundRect(
                    pivotTint,
                    Offset(pLeft, lineTop),
                    Size(pRight - pLeft, lineBottom - lineTop),
                    pivotRadius,
                )
                drawRect(redColor, Offset(pLeft, lineBottom - barHeight), Size(pRight - pLeft, barHeight))
            }

            clipRect(segLeft - 0.5f, lineTop, segRight + 0.5f, lineBottom) {
                drawText(textLayoutResult = layout, color = redColor)
            }
        }
        return@drawWithContent
    }

    val ttsWord = ttsWordState?.value ?: return@drawWithContent
    val range = ttsWord.localRangeFor(chapterIndex, block) ?: return@drawWithContent
    val layout = latestTextLayoutResult.value ?: return@drawWithContent
    val textLen = layout.layoutInput.text.length
    val ws = range.first.coerceIn(0, textLen)
    val we = (range.last + 1).coerceIn(0, textLen)
    if (ws >= we) return@drawWithContent

    val fill = if (isDarkTheme) Color(0xFFFFB74D).copy(alpha = 0.34f) else Color(0xFFD32F2F).copy(alpha = 0.22f)
    val barColor = if (isDarkTheme) Color(0xFFEF5350) else Color(0xFFD32F2F)
    val padX = 2.dp.toPx()
    val padY = 0.5.dp.toPx()
    val radius = CornerRadius(4.dp.toPx())
    val barHeight = 2.dp.toPx()

    for (line in layout.getLineForOffset(ws)..layout.getLineForOffset(we - 1)) {
        val segStart = maxOf(ws, layout.getLineStart(line))
        val segEnd = minOf(we, layout.getLineEnd(line, visibleEnd = true))
        if (segStart >= segEnd) continue
        val (segLeft, segRight) = layout.highlightHorizontalBounds(segStart, segEnd) ?: continue

        val lineTop = layout.getLineTop(line)
        val lineBottom = layout.getLineBottom(line)
        drawRoundRect(
            fill,
            Offset(segLeft - padX, lineTop - padY),
            Size(segRight - segLeft + padX * 2f, lineBottom - lineTop + padY * 2f),
            radius,
        )
        drawRect(barColor, Offset(segLeft, lineBottom - barHeight), Size(segRight - segLeft, barHeight))
    }
}.then(
    if (hitRegistry != null && chapterIndex != null) {
        Modifier.onGloballyPositioned { coords ->
            hitRegistry.register(chapterIndex, block, { latestTextLayoutResult.value }, coords)
        }
    } else Modifier
)

private fun TextLayoutResult.highlightHorizontalBounds(start: Int, end: Int): Pair<Float, Float>? {
    var left = Float.POSITIVE_INFINITY
    var right = Float.NEGATIVE_INFINITY
    for (offset in start until end) {
        val box = getBoundingBox(offset)
        if (box.isEmpty || !box.isFinite) continue
        left = minOf(left, box.left)
        right = maxOf(right, box.right)
    }
    if (left < right) return left to right

    val startX = getHorizontalPosition(start, usePrimaryDirection = true)
    val endX = getHorizontalPosition(end, usePrimaryDirection = true)
    if (!startX.isFinite() || !endX.isFinite() || startX == endX) return null
    return minOf(startX, endX) to maxOf(startX, endX)
}
