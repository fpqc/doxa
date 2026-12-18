package io.github.fpqc.doxa.paginatedreader.data

import io.github.fpqc.doxa.paginatedreader.ContentBlock
import io.github.fpqc.doxa.paginatedreader.FlexContainerBlock
import io.github.fpqc.doxa.paginatedreader.ImageBlock
import io.github.fpqc.doxa.paginatedreader.MathBlock
import io.github.fpqc.doxa.paginatedreader.TableBlock
import io.github.fpqc.doxa.paginatedreader.WrappingContentBlock
import io.github.fpqc.doxa.paginatedreader.Page
import io.github.fpqc.doxa.paginatedreader.flattenTextContentBlocksForNavigation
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
internal data class SourcePageMap(
    val pages: List<List<PageSentence>>,
    val objectPages: Map<Int, Int>,
    val cfis: Map<Int, String>
)

private fun ContentBlock.visitObjects(visit: (Int) -> Unit) {
    when (this) {
        is ImageBlock, is MathBlock -> visit(blockIndex)
        is WrappingContentBlock -> visit(floatedImage.blockIndex)
        is FlexContainerBlock -> children.forEach { it.visitObjects(visit) }
        is TableBlock -> rows.forEach { row -> row.forEach { cell ->
            cell.content.forEach { it.visitObjects(visit) }
        } }
        else -> Unit
    }
}

/** Page breaks clip visible intervals only. The minimal logical chunk is one sentence
 * until playback chooses how many to synthesize together. Keep illustration pages. */
internal fun projectSourcePages(source: IndexedSource, pages: List<Page>): SourcePageMap? {
    val view = source.visible
    val rendered = RenderedSource(source)
    val blocks = view.blocks.associateBy { it.index }
    if (blocks.size != view.blocks.size) return null
    val sentences = source.logical.sentences
    val result = mutableListOf<List<PageSentence>>()
    val objectPages = mutableMapOf<Int, Int>()
    val cfis = mutableMapOf<Int, String>()
    val remaining = view.objects.toMutableMap()
    var covered = 0
    var cursor = 0
    var runIndex = 0
    var sentenceIndex = 0
    fun blankUntil(end: Int): Boolean {
        if (end !in cursor..view.text.length) return false
        while (cursor < end) if (!view.text[cursor++].isWhitespace()) return false
        return true
    }
    // Every visible non-space character must be claimed once, including
    // generated labels with no authored sentence of their own.
    fun claim(start: Int, end: Int): Boolean {
        if (start < covered || end <= start || end > cursor) return false
        while (covered < start) if (!view.text[covered++].isWhitespace()) return false
        covered = end
        return true
    }
    for ((pageIndex, page) in pages.withIndex()) {
        for (block in page.content) block.visitObjects { index ->
            remaining.remove(index)?.let { objectPages.putIfAbsent(it, pageIndex) }
        }
        val spans = mutableListOf<PageSentence>()
        for (part in flattenTextContentBlocksForNavigation(page.content)) {
            val text = part.content.text
            if (text.isEmpty()) continue
            val block = blocks[part.blockIndex] ?: return null
            part.cfi?.let { cfis[part.blockIndex] = it }
            val start = rendered.start(part) ?: return null
            val end = start + text.length
            if (!blankUntil(start)) return null
            cursor = end
            while (runIndex < view.runs.size && view.runs[runIndex].end <= start) runIndex++
            var i = runIndex
            while (i < view.runs.size && view.runs[i].start < end) {
                val run = view.runs[i++]
                if (run.from == run.until) {
                    val left = maxOf(start, run.start)
                    val right = minOf(end, run.end)
                    if (!claim(left, right)) return null
                    val hit = sentences.binarySearchBy(run.from) { it.range.start.offset }
                    val previous = if (hit >= 0) hit else -hit - 2
                    // Prefixes can precede a caption by whitespace. Bind only
                    // to authored text in this block, never a hidden neighbour.
                    val owner = sentences.getOrNull(previous)?.takeIf { run.from <= it.range.endExclusive }
                        ?: sentences.getOrNull(previous + 1)?.takeIf { next ->
                            view.runs.asSequence().drop(i).takeWhile { it.start < block.end }
                                .any { it.from <= next.range.start.offset && next.range.start.offset < it.until }
                        }
                    if (owner == null) {
                        objectPages.putIfAbsent(run.from, pageIndex)
                    } else {
                        spans += PageSentence(owner.id, run.from, run.from, left, right)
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
                    val first = maxOf(start, displayed.first)
                    val limit = minOf(end, displayed.last + 1)
                    if (!claim(first, limit)) return null
                    spans += PageSentence(sentence.id, left, right, first, limit)
                }
            }
        }
        while (covered < cursor) if (!view.text[covered++].isWhitespace()) return null
        result += spans
    }
    return if (remaining.isEmpty() && blankUntil(view.text.length)) SourcePageMap(result, objectPages, cfis) else null
}
