/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.reader.withoutForegroundColorSpans
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlinx.coroutines.ensureActive

/** Source offsets include two separator characters between adjacent paragraphs. */
internal class FloatWrapText(val paragraphs: List<ParagraphBlock>) {
    val starts = IntArray(paragraphs.size)
    val text = buildAnnotatedString {
        paragraphs.forEachIndexed { index, paragraph ->
            if (index > 0) append("\n\n")
            starts[index] = length
            append(paragraph.content)
        }
    }

    fun gapAfter(index: Int, end: Int, density: Density): Float {
        if (index >= paragraphs.lastIndex || end != starts[index] + paragraphs[index].content.length) return 0f
        return with(density) {
            maxOf(paragraphs[index].style.margin.bottom.toPx(), paragraphs[index + 1].style.margin.top.toPx())
        }
    }
}

/** The same two width regions drive pagination, splitting and drawing. */
internal class FloatWrapFlow(
    val source: FloatWrapText,
    val width: Int,
    val imageWidth: Int,
    val imageHeight: Int,
) {
    var height = 0f
    var fittedEnd = 0
    val measuredHeight get() = maxOf(imageHeight, height.roundToInt())

    inline fun layout(
        text: AnnotatedString,
        style: TextStyle,
        density: Density,
        availableHeight: Float,
        shape: (AnnotatedString, TextStyle, Constraints) -> TextLayoutResult,
        place: (Int, Int, Int, Float, TextLayoutResult, Int) -> Unit,
    ) {
        if (width <= 0) return
        if (imageWidth >= width) height = imageHeight.toFloat()
        var offset = 0
        var paragraph = 0
        while (offset < text.length) {
            val beside = height < imageHeight && imageWidth > 0
            val limits = Constraints(maxWidth = if (beside) width - imageWidth else width)
            val suffix = when {
                offset == 0 -> text
                source.starts.binarySearch(offset) >= 0 -> text.subSequence(offset, text.length)
                else -> text.subSequence(offset, text.length).withoutFirstLineIndent()
            }
            val font = suffix.spanStyles.firstOrNull { it.item.fontFamily != null }?.item?.fontFamily
            val regionStyle = if (font == null) style else style.copy(fontFamily = font)
            val result = shape(suffix, regionStyle, limits)
            var consumed = 0
            for (i in 0 until result.lineCount) {
                if (beside && height >= imageHeight) break
                val start = offset + result.getLineStart(i)
                val end = offset + result.getLineEnd(i, visibleEnd = true)
                consumed = result.getLineEnd(i)
                if (end <= start) continue
                while (paragraph < source.starts.lastIndex && start >= source.starts[paragraph + 1]) paragraph++
                val previous = if (i == 0) 0f else result.getLineBottom(i - 1)
                val bottom = height + (result.getLineBottom(i) - previous)
                if (bottom > availableHeight) return
                place(start, end, paragraph, height, result, i)
                fittedEnd = end
                height = bottom + source.gapAfter(paragraph, end, density)
            }
            if (!beside || consumed == 0) return
            offset += consumed
        }
    }
}

internal suspend fun measureFloatWrap(
    block: WrappingContentBlock,
    textMeasurer: TextMeasurer,
    style: TextStyle,
    density: Density,
    width: Int,
    maxImageHeight: Float,
    imageSizeMultiplier: Float,
    hideImages: Boolean,
    availableHeight: Float = Float.POSITIVE_INFINITY,
): FloatWrapFlow {
    val size = if (hideImages) 0f to 0f else computeImageRenderSizePx(
        block.floatedImage, density, width.toFloat(), imageSizeMultiplier, maxImageHeight,
    )
    val source = FloatWrapText(block.paragraphsToWrap)
    val flow = FloatWrapFlow(source, width, size.first.roundToInt(), size.second.roundToInt())
    flow.layout(
        source.text.withoutForegroundColorSpans(), style, density, availableHeight,
        shape = { text, regionStyle, limits ->
            textMeasurer.layoutText { textMeasurer.measure(text, style = regionStyle, constraints = limits) }
        },
        place = { _, _, _, _, _, _ -> coroutineContext.ensureActive() },
    )
    return flow
}

internal fun FloatWrapFlow.split(
    block: WrappingContentBlock,
): Pair<WrappingContentBlock, List<ContentBlock>>? {
    if (fittedEnd == 0) {
        // A picture can fill a whole page. Leave the text for the next page.
        if (imageHeight <= 0 || source.text.isBlank()) return null
        return block.copy(paragraphsToWrap = emptyList()) to source.paragraphs
    }
    val before = mutableListOf<ParagraphBlock>()
    val after = mutableListOf<ParagraphBlock>()
    for ((index, paragraph) in source.paragraphs.withIndex()) {
        val text = paragraph.content
        val boundary = fittedEnd - source.starts[index]
        val cut = if (boundary in 1 until text.length) {
            adjustPaginationSplitForRubies(paragraph.rubies, boundary) ?: 0
        } else boundary
        when {
            cut >= text.length -> before += paragraph
            cut <= 0 -> after += paragraph
            else -> {
                before += paragraph.copy(
                    content = text.subSequence(0, cut),
                    endCharOffsetInSource = paragraph.startCharOffsetInSource + cut,
                    rubies = sliceRubyAnnotations(paragraph.rubies, 0, cut),
                )
                var next = cut
                while (next < text.length && text[next].isWhitespace()) next++
                if (next < text.length) after += paragraph.copy(
                    content = text.subSequence(next, text.length).withoutFirstLineIndent(),
                    startCharOffsetInSource = paragraph.startCharOffsetInSource + next,
                    rubies = sliceRubyAnnotations(paragraph.rubies, next, text.length),
                )
            }
        }
    }
    if (before.isEmpty() || after.isEmpty()) return null
    val style = after.first().style
    after[0] = after.first().copy(style = style.copy(margin = style.margin.copy(top = 0.dp)))
    return block.copy(paragraphsToWrap = before) to after
}
