package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.positionInWindow

/** Snapshot only immutable text and local line bounds. LayoutCoordinates
 * can detach when a suspended source lookup resumes. */
internal data class NativeSpeechLine(
    val sourceIndex: Int, val block: TextContentBlock, val start: Int, val end: Int, val top: Float,
    val bottom: Float = top
) {
    init { require(start >= 0 && start < end && end <= block.content.length) }

    fun intersects(source: String?, offset: Int, length: Int): Boolean {
        val base = block.startCharOffsetInSource
        return source != null && source == block.cfi && length > 0 &&
            offset < base + end && offset.toLong() + length > base + start
    }
}

internal fun nativeSpeechLinesInViewport(
    viewport: Rect,
    layouts: ReactiveBlockMap
): List<NativeSpeechLine> = buildList {
    for ((chapter, layout, coords, block) in attachedSelectionBlocks(layouts)) {
        val origin = coords.positionInWindow()
        if (origin.y >= viewport.bottom || origin.y + coords.size.height <= viewport.top ||
            origin.x >= viewport.right || origin.x + coords.size.width <= viewport.left) continue
        if (layout.layoutInput.text.text != block.content.text) continue
        for (line in layout.getLineForVerticalPosition((viewport.top - origin.y).coerceAtLeast(0f)) until layout.lineCount) {
            val top = origin.y + layout.getLineTop(line)
            if (top >= viewport.bottom) break
            if (origin.y + layout.getLineBottom(line) <= viewport.top) continue
            val start = layout.getLineStart(line)
            val end = layout.getLineEnd(line, visibleEnd = true)
            if (start < end) add(NativeSpeechLine(chapter, block, start, end, top, origin.y + layout.getLineBottom(line)))
        }
    }
}.sortedBy { it.top }

internal fun NativeSpeechLine.lineStart() = Locator(sourceIndex, block.blockIndex, block.startCharOffsetInSource + start)

internal fun List<NativeSpeechLine>.fullyVisible(viewport: Rect) = filter {
    it.top >= viewport.top && it.bottom <= viewport.bottom &&
        it.block.content.text.substring(it.start, it.end).isNotBlank()
}

internal fun NativeSpeechLine.containsWord(at: Locator) =
    sourceIndex == at.chapterIndex && block.blockIndex == at.blockIndex &&
        at.charOffset - block.startCharOffsetInSource in start until end

/** Count each newly exposed line once across overlapping LazyColumn windows. */
internal class RsvpLineStep(lines: List<NativeSpeechLine>, word: Locator?, private val direction: Int) {
    private var remaining = lines.size.coerceAtLeast(1)
    private var edge = lines.firstOrNull { word != null && it.containsWord(word) }?.lineStart()
        ?: lines.firstOrNull()?.lineStart()
    var last: Locator? = null
        private set

    fun visit(lines: List<NativeSpeechLine>): Locator? {
        for (line in if (direction > 0) lines else lines.asReversed()) {
            val at = line.lineStart()
            val previous = edge
            if (previous != null && compareValuesBy(at, previous,
                    Locator::chapterIndex, Locator::blockIndex, Locator::charOffset).compareTo(0) != direction) continue
            last = at
            edge = at
            if (--remaining == 0) return at
        }
        return null
    }
}

/** Clamp the baseline area to the live gap, including after a player resize. */
internal fun NativeSpeechLine.followDelta(viewport: Rect, bandBottom: Float, playerTop: Float): Float {
    val half = (bottom - top) / 2f
    val min = maxOf(viewport.top, bandBottom) + half
    val max = minOf(viewport.bottom, playerTop) - half
    val aim = viewport.top + viewport.height * (2f / 3f)
    val center = if (max >= min) aim.coerceIn(min, max) else (min + max) / 2f
    return (top + half) - center
}
