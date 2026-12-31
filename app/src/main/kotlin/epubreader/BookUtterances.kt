package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.maskSpeechNotes
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.epub.SourceToc
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.paginatedreader.SpeechRange
import io.github.fpqc.doxa.paginatedreader.data.IndexedBook
import io.github.fpqc.doxa.paginatedreader.data.IndexedSource
import io.github.fpqc.doxa.paginatedreader.data.SourcePageMap
import io.github.fpqc.doxa.tts.TTS_CHUNK_MAX_LENGTH
import io.github.fpqc.doxa.tts.TTS_SENTENCE_GROUP_TARGET
import io.github.fpqc.doxa.tts.splitLongTtsSentence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val PARAGRAPH_MAX_LENGTH = 4_000

/** Engine units are transient. A page break never flushes a sentence.
 * CFI and displayed offset are retained for the native text highlighter. */
internal class BookUtterances private constructor(val units: List<TtsChunk>) {
    fun atPage(sentence: SpeechRead.Sentence): EpubSpeechStart? {
        return atVisible(sentence.start.sourceIndex, sentence.id, sentence.visibleStart)
    }

    fun atVisible(source: Int, id: Long, visibleStart: Int): EpubSpeechStart? {
        val index = units.indexOfLast {
            it.sentenceId != null && it.sentenceId <= id &&
                (it.sentenceId ushr 32).toInt() == source &&
                it.visibleOffset <= visibleStart
        }
        val unit = units.getOrNull(index) ?: return null
        val delta = visibleStart - unit.visibleOffset
        if (delta !in unit.text.indices) return null
        return start(index, delta)
    }

    fun atPassage(source: Int, cfi: String, offset: Int, whole: Boolean): EpubSpeechStart? {
        val first = units.indexOfFirst { it.sourceIndex == source }
        if (first < 0) return null
        val last = units.indexOfLast { it.sourceIndex == source }
        val local = units.subList(first, last + 1)
        val index = findTtsChunkStartIndex(local, TtsChunk("", cfi, offset)) ?: return null
        val chunk = local.getOrNull(index) ?: return null
        return start(first + index, if (whole) 0 else (offset - chunk.startOffsetInSource).coerceAtLeast(0))
    }

    private fun start(index: Int, delta: Int): EpubSpeechStart? {
        val unit = units[index]
        if (delta == 0) return EpubSpeechStart(units, index)
        if (delta !in unit.text.indices) return null
        val text = unit.text.drop(delta)
        val suffix = unit.copy(text = text, spokenText = text, authored = unit.authored?.suffix(delta),
            visibleOffset = unit.visibleOffset + delta, startOffsetInSource = unit.startOffsetInSource + delta)
        return EpubSpeechStart(units.withInitialChunkOverride(index, suffix), index)
    }

    companion object {
        fun window(source: IndexedSource, map: SourcePageMap, toc: SourceToc, byParagraph: Boolean = false, filterNotes: Boolean = true): BookUtterances {
            val units = mutableListOf<TtsChunk>()
            units.appendSource(source, map, toc, byParagraph, filterNotes)
            if (units.isNotEmpty()) source.mask?.let { units[0] = units[0].copy(masks = setOf(it)) }
            return BookUtterances(units)
        }

        suspend fun assemble(book: IndexedBook, byParagraph: Boolean = false, filterNotes: Boolean = true, current: () -> Boolean): BookUtterances? = withContext(Dispatchers.IO) {
            val result = mutableListOf<TtsChunk>()
            val masks = mutableSetOf<io.github.fpqc.doxa.paginatedreader.SpeechMask>()
            for (index in 0 until book.sourceCount) {
                ensureActive()
                if (!current()) return@withContext null
                val source = book.source(index) ?: return@withContext null
                val map = book.pages(index) ?: return@withContext null
                source.mask?.let(masks::add)
                result.appendSource(source, map, book.toc, byParagraph, filterNotes)
            }
            // Include conditions in currently silent files. A resize can reveal
            // a file between two otherwise unconditional units.
            if (result.isNotEmpty() && masks.isNotEmpty()) result[0] = result[0].copy(masks = masks)
            if (current()) BookUtterances(result) else null
        }
    }
}

private fun MutableList<TtsChunk>.appendSource(
    source: IndexedSource, map: SourcePageMap, toc: SourceToc, byParagraph: Boolean, filterNotes: Boolean
) {
    val view = source.visible
    val speech = if (filterNotes) view.text.maskSpeechNotes(view.speechOmissions) else view.text
    val maxLength = if (byParagraph) PARAGRAPH_MAX_LENGTH else TTS_CHUNK_MAX_LENGTH
    val spans = map.pages.asSequence().flatten().groupBy { it.sentenceId }.values
        .map { it.first().copy(visibleEnd = it.last().visibleEnd, sourceEnd = it.last().sourceEnd) }.iterator()
    var next = if (spans.hasNext()) spans.next() else null
    for (block in view.blocks) {
        var start = -1
        var end = -1
        var id = -1L
        var section: io.github.fpqc.doxa.epub.TocSection? = null
        fun flush() {
            if (start < 0) return
            val text = speech.substring(start, end)
            var pos = 0
            for (part in splitLongTtsSentence(text, maxLength)) {
                val at = text.indexOf(part, pos)
                check(at >= pos)
                val offset = start + at
                add(TtsChunk(part, map.cfis[block.index].orEmpty(), block.origin + offset - block.start,
                    sentenceId = id, visibleOffset = offset, sectionTitle = section?.title,
                    authored = SpeechRange.clip(view.runs, offset, offset + part.length)))
                pos = at + part.length
            }
            start = -1
        }
        while (true) {
            val span = next ?: break
            if (span.visibleStart >= block.end) break
            val limit = minOf(span.visibleEnd, block.end)
            var left = maxOf(block.start, span.visibleStart)
            val file = source.logical.sourceIndex
            var point = SourcePoint(file, span.sourceStart)
            var current = toc.active(point)
            // A publisher can put a marker inside a single sentence. Keep
            // the logical sentence ID while splitting its playback range.
            fun appendUntil(right: Int) {
                if (right <= left) return
                if (start >= 0 && (section != current ||
                        (!byParagraph && span.sentenceId != id && right - start > TTS_SENTENCE_GROUP_TARGET))) flush()
                if (start < 0) {
                    start = left
                    id = span.sentenceId
                    section = current
                }
                end = right
                left = right
            }
            while (true) {
                val nextSection = toc.next(point) ?: break
                point = nextSection.start
                if (point.sourceIndex != file || point.offset >= span.sourceEnd) break
                val boundary = view.runs.firstNotNullOfOrNull {
                    it.displayed(point.offset, point.offset + 1)?.first
                } ?: continue
                if (boundary >= limit) break
                appendUntil(boundary)
                current = nextSection
            }
            appendUntil(limit)
            if (span.visibleEnd > block.end) break
            next = if (spans.hasNext()) spans.next() else null
        }
        flush()
    }
}
