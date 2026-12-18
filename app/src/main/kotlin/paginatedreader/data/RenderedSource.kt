package io.github.fpqc.doxa.paginatedreader.data

import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.epub.stream.SourceRange
import io.github.fpqc.doxa.paginatedreader.TextContentBlock

/** The same text block can be a whole vertical item or just a page continuation.
 * Compose line bounds are local to that fragment. Parser offsets include the
 * origin of the 32k slice. Never count a hidden gap as part of a visible line. */
internal class RenderedSource(source: IndexedSource) {
    private val index = source.logical.sourceIndex
    private val view = source.visible
    private val blocks = view.blocks.associateBy { it.index }

    fun start(part: TextContentBlock): Int? {
        val block = blocks[part.blockIndex] ?: return null
        val relative = part.startCharOffsetInSource - block.origin
        val text = part.content.text
        if (relative !in 0..(block.end - block.start - text.length)) return null
        return (block.start + relative).takeIf { view.text.startsWith(text, it) }
    }

    fun ranges(part: TextContentBlock, from: Int = 0, until: Int = part.content.length): List<SourceRange>? {
        if (from !in 0..until || until > part.content.length) return null
        val base = start(part) ?: return null
        val left = base + from
        val right = base + until
        if (left == right) return emptyList()
        return buildList {
            for (run in view.runs) {
                if (run.end <= left) continue
                if (run.start >= right) break
                if (run.from == run.until) {
                    // Generated punctuation is anchored, but consumes no authored text.
                    add(SourceRange(SourcePoint(index, run.from), run.from))
                } else {
                    val slice = run.source(left, right) ?: continue
                    add(SourceRange(SourcePoint(index, slice.first), slice.last + 1))
                }
            }
        }
    }

    /** Return all matching local intervals. One authored character may expand to several glyphs. */
    fun displayed(part: TextContentBlock, range: SourceRange): List<IntRange>? {
        if (range.start.sourceIndex != index) return null
        val base = start(part) ?: return null
        val end = base + part.content.length
        return buildList {
            for (run in view.runs) {
                if (run.end <= base) continue
                if (run.start >= end) break
                val span = run.displayed(range.start.offset, range.endExclusive) ?: continue
                add((maxOf(base, span.first) - base) until (minOf(end, span.last + 1) - base))
            }
        }
    }
}
