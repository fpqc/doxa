package com.aryan.reader.paginatedreader

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeVisitor

/** One immutable document. Compiling selectors is independent of the active media branch.
 * Only the projection consumes the condition vector. No DOM or page objects survive. */
class ConditionalSource private constructor(
    val text: String,
    val anchors: Map<String, Int>,
    private val media: SourceMedia,
    private val tape: List<Op>
) {
    data class Projection(val text: String, val runs: List<HtmlSourceRun>)
    private sealed interface Op
    private data class Enter(
        val style: Cascade, val before: Cascade, val after: Cascade,
        val pairs: CssQuotationPairs, val attrs: Map<String, String>,
        val start: Int, val end: Int, val block: Boolean
    ) : Op
    private data object Leave : Op
    private data class Literal(val start: Int, val length: Int) : Op
    private data object Break : Op

    /** Store just the local matching declarations, in specificity and source order.
     * Fold the selected combination on demand instead of enumerating unrelated queries. */
    private class Cascade(val base: CssStyle, val rules: List<CssRule>, val inline: CssStyle? = null) {
        fun apply(bits: List<Boolean>): CssStyle {
            var style = base
            for (rule in rules) {
                if (rule.mediaSlot < 0 || bits[rule.mediaSlot]) style = style.merge(rule.style)
            }
            return if (inline == null) style else style.merge(inline)
        }
    }

    private var cached: Pair<List<Boolean>, Projection>? = null

    @Synchronized
    fun project(bounds: Constraints, dark: Boolean = false): Projection {
        val bits = media.evaluate(bounds, dark)
        cached?.let { if (bits == it.first) return it.second }
        val output = replay(bits)
        cached = bits to output
        return output
    }

    private fun replay(bits: List<Boolean>): Projection {
        val depth = CssQuoteDepth()
        val value = StringBuilder()
        val trace = HtmlSourceMap().Buffer()
        val stack = ArrayDeque<Pair<Enter, CssStyle>>()
        var hidden = 0
        var boundary = false
        fun line() {
            while (value.isNotEmpty() && value.last().isWhitespace()) value.setLength(value.length - 1)
            trace.clip(value.length)
            boundary = value.isNotEmpty()
        }
        fun emit(raw: String, offset: Int, style: CssStyle, authored: Boolean) {
            val collapse = when (style.whiteSpace) {
                "pre", "pre-wrap", "break-spaces" -> null
                "pre-line" -> preLineWhiteSpaceCollapseRegex
                else -> whiteSpaceCollapseRegex
            }
            val normalized = collapse?.replace(raw, " ") ?: raw
            if (boundary && normalized.isBlank()) return
            if (boundary) value.append('\n')
            boundary = false
            val start = value.length
            value.append(when (style.textTransform) {
                "uppercase" -> normalized.uppercase()
                "lowercase" -> normalized.lowercase()
                "capitalize" -> normalized.capitalizeWords()
                else -> normalized
            })
            trace.record(offset, authored, raw, collapse, style.textTransform, start, value.length)
        }
        fun pseudo(box: Enter, parent: CssStyle, after: Boolean) {
            val own = (if (after) box.after else box.before).apply(bits)
            val content = own.content ?: return
            if (own.display == "none") return
            val style = parent.merge(own).resolveCssWideKeywords(parent)
            val pairs = style.quotes?.takeUnless { it === CssQuotationPairs.auto } ?: box.pairs
            // A null result can still change depth, including no-open and underflow.
            val mark = materializeCssGeneratedContent(content, depth, pairs) { box.attrs[it] } ?: return
            if (own.display == "block") line()
            emit(mark, if (after) box.end else box.start, style, false)
            if (own.display == "block") line()
        }
        for (op in tape) {
            when (op) {
                is Enter -> {
                    if (hidden > 0) { hidden++; continue }
                    val parent = stack.lastOrNull()?.second ?: emptyPseudoStyle
                    val own = op.style.apply(bits).resolveQuoteKeyword(parent)
                    if (own.display == "none") { hidden = 1; continue }
                    val style = parent.merge(own)
                    stack.addLast(op to style)
                    if (op.block || own.display == "block") line()
                    pseudo(op, style, false)
                }
                Leave -> {
                    if (hidden > 0) { hidden--; continue }
                    val (box, style) = stack.removeLast()
                    pseudo(box, style, true)
                    if (box.block || box.style.apply(bits).display == "block") line()
                }
                Break -> if (hidden == 0) line()
                is Literal -> if (hidden == 0) {
                    emit(text.substring(op.start, op.start + op.length), op.start, stack.last().second, true)
                }
            }
        }
        line()
        return Projection(value.toString(), trace.snapshot())
    }

    companion object {
        private fun fixed(html: String, rules: OptimizedCssRules, language: String): ConditionalSource {
            val map = HtmlSourceMap()
            val blocks = htmlToSemanticBlocks(html, rules, TextStyle(fontSize = 16.sp), "", "", Density(1f),
                emptyMap(), Constraints(), bookLanguage = language, sourceMap = map)
            val value = StringBuilder()
            val runs = mutableListOf<HtmlSourceRun>()
            fun visit(block: SemanticBlock) {
                when (block) {
                    is SemanticTextBlock -> {
                        if (value.isNotEmpty()) value.append('\n')
                        val base = value.length
                        value.append(block.text)
                        for (run in map.runs(block.blockIndex)) {
                            runs += run.copy(start = run.start + base, end = run.end + base)
                        }
                    }
                    is SemanticFlexContainer -> block.children.forEach(::visit)
                    is SemanticList -> block.items.forEach(::visit)
                    is SemanticTable -> block.rows.forEach { row -> row.forEach { it.content.forEach(::visit) } }
                    is SemanticWrappingBlock -> block.paragraphsToWrap.forEach(::visit)
                    else -> Unit
                }
            }
            blocks.forEach(::visit)
            return ConditionalSource(map.text, map.anchors, SourceMedia(), emptyList()).apply {
                cached = emptyList<Boolean>() to Projection(value.toString(), runs)
            }
        }

        fun compile(html: String, sheets: List<String>, language: String = ""): ConditionalSource {
            val document = Jsoup.parse(html)
            val media = SourceMedia(retainAlternatives = true)
            val defaults = Constraints()
            val embedded = document.head().getElementsByTag("style").joinToString("\n") { it.data() }
            val external = (listOf(UserAgentStylesheet.default) + sheets).fold(OptimizedCssRules()) { acc, css ->
                acc.merge(CssParser.parse(css, null, 16f, 1f, defaults, false, media = media).rules)
            }
            val rules = external.merge(CssParser.parse(embedded, null, 16f, 1f, defaults, false, media = media).rules)
            if (media.constantForScreen) {
                // A print branch may be permanently inactive on a screen. Apply the
                // normal cascade once, including its exclusions, before caching.
                val active = if (media.ordered.all { it.active }) external else
                    (listOf(UserAgentStylesheet.default) + sheets).fold(OptimizedCssRules()) { acc, css ->
                        acc.merge(CssParser.parse(css, null, 16f, 1f, defaults, false).rules)
                    }
                return fixed(html, active, language)
            }
            val parser = SemanticHtmlParser(rules, TextStyle(fontSize = 16.sp), "", "", Density(1f),
                emptyMap(), defaults, emptyMap(), emptyMap(), NoOpHtmlResourceResolver, NoOpHtmlFontFamilyLoader,
                false, false, language, null)
            document.select("script, style, noscript, template").remove()
            val body = document.body()
            val map = HtmlSourceMap()
            map.begin(body)
            val languages = QuoteLanguages(false, language)
            val ops = mutableListOf<Op>()
            fun enter(element: Element) {
                fun pseudo(which: String): Cascade {
                    val default = if (element.normalName() == "q") defaultQuoteStyle(which) else emptyPseudoStyle
                    return Cascade(default, parser.rulesForElement(element, which))
                }
                val inline = if (element.hasAttr("style")) parser.withInlineStyle(element, emptyPseudoStyle) else null
                val cascade = Cascade(emptyPseudoStyle, parser.rulesForElement(element), inline)
                val attrs = element.attributes().associate { it.key to it.value }
                ops += Enter(cascade, pseudo("before"), pseudo("after"), languages.pairs(emptyPseudoStyle, element),
                    attrs, map.offset(element), map.offset(element, true), element.isBlock)
            }
            body.traverse(object : NodeVisitor {
                override fun head(node: Node, depth: Int) {
                    if (node is Element) {
                        enter(node)
                        if (node.normalName() == "br") ops += Break
                    } else if (node is TextNode) ops += Literal(map.offset(node), node.wholeText.length)
                }
                override fun tail(node: Node, depth: Int) {
                    if (node is Element) ops += Leave
                }
            })
            return ConditionalSource(map.text, map.anchors, media, ops)
        }
    }
}
