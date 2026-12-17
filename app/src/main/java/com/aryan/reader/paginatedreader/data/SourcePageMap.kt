package com.aryan.reader.paginatedreader.data

import com.aryan.reader.paginatedreader.Page
import com.aryan.reader.paginatedreader.flattenTextContentBlocksForNavigation
import kotlinx.serialization.Serializable

@Serializable
internal data class PageSentence(
    val sentenceId: Long,
    val sourceStart: Int, val sourceEnd: Int, val visibleStart: Int, val visibleEnd: Int
) {
    // A logical chunk currently holds one sentence. Playback grouping is transient.
    val chunkId: Long get() = sentenceId
}

@Serializable
internal data class SourcePageMap(val pages: List<List<PageSentence>>)

/** Page breaks clip visible intervals only. The minimal logical chunk is one sentence
 * until playback chooses how many to synthesize together. Keep illustration pages. */
internal fun projectSourcePages(source: IndexedSource, pages: List<Page>): SourcePageMap? {
    val view = source.visible
    val blocks = view.blocks.associateBy { it.index }
    if (blocks.size != view.blocks.size) return null
    val sentences = source.logical.sentences
    val result = mutableListOf<List<PageSentence>>()
    var cursor = 0
    var runIndex = 0
    var sentenceIndex = 0
    fun blankUntil(end: Int): Boolean {
        if (end !in cursor..view.text.length) return false
        while (cursor < end) if (!view.text[cursor++].isWhitespace()) return false
        return true
    }
    for (page in pages) {
        val spans = mutableListOf<PageSentence>()
        for (part in flattenTextContentBlocksForNavigation(page.content)) {
            val text = part.content.text
            if (text.isEmpty()) continue
            val block = blocks[part.blockIndex] ?: return null
            val start = block.start + (part.startCharOffsetInSource - block.origin)
            val end = start + text.length
            if (start < block.start || end > block.end || !blankUntil(start) ||
                !view.text.startsWith(text, start)) return null
            cursor = end
            while (runIndex < view.runs.size && view.runs[runIndex].end <= start) runIndex++
            var i = runIndex
            while (i < view.runs.size && view.runs[i].start < end) {
                val run = view.runs[i++]
                // Generated quotes have a zero-width source anchor. Associate them
                // with the containing sentence without inventing an authored offset.
                if (run.from == run.until) {
                    val hit = sentences.binarySearchBy(run.from) { it.range.start.offset }
                    val owner = sentences.getOrNull(if (hit >= 0) hit else -hit - 2)
                    if (owner != null && run.from <= owner.range.endExclusive) {
                        spans += PageSentence(owner.id, run.from, run.from,
                            maxOf(start, run.start), minOf(end, run.end))
                    }
                    continue
                }
                val range = run.source(start, end) ?: continue
                while (sentenceIndex < sentences.size &&
                    sentences[sentenceIndex].range.endExclusive <= range.first) sentenceIndex++
                var j = sentenceIndex
                while (j < sentences.size && sentences[j].range.start.offset <= range.last) {
                    val sentence = sentences[j++]
                    val left = maxOf(range.first, sentence.range.start.offset)
                    val right = minOf(range.last + 1, sentence.range.endExclusive)
                    val displayed = run.displayed(left, right) ?: continue
                    spans += PageSentence(sentence.id, left, right,
                        maxOf(start, displayed.first), minOf(end, displayed.last + 1))
                }
            }
        }
        result += spans
    }
    return if (blankUntil(view.text.length)) SourcePageMap(result) else null
}
