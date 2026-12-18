package io.github.fpqc.doxa.paginatedreader

import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeVisitor
import java.util.IdentityHashMap

/** Half-open UTF-16 intervals. A generated glyph has an empty source interval.
 * Unequal nonzero lengths mark an indivisible transformation (e.g. ß to SS). */
data class HtmlSourceRun(val from: Int, val until: Int, val start: Int, val end: Int) {
    private val linear get() = until - from == end - start

    fun displayed(left: Int, right: Int): IntRange? {
        if (left >= right || left >= until || right <= from || from == until) return null
        if (!linear) return start until end
        return (start + maxOf(0, left - from)) until (start + minOf(right, until) - from)
    }

    fun source(left: Int, right: Int): IntRange? {
        if (left >= right || left >= end || right <= start || until == from) return null
        if (!linear) return from until until
        return (from + maxOf(0, left - start)) until (from + minOf(right, end) - start)
    }

    internal fun slice(left: Int, right: Int): HtmlSourceRun {
        val a = maxOf(left, start)
        val b = minOf(right, end)
        return HtmlSourceRun(if (linear) from + a - start else from,
            if (linear) until - (end - b) else until, a - left, b - left)
    }
}

/** One parse. Capture decoded body text before CSS suppresses any descendants.
 * Only responsive projections retain node offsets between emissions. */
class HtmlSourceMap private constructor(
    private val starts: IdentityHashMap<Node, Int>,
    private val ends: IdentityHashMap<Node, Int>
) {
    constructor() : this(IdentityHashMap(), IdentityHashMap())

    // Node boundaries are frozen between begin and finish. Output stays worker-local.
    internal fun fork() = HtmlSourceMap(starts, ends)
    internal fun accept(worker: HtmlSourceMap) { pending.putAll(worker.pending) }

    var text: String = ""
        private set
    private val ids = linkedMapOf<String, Int>()
    val anchors: Map<String, Int> get() = ids
    private val pending = IdentityHashMap<String, List<HtmlSourceRun>>()
    private val indices = mutableMapOf<Int, List<HtmlSourceRun>>()
    fun runs(blockIndex: Int): List<HtmlSourceRun> = indices[blockIndex].orEmpty()

    internal fun begin(body: Element) {
        ids.clear()
        objects.clear()
        indices.clear()
        starts.clear()
        ends.clear()
        pending.clear()
        val content = StringBuilder()
        fun boundary() {
            if (content.isNotEmpty() && content.last() != '\n') content.append('\n')
        }
        body.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                if (node is Element && node.isBlock) boundary()
                starts[node] = content.length
                when (node) {
                    is TextNode -> content.append(node.wholeText)
                    is Element -> {
                        if (node.hasAttr("id")) ids.putIfAbsent(node.id(), content.length)
                        if (node.tagName() == "a" && node.hasAttr("name")) ids.putIfAbsent(node.attr("name"), content.length)
                        when (node.normalName()) {
                            "br" -> content.append('\n')
                            "img", "math-placeholder" -> content.append('\uFFFC')
                        }
                    }
                }
            }
            override fun tail(node: Node, depth: Int) {
                if (node is Element) {
                    ends[node] = content.length
                    if (depth > 0 && node.isBlock) boundary()
                }
            }
        })
        text = content.toString()
    }

    internal val objects = mutableMapOf<Int, Int>()

    internal fun bindObject(element: Element, block: SemanticBlock) {
        starts[element]?.let { objects[block.blockIndex] = it }
    }

    internal fun resetOutput() {
        objects.clear()
        pending.clear()
        indices.clear()
    }

    internal fun finish(
        blocks: List<SemanticBlock>,
        retainOffsets: Boolean = false,
        onText: ((SemanticTextBlock) -> Unit)? = null
    ) {
        fun visit(block: SemanticBlock) {
            if (block is SemanticTextBlock) {
                pending[block.text]?.let { indices[block.blockIndex] = it }
                onText?.invoke(block)
            }
            when (block) {
                is SemanticFlexContainer -> block.children.forEach(::visit)
                is SemanticList -> block.items.forEach(::visit)
                is SemanticTable -> block.rows.forEach { row -> row.forEach { it.content.forEach(::visit) } }
                is SemanticWrappingBlock -> block.paragraphsToWrap.forEach(::visit)
                else -> Unit
            }
        }
        blocks.forEach(::visit)
        pending.clear()
        if (!retainOffsets) {
            starts.clear()
            ends.clear()
        }
    }

    /** The missing-image label can be an interned constant shared by many figures.
     * Bind by block index. Only the normalized caption has authored characters. */
    internal fun figure(index: Int, marker: Element, caption: Element, label: String) {
        val anchor = starts.getValue(marker)
        val prefix = readerMissingFigureText(null).length
        val runs = mutableListOf(HtmlSourceRun(anchor, anchor, 0, minOf(label.length, prefix + 1)))
        var src = starts.getValue(caption)
        val limit = ends.getValue(caption)
        var dst = runs.first().end
        while (dst < label.length) {
            val a = src
            val b = dst
            if (label[dst] == ' ') {
                while (src < limit && text[src].isWhitespace()) src++
                dst++
            } else {
                while (src < limit && text[src] != label[dst]) src++
                if (src == limit) {
                    runs += HtmlSourceRun(a, a, dst, dst + 1)
                    dst++
                    src = a
                    continue
                }
                val start = src
                while (src < limit && dst < label.length && label[dst] != ' ' && text[src] == label[dst]) {
                    src++
                    dst++
                }
                runs += HtmlSourceRun(start, src, b, dst)
                continue
            }
            runs += HtmlSourceRun(a, src, b, dst)
        }
        indices[index] = runs
    }

    internal fun generated(element: Element, after: Boolean, value: String) {
        val at = (if (after) ends else starts)[element] ?: return
        pending[value] = listOf(HtmlSourceRun(at, at, 0, value.length))
    }

    /** Track offsets across the parser's 32K chunks. Match by the emitted String
     * instance during this parse only, so identical text never aliases. */
    internal inner class Buffer {
        private val runs = mutableListOf<HtmlSourceRun>()
        private var first = 0

        fun clip(length: Int) {
            while (runs.isNotEmpty() && runs.last().start >= length) runs.removeAt(runs.lastIndex)
            if (runs.isNotEmpty() && runs.last().end > length) {
                runs[runs.lastIndex] = runs.last().slice(0, length)
            }
        }

        fun append(node: Node, raw: String, collapse: Regex?, transform: String?, left: Int, right: Int, after: Boolean) {
            if (left >= right) return
            val base = (if (after) ends else starts)[node] ?: return
            if (node !is TextNode) {
                runs += HtmlSourceRun(base, base, left, right)
                return
            }
            if (raw.length == right - left && transform == null) {
                runs += HtmlSourceRun(base, base + raw.length, left, right)
                return
            }
            var cursor = left
            var origin = 0
            fun emit(stop: Int, size: Int) {
                if (stop > origin) runs += HtmlSourceRun(base + origin, base + stop, cursor, cursor + size)
                origin = stop
                cursor += size
            }
            fun literal(stop: Int) {
                if (transform != null) {
                    var i = origin
                    while (i < stop) {
                        val n = Character.charCount(raw.codePointAt(i))
                        val size = when (transform) {
                            "uppercase" -> raw.substring(i, i + n).uppercase().length
                            "lowercase" -> raw.substring(i, i + n).lowercase().length
                            "capitalize" -> if (i == 0 || raw[i - 1].isWhitespace()) raw[i].titlecase().length else n
                            else -> n
                        }
                        if (size != n) {
                            emit(i, i - origin)
                            emit(i + n, size)
                        }
                        i += n
                    }
                }
                emit(stop, stop - origin)
            }
            collapse?.findAll(raw)?.forEach {
                if (it.value.length > 1) {
                    literal(it.range.first)
                    emit(it.range.last + 1, 1)
                }
            }
            literal(raw.length)
            if (cursor != right) {
                // Contextual case mapping can differ from isolated code points.
                clip(left)
                runs += HtmlSourceRun(base, base + raw.length, left, right)
            }
        }

        fun bind(value: String, offset: Int) {
            while (first < runs.size && runs[first].end <= offset) first++
            val limit = offset + value.length
            val local = mutableListOf<HtmlSourceRun>()
            var i = first
            while (i < runs.size && runs[i].start < limit) local += runs[i++].slice(offset, limit)
            pending[value] = local
        }
    }
}
