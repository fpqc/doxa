package com.aryan.reader.epubreader

import com.aryan.reader.epub.SourcePoint
import com.aryan.reader.paginatedreader.Locator
import com.aryan.reader.paginatedreader.data.IndexedSource
import com.aryan.reader.paginatedreader.data.locate
import com.aryan.reader.paginatedreader.data.point
import com.aryan.reader.shared.ReaderLocator

/** Only use the nested locator for the durable address. The outer CFI is
 * also used for annotation identity and is independent of the current view. */
private const val SOURCE = "doxa-source-v1:"
internal val ReaderLocator.sourceAddress get() = cfi?.startsWith(SOURCE) == true

internal fun IndexedSource.storeAnnotation(live: ReaderLocator, bookmark: Boolean): ReaderLocator? {
    val index = logical.sourceIndex
    if (live.chapterIndex != index) return null
    val address = live.copy(blockIndex = null, charOffset = null, pageIndex = null)
    if (bookmark) {
        val at = point(Locator(index, live.blockIndex ?: return null, live.charOffset ?: return null)) ?: return null
        return address.copy(cfi = SOURCE + "point", startOffset = at.offset, endOffset = null)
    }
    val start = live.startOffset ?: return null
    val end = live.endOffset ?: return null
    if (start < 0 || end > visible.text.length || start >= end) return null
    val first = visible.runs.firstNotNullOfOrNull { it.source(start, end) }?.first ?: return null
    val last = visible.runs.asReversed().firstNotNullOfOrNull { it.source(start, end) }?.last ?: return null
    // A selection may include generated quotes just outside the authored interval.
    val left = visible.runs.firstNotNullOfOrNull { it.displayed(first, first + 1) }?.first ?: return null
    val right = visible.runs.asReversed().firstNotNullOfOrNull { it.displayed(last, last + 1) }?.last ?: return null
    return address.copy(cfi = SOURCE + "range:${left - start}:${end - right - 1}",
        startOffset = first, endOffset = last + 1)
}

internal fun IndexedSource.showAnnotation(stored: ReaderLocator, original: String): ReaderLocator? {
    val index = logical.sourceIndex
    if (stored.chapterIndex != index) return null
    val start = stored.startOffset ?: return null
    if (start !in 0..logical.text.length) return null
    if (stored.cfi == SOURCE + "point") {
        val target = locate(SourcePoint(index, start)) ?: return null
        return stored.copy(cfi = "android-locator:$index:${target.blockIndex}:${target.charOffset}",
            startOffset = null, blockIndex = target.blockIndex, charOffset = target.charOffset)
    }
    val end = stored.endOffset ?: return null
    if (end <= start || end > logical.text.length) return null
    val biases = stored.cfi?.takeIf { it.startsWith(SOURCE + "range:") }?.split(':') ?: return null
    val prefix = biases.getOrNull(2)?.toIntOrNull() ?: return null
    val suffix = biases.getOrNull(3)?.toIntOrNull() ?: return null
    // Both endpoints must still be visible. Never quote-match a hidden duplicate.
    val first = visible.runs.firstNotNullOfOrNull { it.displayed(start, start + 1) }?.first ?: return null
    val last = visible.runs.asReversed().firstNotNullOfOrNull { it.displayed(end - 1, end) }?.last ?: return null
    val block = visible.blocks.firstOrNull { first in it.start until it.end } ?: return null
    val left = (first - prefix).takeIf { it in block.start..first && visible.runs.none { run ->
        run.source(it, first) != null } } ?: first
    val right = (last + 1 + suffix).takeIf { it in (last + 1)..visible.text.length &&
        visible.runs.none { run -> run.source(last + 1, it) != null } } ?: (last + 1)
    if (left >= right) return null
    return stored.copy(cfi = original, startOffset = left, endOffset = right,
        textQuote = visible.text.substring(left, right), blockIndex = block.index,
        charOffset = block.origin + left - block.start)
}
