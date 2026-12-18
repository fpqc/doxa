package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.NativeSpeechLine
import io.github.fpqc.doxa.paginatedreader.data.RenderedSource
import io.github.fpqc.doxa.epub.TocSection
import io.github.fpqc.doxa.paginatedreader.data.IndexedBook
import io.github.fpqc.doxa.paginatedreader.data.IndexedSource
import io.github.fpqc.doxa.paginatedreader.data.PageSentence
import io.github.fpqc.doxa.paginatedreader.data.SourcePageMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

internal sealed interface SpeechRead {
    data class Sentence(
        val start: SourcePoint,
        val logicalKey: String,
        val anchor: SourcePoint,
        val text: String,
        val firstPage: Int,
        val visibleStart: Int,
        val section: TocSection?
    ) : SpeechRead {
        val id get() = start.ordinal
    }

    data class Silent(val page: Int) : SpeechRead
    data object NoVisibleSpeech : SpeechRead
    data object Boundary : SpeechRead
    data object Unavailable : SpeechRead
    data object Superseded : SpeechRead
}

internal enum class SpeechMove { Previous, Next, Rebind }

/** One ordered cursor. The reader can request a page suffix, but ordinary
 * traversal always returns an entire visible sentence across its page breaks. */
internal class BookSpeech(private val book: IndexedBook) {
    private class Bound(val source: IndexedSource, val map: SourcePageMap, val firstPage: Int) {
        val rendered = RenderedSource(source)
        val ordered = map.pages.asSequence().flatten()
        val spans = ordered.groupBy { it.sentenceId }
        fun pageFor(start: Int): Int {
            val page = map.pages.indexOfFirst { parts ->
                parts.any { start in it.visibleStart until it.visibleEnd }
            }
            check(page >= 0)
            return firstPage + page
        }

        fun text(start: Int, end: Int): String {
            val view = source.visible
            // Projection separates semantic blocks with LF. A continuation
            // created by the 32K parser cap has no authored separator.
            return buildString {
                var cursor = start
                for (block in view.blocks) {
                    if (block.start >= end) break
                    if (block.origin > 0 && block.start > cursor && view.text[block.start - 1] == '\n') {
                        append(view.text, cursor, block.start - 1)
                        cursor = block.start
                    }
                }
                append(view.text, cursor, end)
            }
        }
    }

    @Volatile private var loaded: Bound? = null

    private suspend fun load(index: Int): Bound? {
        loaded?.takeIf { it.source.logical.sourceIndex == index }?.let { return it }
        return withContext(Dispatchers.IO) {
            val source = book.source(index) ?: return@withContext null
            val map = book.pages(index) ?: return@withContext null
            Bound(source, map, book.firstPage(index)).also { loaded = it }
        }
    }

    private fun Bound.sentence(point: SourcePoint, from: PageSentence? = null, resume: SourcePoint? = null): SpeechRead.Sentence? {
        val parts = spans[point.ordinal] ?: return null
        val anchor = resume ?: from?.let { SourcePoint(point.sourceIndex, it.sourceStart) } ?: point
        val start = when {
            from != null -> from.visibleStart
            resume == null || resume == point -> parts.first().visibleStart
            else -> {
                // Never repeat the beginning of a manually entered continuation.
                val next = parts.firstOrNull { it.sourceEnd > resume.offset } ?: return null
                if (resume.offset <= next.sourceStart) next.visibleStart else {
                    val run = source.visible.runs.firstOrNull {
                        next.visibleStart in it.start until it.end && resume.offset in it.from until it.until
                    } ?: return null
                    run.displayed(resume.offset, resume.offset + 1)?.first ?: return null
                }
            }
        }
        val text = text(start, parts.last().visibleEnd)
        if (text.isBlank()) return null
        return SpeechRead.Sentence(point, source.address.logical, anchor, text,
            pageFor(start), start, book.toc.active(anchor))
    }

    suspend fun onPage(page: Int, current: () -> Boolean): SpeechRead {
        if (!current()) return SpeechRead.Superseded
        val index = book.sourceAt(page) ?: return SpeechRead.Boundary
        val bound = load(index)
        if (!current()) return SpeechRead.Superseded
        if (bound == null) return SpeechRead.Unavailable
        val parts = bound.map.pages.getOrNull(page - bound.firstPage) ?: return SpeechRead.Unavailable
        for (part in parts) {
            val point = SourcePoint(index, part.sentenceId.toInt())
            if (point.ordinal != part.sentenceId) return SpeechRead.Unavailable
            bound.sentence(point, part)?.let { return it }
        }
        return SpeechRead.Silent(page)
    }

    /** Lines arrive in visual order. A sliver of a continuation still selects
     * its entire sentence. An illustration is not a missing or stale binding. */
    suspend fun onLines(lines: List<NativeSpeechLine>, current: () -> Boolean): SpeechRead {
        if (!current()) return SpeechRead.Superseded
        for (line in lines) {
            coroutineContext.ensureActive()
            val bound = load(line.sourceIndex)
            if (!current()) return SpeechRead.Superseded
            if (bound == null) return SpeechRead.Unavailable
            val base = bound.rendered.start(line.block) ?: return SpeechRead.Unavailable
            val start = base + line.start
            val end = base + line.end
            for (part in bound.ordered) {
                if (part.visibleEnd <= start) continue
                if (part.visibleStart >= end) break
                val left = maxOf(start, part.visibleStart)
                val right = minOf(end, part.visibleEnd)
                if ((left until right).all { bound.source.visible.text[it].isWhitespace() }) continue
                val point = SourcePoint(line.sourceIndex, part.sentenceId.toInt())
                if (point.ordinal != part.sentenceId) return SpeechRead.Unavailable
                return bound.sentence(point) ?: SpeechRead.Unavailable
            }
        }
        return SpeechRead.NoVisibleSpeech
    }

    /** Return-to-speech should not move a viewport that still shows the active
     * sentence, even if a different sentence is the first one on screen. */
    suspend fun visible(sentence: SpeechRead.Sentence, lines: List<NativeSpeechLine>, current: () -> Boolean): Boolean? {
        if (!current()) return null
        val bound = load(sentence.start.sourceIndex) ?: return null
        if (!current() || sentence.logicalKey != bound.source.address.logical) return null
        val parts = bound.spans[sentence.id] ?: return false
        for (line in lines) {
            if (line.sourceIndex != sentence.start.sourceIndex) continue
            val base = bound.rendered.start(line.block) ?: return null
            if (parts.any { maxOf(it.visibleStart, sentence.visibleStart, base + line.start) <
                    minOf(it.visibleEnd, base + line.end) }) return true
        }
        return false
    }

    /** Rebind preserves the stable ID on reflow. If its text is hidden,
     * advance once to the next visible sentence, never back to an earlier one. */
    suspend fun move(from: SpeechRead.Sentence, move: SpeechMove, current: () -> Boolean): SpeechRead {
        val step = if (move == SpeechMove.Previous) -1 else 1
        var index = from.start.sourceIndex
        while (index in 0 until book.sourceCount) {
            coroutineContext.ensureActive()
            if (!current()) return SpeechRead.Superseded
            val bound = load(index)
            if (!current()) return SpeechRead.Superseded
            if (bound == null) return SpeechRead.Unavailable
            val sentences = bound.source.logical.sentences
            var i = if (step < 0) sentences.lastIndex else 0
            if (index == from.start.sourceIndex) {
                if (bound.source.address.logical != from.logicalKey) return SpeechRead.Superseded
                val position = sentences.binarySearchBy(from.id) { it.id }
                if (position < 0) return SpeechRead.Unavailable
                i = if (move == SpeechMove.Rebind) position else position + step
            }
            while (i in sentences.indices) {
                val resume = from.anchor.takeIf { move == SpeechMove.Rebind && sentences[i].id == from.id }
                bound.sentence(sentences[i].range.start, resume = resume)?.let { return it }
                i += step
            }
            index += step
        }
        return SpeechRead.Boundary
    }
}
