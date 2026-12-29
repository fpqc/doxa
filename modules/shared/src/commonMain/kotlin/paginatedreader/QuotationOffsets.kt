package io.github.fpqc.doxa.paginatedreader

import io.github.fpqc.doxa.shared.ReaderLocator

/**
 * The durable coordinate system is the generation-37 parse. Both sides use
 * UTF-16. Compare actual source characters, never guesses based on punctuation.
 * Keep only block boundaries and generated runs after the two parses.
 */
class QuotationOffsets private constructor(private val from: Layout, private val to: Layout) {
    fun reversed() = QuotationOffsets(to, from)

    private data class Piece(
        val index: Int, val path: String?, val elementStart: Int, val chapterStart: Int,
        val source: Int, val length: Int, val marks: List<IntRange>,
    ) {
        val limit = source + length - marks.sumOf { it.last + 1 - it.first }

        fun sourceAt(local: Int): Int? {
            if (local !in 0..length) return null
            return source + local - marks.sumOf { (local.coerceAtMost(it.last + 1) - it.first).coerceAtLeast(0) }
        }

        fun displayed(point: Int, end: Boolean): Int {
            var local = point - source
            for (mark in marks) {
                if (local < mark.first || (end && local == mark.first)) break
                local += mark.last + 1 - mark.first
            }
            return local
        }
    }

    private class Layout(val pieces: List<Piece>, val generated: List<Pair<Int, String>>) {
        // The anchor resolver checks the selected words too. Retain only generated
        // fragments, and never remove a mark based on its punctuation alone.
        fun rewrite(text: String, start: Int, end: Int, remove: Boolean): String? {
            if (remove && text.length != end - start) return null
            val result = StringBuilder(text)
            val runs = if (remove) generated.asReversed() else generated
            for ((offset, mark) in runs) {
                val left = maxOf(start, offset)
                val right = minOf(end, offset + mark.length)
                if (right <= left) continue
                val local = left - start
                val part = mark.substring(left - offset, right - offset)
                if (local > result.length) return null
                if (remove) {
                    if (!result.startsWith(part, local)) return null
                    result.deleteRange(local, local + part.length)
                } else result.insert(local, part)
            }
            if (!remove && result.length != end - start) return null
            return result.toString()
        }

        val byPath = pieces.groupBy { it.path }
        val byIndex = pieces.associateBy { it.index }
    }

    private data class Point(val piece: Piece, val local: Int)

    private fun translate(piece: Piece, local: Int, end: Boolean): Point? {
        val source = piece.sourceAt(local) ?: return null
        val targets = to.byPath[piece.path] ?: return null
        val valid = targets.filter { source in it.source..it.limit }
        val dest = (if (end) valid.firstOrNull() else valid.lastOrNull()) ?: return null
        if (piece.source == dest.source && piece.marks == dest.marks && local <= dest.length) {
            return Point(dest, local)
        }
        return Point(dest, dest.displayed(source, end))
    }

    fun position(value: ReaderNavigationTarget): ReaderNavigationTarget? {
        val piece = from.byIndex[value.blockIndex] ?: return null
        val point = translate(piece, value.charOffset - piece.elementStart, false) ?: return null
        return value.copy(blockIndex = point.piece.index, charOffset = point.piece.elementStart + point.local)
    }

    private fun chapter(offset: Int, end: Boolean): Point? {
        val piece = from.pieces.firstOrNull { offset in it.chapterStart..(it.chapterStart + it.length) } ?: return null
        return translate(piece, offset - piece.chapterStart, end)
    }

    // A WebView text-node CFI has no matching semantic path. Leave it alone.
    private fun cfi(raw: String): String? {
        val parts = raw.split('|')
        val result = mutableListOf<String>()
        for ((i, part) in parts.withIndex()) {
            val path = part.substringBeforeLast(':', "")
            val offset = part.substringAfterLast(':').toIntOrNull()
            if (offset == null || path.isEmpty()) {
                result += part
                continue
            }
            val pieces = from.byPath[path] ?: return null
            val end = i > 0 && i == parts.lastIndex
            val candidates = pieces.filter { offset in it.elementStart..(it.elementStart + it.length) }
            val old = (if (end) candidates.firstOrNull() else candidates.lastOrNull()) ?: return null
            val point = translate(old, offset - old.elementStart, end) ?: return null
            result += "$path:${point.piece.elementStart + point.local}"
        }
        return result.joinToString("|")
    }

    fun annotation(locator: ReaderLocator): ReaderLocator? {
        val path = locator.cfi?.let { cfi(it) ?: return null }
        val start = locator.startOffset?.let { chapter(it, false) ?: return null }
        val finish = locator.endOffset?.let { chapter(it, true) ?: return null }
        val first = start?.let { it.piece.chapterStart + it.local }
        val last = finish?.let { it.piece.chapterStart + it.local }
        if (first != null && last != null && first > last) return null
        val text = locator.textQuote?.let { quote ->
            if (first == null || last == null) return@let quote
            val source = from.rewrite(quote, requireNotNull(locator.startOffset),
                requireNotNull(locator.endOffset), remove = true) ?: return@let quote
            // Keep an explicitly selected outer mark as a match hint when the
            // older representation cannot express that boundary.
            if (source.isEmpty() || from.generated.any { (offset, mark) ->
                    requireNotNull(locator.startOffset) in offset until offset + mark.length ||
                        requireNotNull(locator.endOffset) in (offset + 1)..(offset + mark.length)
                }) return@let quote
            to.rewrite(source, first, last, remove = false) ?: quote
        }
        val index = locator.blockIndex
        val char = locator.charOffset
        val point = if (start == null && index != null && char != null) {
            position(ReaderNavigationTarget(locator.chapterIndex ?: 0, index, char)) ?: return null
        } else null
        return locator.copy(
            textQuote = text, cfi = path, startOffset = first, endOffset = last,
            blockIndex = if (index == null) null else start?.piece?.index ?: point?.blockIndex ?: index,
            charOffset = if (char == null) null else first ?: point?.charOffset ?: char
        )
    }

    companion object {
        private fun layout(blocks: List<SemanticBlock>, text: StringBuilder): Layout {
            var absolute = 0
            val generated = mutableListOf<Pair<Int, String>>()
            val pieces = blocks.flatMap { it.flattenToTextBlocks() }.map { block ->
                val marks = block.spans.filter { it.tag == "::before" || it.tag == "::after" }
                    .map { it.start until it.end }.filterNot { it.isEmpty() }.sortedBy { it.first }
                val piece = Piece(block.blockIndex, block.cfi, block.startCharOffsetInSource,
                    absolute, text.length, block.text.length, marks)
                var cursor = 0
                for (mark in marks) {
                    require(mark.first >= cursor && mark.last < block.text.length)
                    generated += (absolute + mark.first) to block.text.substring(mark)
                    text.append(block.text, cursor, mark.first)
                    cursor = mark.last + 1
                }
                text.append(block.text, cursor, block.text.length)
                absolute += block.text.length + 1 // EpubChapterTextIndex separator
                piece
            }
            return Layout(pieces, generated)
        }

        fun between(old: List<SemanticBlock>, current: List<SemanticBlock>): QuotationOffsets? {
            val a = StringBuilder()
            val b = StringBuilder()
            val from = layout(old, a)
            val to = layout(current, b)
            if (a.length != b.length || a.indices.any { a[it] != b[it] }) return null
            return QuotationOffsets(from, to)
        }
    }
}
