package io.github.fpqc.doxa.epub.stream

import io.github.fpqc.doxa.epub.SourcePoint
import java.text.BreakIterator
import java.util.Locale

/** All offsets are UTF-16, including text behind publisher conditions. One newline
 * separates adjacent blocks. A book orders these ranges by source, then offset. */
internal data class SourceRange(val start: SourcePoint, val endExclusive: Int) {
    init { require(endExclusive >= start.offset) }
}

internal data class SourceSentence(val range: SourceRange, val block: Int) {
    val id get() = range.start.ordinal
}

internal class SourceText private constructor(
    val sourceIndex: Int,
    val text: String,
    val blocks: List<SourceRange>,
    val sentences: List<SourceSentence>,
) {
    fun point(block: Int, offset: Int): SourcePoint {
        val range = blocks[block]
        require(offset in 0..(range.endExclusive - range.start.offset))
        return SourcePoint(sourceIndex, range.start.offset + offset)
    }

    fun read(range: SourceRange): String {
        require(range.start.sourceIndex == sourceIndex)
        return text.substring(range.start.offset, range.endExclusive)
    }

    companion object {
        /** Restore stored sentence boundaries without running the language splitter on reflow. */
        fun restore(index: Int, text: String, ends: IntArray, triples: IntArray): SourceText {
            require(ends.lastOrNull() == text.length && triples.size % 3 == 0)
            val blocks = ends.mapIndexed { i, end ->
                val start = if (i == 0) 0 else ends[i - 1] + 1
                require(end == text.length || text.getOrNull(end) == '\n')
                SourceRange(SourcePoint(index, start), end)
            }
            var previous = 0
            val sentences = List(triples.size / 3) { i ->
                val block = triples[3 * i]
                val start = triples[3 * i + 1]
                val end = triples[3 * i + 2]
                require(start >= previous && start < end && start >= blocks[block].start.offset &&
                    end <= blocks[block].endExclusive)
                previous = end
                SourceSentence(SourceRange(SourcePoint(index, start), end), block)
            }
            return SourceText(index, text, blocks, sentences)
        }

        fun build(sourceIndex: Int, language: String, fullBlocks: Sequence<String>): SourceText {
            require(sourceIndex >= 0)
            val text = StringBuilder()
            val blocks = mutableListOf<SourceRange>()
            for (block in fullBlocks) {
                if (blocks.isNotEmpty()) text.append('\n')
                val base = text.length
                text.append(block)
                blocks += SourceRange(SourcePoint(sourceIndex, base), text.length)
            }
            val full = text.toString()
            return SourceText(sourceIndex, full, blocks, split(full, blocks, blocks.indices, language))
        }

        /** Partition only completed blocks. Workers share the original string and
         * return absolute points, so ordered collection needs no offset repair. */
        suspend fun index(
            sourceIndex: Int,
            language: String,
            full: String,
            budget: Int,
            collect: suspend (List<IntRange>, (IntRange) -> List<SourceSentence>) -> List<SourceSentence>,
        ): SourceText {
            require(budget > 0)
            val blocks = mutableListOf<SourceRange>()
            val partitions = mutableListOf<IntRange>()
            var first = 0
            var base = 0
            while (true) {
                val next = full.indexOf('\n', base)
                val end = if (next < 0) full.length else next
                if (first < blocks.size && end - blocks[first].start.offset > budget) {
                    partitions += first until blocks.size
                    first = blocks.size
                }
                blocks += SourceRange(SourcePoint(sourceIndex, base), end)
                if (next < 0) break
                base = next + 1
            }
            partitions += first until blocks.size
            val sentences = collect(partitions) { split(full, blocks, it, language) }
            return SourceText(sourceIndex, full, blocks, sentences)
        }

        private fun split(
            full: String, blocks: List<SourceRange>, indices: IntRange, language: String
        ): List<SourceSentence> {
            val sentences = mutableListOf<SourceSentence>()
            val iterator = BreakIterator.getSentenceInstance(Locale.forLanguageTag(language))
            for (index in indices) {
                val span = blocks[index]
                val base = span.start.offset
                val sourceIndex = span.start.sourceIndex
                val block = full.substring(base, span.endExclusive)
                iterator.setText(block)
                var first = iterator.first()
                var end = iterator.next()
                while (end != BreakIterator.DONE) {
                    while (first < end && block[first].isWhitespace()) first++
                    var last = end
                    while (last > first && block[last - 1].isWhitespace()) last--
                    if (first < last) {
                        val range = SourceRange(SourcePoint(sourceIndex, base + first), base + last)
                        sentences += SourceSentence(range, index)
                    }
                    first = end
                    end = iterator.next()
                }
            }
            return sentences
        }
    }
}
