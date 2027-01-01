/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.paginatedreader

import org.jsoup.nodes.Node

internal data class SemanticTextChunk(
    val text: String,
    val spans: List<SemanticSpan>,
    val startCharOffsetInSource: Int,
    val rubies: List<SemanticRuby> = emptyList()
)

private const val MAX_CHUNK_LENGTH = 32_000

/**
 * One output stream per inline traversal. Keep open ranges in stream coordinates
 * until a chunk is emitted. Completed spans and readings use chunk coordinates.
 */
internal class SemanticChunkWriter(
    sourceMap: HtmlSourceMap?,
    private val rootStyle: CssStyle,
    private val rootId: String?,
    private val inheritedLink: String?,
) {
    private val trace = sourceMap?.Buffer()
    private val text = StringBuilder()
    private val chunks = mutableListOf<SemanticTextChunk>()
    private val spans = mutableListOf<SemanticSpan>()
    private val readings = mutableListOf<SemanticRuby>()
    private val open = mutableListOf<SemanticSpan>()
    private var origin = 0
    val position get() = origin + text.length

    // Keep the current base together even when it contains several styled children.
    var rubyStart: Int? = null

    fun currentLink() = open.asReversed().firstOrNull { !it.linkHref.isNullOrBlank() }?.linkHref ?: inheritedLink

    fun begin(style: CssStyle, href: String?, tag: String, id: String?, note: Boolean = false) {
        open.add(SemanticSpan(position, position, style, href, tag, id, noteReference = note))
    }

    fun end() {
        val span = open.removeAt(open.lastIndex)
        val left = (span.start - origin).coerceAtLeast(0)
        if (left < text.length || span.elementId != null && span.start >= origin) {
            spans.add(span.copy(start = left, end = text.length.coerceAtLeast(left)))
        }
    }

    fun reading(start: Int, value: String, scale: Float?) {
        // An overlong base may exceed an entire chunk. Keep the full base as
        // plain text rather than attaching the reading to an arbitrary suffix.
        if (start in origin until position && value.isNotBlank()) {
            readings.add(SemanticRuby(start - origin, text.length, value, scale))
        }
    }

    fun inlineMath(svg: String, style: CssStyle, id: String?) {
        append(MATH_PLACEHOLDER_CHAR)
        spans.add(SemanticSpan(text.length - 1, text.length, style, null, "span.math", id, mathSvg = svg))
    }

    fun append(value: String) {
        var offset = 0
        while (offset < value.length) {
            val available = MAX_CHUNK_LENGTH - text.length
            var count = minOf(value.length - offset, available)
            if (offset + count < value.length && count > 0 &&
                value[offset + count - 1].isHighSurrogate() && value[offset + count].isLowSurrogate()
            ) count--
            if (count > 0) {
                text.append(value, offset, offset + count)
                offset += count
            }
            if (offset < value.length) {
                val base = rubyStart
                if (base != null && base > origin && base < position) {
                    emit(base - origin)
                } else {
                    emit(text.length)
                }
            }
        }
    }

    fun lineBreak() {
        while (text.isNotEmpty() && text.last().isWhitespace()) text.setLength(text.length - 1)
        trace?.clip(position)
        if (text.isNotEmpty()) text.append('\n')
    }

    fun record(node: Node, raw: String, collapse: Regex?, transform: String?, left: Int, after: Boolean) {
        trace?.append(node, raw, collapse, transform, left, position, after)
    }

    private fun emit(length: Int, trim: Boolean = false) {
        if (length == 0) return
        var limit = length
        if (trim) while (limit > 0 && text[limit - 1].isWhitespace()) limit--
        val value = text.substring(0, limit)
        if (value.isNotBlank()) {
            val output = ArrayList<SemanticSpan>(spans.size + open.size)
            for (span in spans) {
                if (span.start < limit || span.start == limit && length == text.length && limit == length) {
                    output.add(if (span.end > limit) span.copy(end = limit) else span)
                }
            }
            for (span in open) {
                val left = (span.start - origin).coerceAtLeast(0)
                if (left < limit) output.add(span.copy(start = left, end = limit))
            }
            if (!inheritedLink.isNullOrBlank()) {
                output.add(SemanticSpan(0, limit, rootStyle, inheritedLink, "a", rootId))
            }
            val rubies = readings.mapNotNull { ruby ->
                when {
                    ruby.baseStart >= limit -> null
                    ruby.baseEnd > limit -> ruby.copy(baseEnd = limit)
                    else -> ruby
                }
            }
            chunks.add(SemanticTextChunk(value, output, origin, rubies))
        }
        if (length == text.length) {
            spans.clear()
            readings.clear()
        } else {
            // Carry completed inline children that belong to the unfinished ruby.
            spans.removeAll { it.start < length }
            spans.replaceAll { it.copy(start = it.start - length, end = it.end - length) }
            readings.removeAll { it.baseStart < length }
            readings.replaceAll { it.copy(baseStart = it.baseStart - length, baseEnd = it.baseEnd - length) }
        }
        origin += length
        text.delete(0, length)
    }

    fun finish(): List<SemanticTextChunk> {
        emit(text.length, trim = true)
        if (trace != null) chunks.forEach { trace.bind(it.text, it.startCharOffsetInSource) }
        return chunks
    }
}
