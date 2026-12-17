package com.aryan.reader.epub.stream

import com.aryan.reader.epub.SourcePoint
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
        fun build(sourceIndex: Int, language: String, fullBlocks: Sequence<String>): SourceText {
            require(sourceIndex >= 0)
            val text = StringBuilder()
            val blocks = mutableListOf<SourceRange>()
            val sentences = mutableListOf<SourceSentence>()
            val iterator = BreakIterator.getSentenceInstance(Locale.forLanguageTag(language))
            for (block in fullBlocks) {
                if (blocks.isNotEmpty()) text.append('\n')
                val base = text.length
                text.append(block)
                val index = blocks.size
                blocks += SourceRange(SourcePoint(sourceIndex, base), text.length)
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
            return SourceText(sourceIndex, text.toString(), blocks, sentences)
        }
    }
}
