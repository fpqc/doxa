package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import io.github.fpqc.doxa.shared.reader.sharedPlaybackFragmentRangeInBlock
import io.github.fpqc.doxa.shared.reader.withPlaybackFragmentBackground

// Page and flex text must layer search, speech and the current word in that order.
internal fun TextContentBlock.pageSpanHighlights(
    search: EpubSearchMark?,
    searchColor: Color,
    speech: SharedPlaybackFragment?,
    speechColor: Color,
) = highlightSearchMatch(this, search, searchColor).withPlaybackFragmentBackground(
    speech, cfi, startCharOffsetInSource, content.length, speechColor,
)

internal fun ParagraphBlock.canPaintSpeechBehindText(): Boolean =
    rubies.isEmpty() && content.spanStyles.none { it.item.background != Color.Unspecified }

internal class ParagraphSpeechPaint(
    val range: IntRange,
    val color: Color,
    val word: () -> IntRange?
)

// Keep the live word read in the draw phase. Changing the word must neither rebuild
// an AnnotatedString nor measure the paragraph again. A split paragraph clips both
// ranges in the same source coordinates as the regular playback spans.
internal fun paragraphSpeechPaint(
    block: ParagraphBlock,
    band: SharedPlaybackFragment,
    color: Color,
    read: (SharedPlaybackFragment) -> SharedPlaybackFragment
): ParagraphSpeechPaint? {
    fun clip(fragment: SharedPlaybackFragment?) = sharedPlaybackFragmentRangeInBlock(
        fragment, block.cfi, block.startCharOffsetInSource, block.content.length
    )
    val range = clip(band) ?: return null
    return ParagraphSpeechPaint(range, color) { clip(read(band).word) }
}

internal fun DrawScope.drawParagraphSpeech(layout: TextLayoutResult, paint: ParagraphSpeechPaint) {
    val start = paint.range.first
    val end = paint.range.last + 1
    if (end > layout.layoutInput.text.length) return
    fun fill(from: Int, until: Int, color: Color) {
        if (from >= until) return
        // A selection across a soft wrap can fill the gap out to the margin.
        // Clip each run to its line so the background stays under the glyphs.
        for (line in layout.getLineForOffset(from)..layout.getLineForOffset(until - 1)) {
            val a = maxOf(from, layout.getLineStart(line))
            val b = minOf(until, layout.getLineEnd(line, visibleEnd = true))
            if (a < b) {
                // A wrap without a space (e.g. CJK) can still select to the container edge.
                clipRect(left = layout.getLineLeft(line), right = layout.getLineRight(line)) {
                    drawPath(layout.getPathForRange(a, b), color)
                }
            }
        }
    }
    val word = paint.word()
    if (word == null) fill(start, end, paint.color)
    else {
        // Background spans replace the underlying fill. Stacking two translucent
        // colors would make the active word too bright.
        fill(start, word.first, paint.color)
        fill(word.first, word.last + 1, SharedPlaybackFragment.wordColor)
        fill(word.last + 1, end, paint.color)
    }
}
