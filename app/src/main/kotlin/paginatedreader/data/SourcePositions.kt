package io.github.fpqc.doxa.paginatedreader.data

import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.Locator

/** Native locators have a block-relative displayed offset, including the
 * parser slice origin. Only the full authored offset survives a mask change. */
internal fun IndexedSource.point(locator: Locator): SourcePoint? {
    if (logical.sourceIndex != locator.chapterIndex) return null
    val block = visible.blocks.firstOrNull { it.index == locator.blockIndex }
        ?: return visible.objects[locator.blockIndex]?.let { SourcePoint(logical.sourceIndex, it) }
    val local = locator.charOffset - block.origin
    if (local !in 0..(block.end - block.start)) return null
    val at = block.start + local
    val end = at == block.end
    val probe = if (end) at - 1 else at
    if (probe < block.start) return null
    val run = visible.runs.firstOrNull { probe in it.start until it.end } ?: return null
    val offset = when {
        end -> run.until
        run.from == run.until -> run.from
        else -> run.source(at, at + 1)?.first ?: return null
    }
    return SourcePoint(logical.sourceIndex, offset)
}

/** Hidden targets stay unresolved unless the caller explicitly requests
 * a reading fallback. An annotation must never move to unrelated words. */
internal fun IndexedSource.locate(point: SourcePoint, nearest: Boolean = false): Locator? {
    if (point.sourceIndex != logical.sourceIndex || point.offset > logical.text.length) return null
    val offset = point.offset
    val index = point.sourceIndex
    visible.objects.entries.firstOrNull { it.value == offset }?.let { return Locator(index, it.key, 0) }
    fun at(position: Int, end: Boolean = false): Locator? {
        val probe = if (end) position - 1 else position
        val block = visible.blocks.firstOrNull { probe in it.start until it.end } ?: return null
        return Locator(index, block.index, block.origin + position - block.start)
    }
    val exact = visible.runs.firstOrNull { offset in it.from until it.until }
    if (exact != null) return exact.displayed(offset, offset + 1)?.let { at(it.first) }
    val previous = visible.runs.lastOrNull { it.until <= offset }
    if (offset == logical.text.length && previous?.until == offset) return at(previous.end, true)
    if (!nearest) return null
    val next = visible.runs.firstOrNull { it.from >= offset && it.until > it.from }
    val image = visible.objects.entries.filter { it.value > offset }.minByOrNull { it.value }
    if (image != null && (next == null || image.value < next.from)) return Locator(index, image.key, 0)
    if (next != null) return at(next.start)
    return previous?.let { at(it.end, true) } ?: visible.objects.maxByOrNull { it.value }?.let { Locator(index, it.key, 0) }
}
