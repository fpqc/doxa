package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.positionInWindow

/** Snapshot only immutable text and local line bounds. LayoutCoordinates
 * can detach when a suspended source lookup resumes. */
internal data class NativeSpeechLine(
    val sourceIndex: Int, val block: TextContentBlock, val start: Int, val end: Int, val top: Float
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
            if (start < end) add(NativeSpeechLine(chapter, block, start, end, top))
        }
    }
}.sortedBy { it.top }
