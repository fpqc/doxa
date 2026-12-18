package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

/** A single occurrence, clipped to each laid-out fragment of its source block. */
data class EpubSearchMark(val start: Locator, val length: Int) {
    fun inChapter(chapter: Int?) = takeIf { start.chapterIndex == chapter }

    fun range(block: Int, offset: Int, size: Int): IntRange? {
        if (block != start.blockIndex) return null
        val left = maxOf(start.charOffset - offset, 0)
        val right = minOf(start.charOffset - offset + length, size)
        return if (left < right) left until right else null
    }

    fun range(block: TextContentBlock) =
        range(block.blockIndex, block.startCharOffsetInSource, block.content.length)
}

internal fun highlightSearchMatch(
    block: TextContentBlock, mark: EpubSearchMark?, color: Color,
): AnnotatedString {
    val range = mark?.range(block) ?: return block.content
    return buildAnnotatedString {
        append(block.content)
        addStyle(SpanStyle(background = color), range.first, range.last + 1)
    }
}
