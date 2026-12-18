package io.github.fpqc.doxa.epub.stream

import io.github.fpqc.doxa.epub.SourcePoint
import java.util.BitSet

/** A projection never removes or renumbers source ranges. */
internal class SourceVisibility private constructor(private val hidden: BitSet) {
    fun shown(block: Int) = !hidden[block]

    /** Keep a currently spoken sentence if still visible. If it disappears,
     * advance from its original point. Never rewind for newly uncovered text. */
    fun atOrAfter(source: SourceText, point: SourcePoint): SourceSentence? {
        val sentences = source.sentences
        val found = sentences.binarySearchBy(point) { it.range.start }
        var i = if (found >= 0) found else -found - 1
        if (found < 0 && i > 0 && point.sourceIndex == source.sourceIndex &&
            sentences[i - 1].range.endExclusive > point.offset) i--
        while (i < sentences.size) {
            val sentence = sentences[i++]
            if (shown(sentence.block)) return sentence
        }
        return null
    }

    companion object {
        val all = SourceVisibility(BitSet())
        fun hiding(indices: Sequence<Int>) = SourceVisibility(BitSet().apply {
            for (index in indices) set(index)
        })
    }
}

/** One instance per immutable source and ordered condition list. The caller
 * supplies evaluated outcomes, never dimensions. Only keep the live mask. */
internal class SourceVisibilityCache {
    private var signature: List<Boolean>? = null
    private var current = SourceVisibility.all

    fun resolve(outcomes: List<Boolean>, evaluate: () -> SourceVisibility): SourceVisibility {
        if (signature != outcomes) {
            current = evaluate()
            signature = outcomes.toList()
        }
        return current
    }
}
