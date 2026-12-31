package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import org.jsoup.nodes.Document

/** Full authored coordinates are indexed once. Only responsive documents need
 * the structural tree after initial emission. Keep these scoped to active work. */
class ConditionalSource private constructor(
    val text: String,
    val anchors: Map<String, Int>,
    private val media: SourceMedia,
    private val responsive: Structure?,
    private var current: Projection
) {
    data class Block(val index: Int, val origin: Int, val start: Int, val end: Int)
    data class Projection(
        val text: String, val runs: List<HtmlSourceRun>, val blocks: List<Block> = emptyList(),
        val objects: Map<Int, Int> = emptyMap(), val speechOmissions: List<Int> = emptyList()
    )

    val conditions: List<SourceMedia.Condition> get() = media.ordered
    private var signature = media.outcomes

    @Synchronized
    fun project(bounds: Constraints, dark: Boolean = false): Projection {
        val structure = responsive ?: return current
        val next = media.evaluate(bounds, dark)
        if (next != signature) {
            current = structure.emit(SourceMedia.replay(next))
            signature = next
        }
        return current
    }

    private class Structure(
        val document: Document,
        val sheets: List<String>,
        val language: String,
        val map: HtmlSourceMap, val work: HtmlWork?,
        val resources: HtmlResourceResolver, val path: String, val root: String
    ) {
        fun emit(media: SourceMedia): Projection {
            // Select branches before resolving custom properties, pseudo styles
            // and child-dependent reductions such as missing-figure captions.
            val defaults = Constraints()
            val rules = sheets.fold(OptimizedCssRules()) { acc, css ->
                acc.merge(CssParser.parse(css, null, 16f, 1f, defaults, false, media = media).rules)
            }
            val parser = SemanticHtmlParser(rules, TextStyle(fontSize = 16.sp), path, root, Density(1f),
                emptyMap(), defaults, emptyMap(), emptyMap(), resources, NoOpHtmlFontFamilyLoader,
                false, false, language, map, work)
            map.resetOutput()
            val blocks = parser.emit(document)
            val value = StringBuilder()
            val runs = mutableListOf<HtmlSourceRun>()
            val spans = mutableListOf<Block>()
            val omissions = mutableListOf<Int>()
            map.finish(blocks, retainOffsets = true) { block ->
                if (value.isNotEmpty()) value.append('\n')
                val base = value.length
                value.append(block.text)
                block.collectSpeechOmissions(base, omissions)
                spans += Block(block.blockIndex, block.startCharOffsetInSource, base, value.length)
                for (run in map.runs(block.blockIndex)) {
                    runs += run.copy(start = run.start + base, end = run.end + base)
                }
            }
            val objects = map.objects.toMap()
            map.resetOutput()
            return Projection(value.toString(), runs, spans, objects, omissions)
        }
    }

    companion object {
        fun compile(html: String, sheets: List<String>, language: String = "", work: HtmlWork? = null,
                    resources: HtmlResourceResolver = NoOpHtmlResourceResolver,
                    path: String = "", root: String = ""): ConditionalSource {
            val document = parseBookHtml(html)
            val embedded = document.head().getElementsByTag("style").joinToString("\n") { it.data() }
            document.select("script, style, noscript, template").remove()
            val map = HtmlSourceMap()
            map.begin(document.body())
            val structure = Structure(document, listOf(UserAgentStylesheet.default) + sheets + embedded, language, map, work, resources, path, root)
            val media = SourceMedia()
            val initial = structure.emit(media)
            return ConditionalSource(map.text, map.anchors, media,
                if (media.constantForScreen) null else structure, initial)
        }
    }
}
