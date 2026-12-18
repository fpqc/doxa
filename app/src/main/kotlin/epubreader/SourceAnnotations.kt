package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.data.IndexedSource
import io.github.fpqc.doxa.paginatedreader.data.locate
import io.github.fpqc.doxa.paginatedreader.data.point
import io.github.fpqc.doxa.shared.ReaderLocator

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
    val first = visible.runs.firstNotNullOfOrNull { it.source(start, end) }?.first ?: run {
        // Generated-only selections have zero authored extent. Identify the
        // generating position, then validate the glyphs on each projection.
        val generator = visible.runs.firstOrNull { start in it.start until it.end && it.from == it.until }
            ?: return null
        val siblings = visible.runs.filter { it.from == generator.from && it.until == it.from }
        return address.copy(cfi = SOURCE + "glyph:${siblings.indexOf(generator)}:${start - generator.start}",
            startOffset = generator.from, endOffset = generator.from, textQuote = visible.text.substring(start, end))
    }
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
    if (stored.cfi?.startsWith(SOURCE + "glyph:") == true) {
        val parts = requireNotNull(stored.cfi).split(':')
        val ordinal = parts.getOrNull(2)?.toIntOrNull() ?: return null
        val delta = parts.getOrNull(3)?.toIntOrNull() ?: return null
        val glyph = stored.textQuote?.takeIf { it.isNotEmpty() } ?: return null
        val run = visible.runs.filter { it.from == start && it.until == start }.getOrNull(ordinal) ?: return null
        if (delta !in 0 until run.end - run.start) return null
        val at = run.start + delta
        val stop = at + glyph.length
        if (!visible.text.startsWith(glyph, at) || visible.runs.any { it.source(at, stop) != null }) return null
        val owner = visible.blocks.firstOrNull { at in it.start until it.end } ?: return null
        return stored.copy(cfi = original, startOffset = at, endOffset = stop,
            blockIndex = owner.index, charOffset = owner.origin + at - owner.start)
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
