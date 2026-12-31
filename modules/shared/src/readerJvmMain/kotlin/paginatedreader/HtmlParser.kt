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

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.Evaluator
import org.jsoup.select.QueryParser
import org.jsoup.select.Selector
import java.util.ArrayDeque
import java.util.IdentityHashMap

private val cssUrlRegex = Regex("""url\((['"]?)(.*?)\1\)""", RegexOption.IGNORE_CASE)
// Precompiled: normalizeTextForWhiteSpace runs once per text node, and
// compiling these per call burned main-adjacent worker CPU on node-heavy
// chapters (ANR-adjacent). Same patterns as before, compiled once.
private val whiteSpaceCollapseRegex = Regex("\\s+")
private val preLineWhiteSpaceCollapseRegex = Regex("[\\t\\x0B\\f\\r ]+")
private const val MAX_SEMANTIC_TEXT_BLOCK_CHARS = 32_000
private const val TEXT_APPEND_SLICE_CHARS = 2_048
private const val NULL_PSEUDO_ELEMENT_CACHE_KEY = ""
private val semanticBlockDescendantTags = setOf(
    "img", "svg", "math-placeholder", "table", "hr", "div", "p", "h1", "h2", "h3",
    "h4", "h5", "h6", "ul", "ol", "li", "blockquote", "figure", "article", "aside", "header", "footer", "nav", "section", "main"
)
private val forcedStandaloneSemanticTags = setOf("img", "svg", "math-placeholder", "hr", "table")
/**
 * `display` values that lay an otherwise inline element out as its own block.
 * `inline-block`, `inline-flex`, `inline-grid` and `contents` keep it on the
 * current line, so they are deliberately absent.
 */
/**
 * Whether a container must keep its own box instead of being flattened into its
 * children's blocks.
 *
 * A container that only declares `margin` counts. Flattening it dropped the box
 * and with it the gesture that says "this is a quotation": `blockquote { margin:
 * 1.2em 0 1.2em 1.6em }` became an ordinary paragraph, and so did every pulling
 * quote or poem laid out with `margin-left`.
 */
private fun hasOwnBoxStyles(style: CssStyle): Boolean {
    val block = style.blockStyle
    return block.backgroundColor.isSpecified ||
        block.borderTop != null ||
        block.borderRight != null ||
        block.borderBottom != null ||
        block.borderLeft != null ||
        block.padding != BoxBorders() ||
        block.margin != BoxBorders() ||
        block.borderTopLeftRadius > 0.dp ||
        block.borderTopRightRadius > 0.dp ||
        block.borderBottomRightRadius > 0.dp ||
        block.borderBottomLeftRadius > 0.dp
}

private val blockBreakingInlineDisplays = setOf(
    "block",
    "flow-root",
    "list-item",
    "flex",
    "grid",
    "table",
    "table-row",
    "table-cell"
)
/** Inline math spans emitted by the Markdown pipeline (md4c `$...$`). */
private val inlineMathSpanTags = setOf("span.math-inline", "span.math-display")
private val nonRenderableHtmlTags = setOf("script", "style", "noscript", "template")

interface HtmlResourceResolver {
    fun resolvePath(chapterAbsPath: String, extractionBasePath: String, src: String): String?
    fun readText(path: String): String?
    fun imageDimensions(path: String): Pair<Float?, Float?>?
}

interface HtmlFontFamilyLoader {
    /** Space below the baseline of a heading line, in CSS pixels. Null if its font can't be measured. */
    fun headingDescent(family: String, size: Float, lineHeight: Float, density: Float): Float? = null

    fun load(fontFaces: List<FontFaceInfo>, extractionBasePath: String): Map<String, FontFamily>
}

object NoOpHtmlResourceResolver : HtmlResourceResolver {
    override fun resolvePath(chapterAbsPath: String, extractionBasePath: String, src: String): String? = null
    override fun readText(path: String): String? = null
    override fun imageDimensions(path: String): Pair<Float?, Float?>? = null
}

object NoOpHtmlFontFamilyLoader : HtmlFontFamilyLoader {
    override fun load(fontFaces: List<FontFaceInfo>, extractionBasePath: String): Map<String, FontFamily> = emptyMap()
}

private object HtmlParserLog {
    fun d(@Suppress("UNUSED_PARAMETER") message: String) = Unit
    fun w(@Suppress("UNUSED_PARAMETER") throwable: Throwable, @Suppress("UNUSED_PARAMETER") message: String) = Unit
    fun e(@Suppress("UNUSED_PARAMETER") throwable: Throwable, @Suppress("UNUSED_PARAMETER") message: String) = Unit
}

private fun String.capitalizeWords(): String =
    split(' ').joinToString(" ") { word ->
        if (word.isNotEmpty()) word.replaceFirstChar { it.titlecase() } else ""
    }

private data class SemanticTextChunk(
    val text: String,
    val spans: List<SemanticSpan>,
    val startCharOffsetInSource: Int,
    val rubies: List<SemanticRuby> = emptyList()
)

/**
 * Furigana (`<ruby>`) base runs can be long, but a single base group is at most
 * a few dozen characters. Flushing the text buffer when a `<ruby>` starts this
 * close to the chunk cap keeps every ruby run atomic inside one chunk, so
 * readings never straddle a chunk boundary.
 */
private const val RUBY_CHUNK_FLUSH_GUARD_CHARS = 512

/**
 * The public entry point for converting HTML to a list of [SemanticBlock]s.
 * This function sets up a parsing context and delegates the work to a [SemanticHtmlParser] instance.
 */
fun htmlToSemanticBlocks(
    html: String,
    cssRules: OptimizedCssRules,
    textStyle: TextStyle,
    chapterAbsPath: String,
    extractionBasePath: String,
    density: Density,
    fontFamilyMap: Map<String, FontFamily>,
    constraints: Constraints,
    imageDimensionsCache: Map<String, Pair<Float, Float>> = emptyMap(),
    mathSvgCache: Map<String, String> = emptyMap(),
    resourceResolver: HtmlResourceResolver = NoOpHtmlResourceResolver,
    fontFamilyLoader: HtmlFontFamilyLoader = NoOpHtmlFontFamilyLoader,
    adaptThemeColors: Boolean = false, legacyQuotes: Boolean = false, bookLanguage: String = "",
    sourceMap: HtmlSourceMap? = null,
    media: SourceMedia? = null,
    dark: Boolean = false, work: HtmlWork? = null
): List<SemanticBlock> {
    return SemanticHtmlParser(
        cssRules,
        textStyle,
        chapterAbsPath,
        extractionBasePath,
        density,
        fontFamilyMap,
        constraints,
        imageDimensionsCache,
        mathSvgCache,
        resourceResolver,
        fontFamilyLoader,
        adaptThemeColors, legacyQuotes, bookLanguage, sourceMap, work
    ).parse(html, media, dark).also { sourceMap?.finish(it) }
}

/**
 * A stateful parser that holds the context for a single HTML-to-SemanticBlock conversion.
 */
internal class SemanticHtmlParser(
    cssRules: OptimizedCssRules,
    private val textStyle: TextStyle,
    private val chapterAbsPath: String,
    private val extractionBasePath: String,
    private val density: Density,
    fontFamilyMap: Map<String, FontFamily>,
    private val constraints: Constraints,
    private val imageDimensionsCache: Map<String, Pair<Float, Float>>,
    private val mathSvgCache: Map<String, String>,
    private val resourceResolver: HtmlResourceResolver,
    private val fontFamilyLoader: HtmlFontFamilyLoader,
    private val adaptThemeColors: Boolean, private val legacyQuotes: Boolean, private val bookLanguage: String,
    private val sourceMap: HtmlSourceMap?, private val work: HtmlWork? = null
) {
    private val semanticBlockDescendantCache = IdentityHashMap<Element, Boolean>()
    private val matchedRulesCache = IdentityHashMap<Element, MutableMap<String, List<CssRule>>>()
    private val unsupportedSelectorCache = HashMap<String, Boolean>()
    private val compiledSelectorCache = HashMap<String, Evaluator>()
    private val cfiPaths = HtmlCfiPaths()
    private var combinedRules: OptimizedCssRules = cssRules
    private var sortedRuleBuckets: SortedCssRuleBuckets = cssRules.sortedForMatching()
    private val currentFontFamilyMap: MutableMap<String, FontFamily> = fontFamilyMap.toMutableMap()
    private val prepared = IdentityHashMap<Element, List<SemanticTextChunk>>()
    private var quoteDepth = CssQuoteDepth()

    private fun prepareParagraphs(elements: List<Element>, parent: CssStyle, link: String?):
        java.util.concurrent.Callable<SemanticHtmlParser>? {
        if (elements.isEmpty()) return null
        val worker = SemanticHtmlParser(combinedRules, textStyle, chapterAbsPath, extractionBasePath,
            density, currentFontFamilyMap, constraints, imageDimensionsCache, mathSvgCache,
            resourceResolver, fontFamilyLoader, adaptThemeColors, legacyQuotes, bookLanguage, sourceMap?.fork())
        val inputs = elements.mapNotNull { p ->
            if (p.hasSemanticBlockDescendant() || p.hasClass("hymn-score-canvas")) return@mapNotNull null
            val style = childStyle(p, parent)
            if (style.display == "none" || style.display == "flex") return@mapNotNull null
            // Jsoup selectors may consult siblings and populate shared ancestor caches.
            for (node in p.getAllElements()) {
                for (pseudo in listOf(null, "before", "after", "first-letter")) rulesForElement(node, pseudo)
                worker.matchedRulesCache[node] = matchedRulesCache.getValue(node).toMutableMap()
            }
            p to style.withResolvedBlockResources()
        }
        if (inputs.isEmpty()) return null
        return java.util.concurrent.Callable {
            for ((p, style) in inputs) {
                val chunks = worker.buildSemanticTextAndSpanChunksFromNodes(
                    p.childNodes(), style, p, p.linkHrefOrNull() ?: link)
                // A paragraph leaving an open quotation must advance the real
                // document counter. Replay it in order instead of committing it.
                if (worker.quoteDepth.atRoot) worker.prepared[p] = chunks
                else worker.quoteDepth = CssQuoteDepth()
            }
            worker
        }
    }

    private fun acceptParagraphs(worker: SemanticHtmlParser) {
        prepared.putAll(worker.prepared)
        if (sourceMap != null) sourceMap.accept(requireNotNull(worker.sourceMap))
    }
    private val languages = QuoteLanguages(legacyQuotes, bookLanguage)
    private var nextBlockIndex = 0

    fun parse(html: String, media: SourceMedia? = null, dark: Boolean = false): List<SemanticBlock> {
        val document = parseBookHtml(html, chapterAbsPath)
        val inlineCssContent = document.head().getElementsByTag("style").joinToString(separator = "\n") { it.data() }

        if (inlineCssContent.isNotBlank()) {
            HtmlParserLog.d("Found inline <style> content in $chapterAbsPath. Parsing...")
            val inlineParseResult = CssParser.parse(
                cssContent = inlineCssContent,
                cssPath = chapterAbsPath,
                baseFontSizeSp = textStyle.fontSize.value,
                density = density.density,
                constraints = constraints,
                isDarkTheme = dark, media = media,
                adaptThemeColors = adaptThemeColors
            )

            if (inlineParseResult.fontFaces.isNotEmpty()) {
                val newFonts = fontFamilyLoader.load(inlineParseResult.fontFaces, extractionBasePath)
                if (newFonts.isNotEmpty()) {
                    currentFontFamilyMap.putAll(newFonts)
                }
            }
            combinedRules = combinedRules.merge(inlineParseResult.rules)
            sortedRuleBuckets = combinedRules.sortedForMatching()
            matchedRulesCache.clear()
        }

        document.select("script, style, noscript, template").remove()

        sourceMap?.begin(document.body())
        return emit(document)
    }

    internal fun emit(document: org.jsoup.nodes.Document): List<SemanticBlock> {
        val body = document.body()
        return parseContainer(
            body,
            getElementStyle(body).withRootQuotes { getElementStyle(document.child(0)) }
                .resolveFontSizeAgainst(CssStyle(fontSize = textStyle.fontSize))
                .withResolvedFontFamily()
        )
    }

    // The cascade already carries ancestor declarations. An unstyled block
    // uses the reader's leading, never the leading of the previous sibling.
    private fun lineHeightAnnotated(style: CssStyle): CssStyle =
        style.withPublicationLineHeight(textStyle.lineHeight, textStyle.fontSize)

    private fun Element.getCfiPath(): String = cfiPaths.path(this)

    private inline fun Element.anyChildElement(predicate: (Element) -> Boolean): Boolean {
        childNodes().forEach { child ->
            if (child is Element && predicate(child)) {
                return true
            }
        }
        return false
    }

    private fun Element.hasSemanticBlockDescendant(): Boolean {
        semanticBlockDescendantCache[this]?.let { return it }

        if (anyChildElement { child -> child.tagName().lowercase() in semanticBlockDescendantTags && !child.isInlineMathSpan() }) {
            semanticBlockDescendantCache[this] = true
            return true
        }

        val stack = ArrayDeque<Element>()
        stack.add(this)
        val expanded = IdentityHashMap<Element, Boolean>()

        while (stack.isNotEmpty()) {
            val current = stack.peekLast() ?: continue
            if (semanticBlockDescendantCache.containsKey(current)) {
                stack.removeLast()
                continue
            }

            if (expanded.put(current, true) == null) {
                current.childNodes().forEach { child ->
                    if (child is Element && !semanticBlockDescendantCache.containsKey(child)) {
                        stack.add(child)
                    }
                }
                continue
            }

            stack.removeLast()
            val hasSemanticDescendant = current.anyChildElement { child ->
                (child.tagName().lowercase() in semanticBlockDescendantTags && !child.isInlineMathSpan()) ||
                        semanticBlockDescendantCache[child] == true
            }
            semanticBlockDescendantCache[current] = hasSemanticDescendant
        }

        return semanticBlockDescendantCache[this] == true
    }

    /**
     * An inline element that the stylesheet promotes to a block box. Browsers
     * break the line before and after such a box, but this engine renders the
     * heading or paragraph it lives in as a single run, so the break has to be
     * written into the text. Block *tags* never reach here (they are parsed as
     * blocks), and `inline-block`/`inline-flex` stay on the line by definition.
     */
    private fun isBlockBreakingInlineElement(element: Element, inheritedStyle: CssStyle): Boolean {
        if (element.isBlock || element.tagName().lowercase() in nonRenderableHtmlTags) return false
        val display = getElementStyle(element, inheritedStyle.customProperties).display
        return display?.trim()?.lowercase() in blockBreakingInlineDisplays
    }

    /**
     * Cheap guard before computing an inline element's style: only a rule or an
     * inline style that declares `display` can promote it to a block box. Rules
     * are cached per element, so ordinary inline runs cost one lookup here.
     */
    private fun Element.mayDeclareDisplay(): Boolean {
        if (isBlock) return false
        if (attr("style").contains("display", ignoreCase = true)) return true
        return rulesForElement(this).any { rule -> rule.style.blockStyle.display != null }
    }

    private fun Element.isEffectivelySemanticBlock(): Boolean {
        if (isInlineMathSpan()) return false
        val tagName = tagName().lowercase()
        if (tagName in nonRenderableHtmlTags) return false
        return isBlock ||
                tagName in forcedStandaloneSemanticTags ||
                (!isBlock && hasSemanticBlockDescendant())
    }

    /** Inline math spans (`span.math-inline` from md4c `$...$`) ride inside paragraph text. */
    private fun Element.isInlineMathSpan(): Boolean {
        return tagName().lowercase() == "span" && "math-inline" in classNames()
    }

    private tailrec fun parseNodeToSemanticBlocks(
        element: Element,
        inheritedStyle: CssStyle,
        inheritedLinkHref: String? = null,
        wrapperId: String? = null
    ): List<SemanticBlock> {
        val style = childStyle(element, inheritedStyle)
        if (style.display == "none") return emptyList()

        val linkHref = element.linkHrefOrNull() ?: inheritedLinkHref
        val resolved = style.withResolvedBlockResources()
        // A chain of inline wrappers around a standalone object can be hundreds of
        // levels deep. Resolve each style and link, but skip the otherwise empty
        // container frame. Leave the DOM intact for selectors and source paths.
        if (!element.isBlock && element.normalName() !in forcedStandaloneSemanticTags &&
            element.childNodeSize() == 1 && resolved.blockStyle.display != "flex" &&
            !element.hasClass("hymn-score-canvas") && element.hasSemanticBlockDescendant()
        ) {
            val child = element.childNode(0) as? Element
            if (child != null && child.isEffectivelySemanticBlock() &&
                getPseudoElementStyle(element, "before", resolved).content == null &&
                getPseudoElementStyle(element, "after", resolved).content == null
            ) {
                val nearestId = element.id().takeIf { it.isNotBlank() } ?: wrapperId
                return parseNodeToSemanticBlocks(child, resolved, linkHref, nearestId)
            }
        }

        val blocks = elementToSemanticBlocks(element, resolved, linkHref)
        if (sourceMap != null && element.normalName() in setOf("img", "math-placeholder", "svg")) {
            blocks.singleOrNull()?.let { sourceMap.bindObject(element, it) }
        }
        return blocks.inheritElementId(wrapperId)
    }

    private fun List<SemanticBlock>.inheritElementId(id: String?): List<SemanticBlock> {
        if (id == null || isEmpty() || first().elementId != null) return this
        return listOf(first().withElementId(id)) + drop(1)
    }

    private fun childStyle(element: Element, inheritedStyle: CssStyle): CssStyle {
        // Keywords are resolved before the inheritance merge below, so
        // `color: inherit` cancels an author color instead of inheriting it as
        // a literal value.
        val elementOwnStyle = getElementStyle(element, inheritedStyle.customProperties)
            .resolveCssWideKeywords(inheritedStyle)
        val finalBlockStyle = elementOwnStyle.blockStyle.copy(
            listStyleType = elementOwnStyle.blockStyle.listStyleType ?: inheritedStyle.blockStyle.listStyleType,
            listStyleImage = elementOwnStyle.blockStyle.listStyleImage ?: inheritedStyle.blockStyle.listStyleImage,
            visibility = elementOwnStyle.blockStyle.visibility ?: inheritedStyle.blockStyle.visibility
        )

        return elementOwnStyle.copy(
            spanStyle = inheritedStyle.spanStyle.merge(elementOwnStyle.spanStyle),
            paragraphStyle = inheritedStyle.paragraphStyle.merge(elementOwnStyle.paragraphStyle),
            blockStyle = finalBlockStyle,
            fontFamilies = elementOwnStyle.fontFamilies.ifEmpty { inheritedStyle.fontFamilies },
            fontSize = if (elementOwnStyle.fontSize.isSpecified) elementOwnStyle.fontSize else inheritedStyle.fontSize,
            textTransform = elementOwnStyle.textTransform ?: inheritedStyle.textTransform,
            hyphens = elementOwnStyle.hyphens ?: inheritedStyle.hyphens,
            fontVariantNumeric = elementOwnStyle.fontVariantNumeric ?: inheritedStyle.fontVariantNumeric,
            textEmphasis = elementOwnStyle.textEmphasis ?: inheritedStyle.textEmphasis,
            whiteSpace = elementOwnStyle.whiteSpace ?: inheritedStyle.whiteSpace,
            // CSS-inherited properties browsers propagate from ancestors
            // (body/html writing modes, word breaking, word spacing). Without
            // these, vertical chapters lose their mode on plain paragraphs
            // and paginate/render as horizontal fallbacks.
            writingMode = elementOwnStyle.writingMode ?: inheritedStyle.writingMode,
            wordBreak = elementOwnStyle.wordBreak ?: inheritedStyle.wordBreak,
            quotes = elementOwnStyle.quotes ?: inheritedStyle.quotes,
            wordSpacing = if (elementOwnStyle.wordSpacing.isSpecified) {
                elementOwnStyle.wordSpacing
            } else {
                inheritedStyle.wordSpacing
            },
            customProperties = inheritedStyle.customProperties + elementOwnStyle.customProperties
        ).resolveFontSizeAgainst(inheritedStyle).withResolvedFontFamily()
    }

    private fun CssRule.matchesElement(element: Element, pseudoElement: String? = null): Boolean {
        if (element.tagName().lowercase() in nonRenderableHtmlTags) return false
        if (this.pseudoElement != pseudoElement) return false
        if (unsupportedSelectorCache.getOrPut(selector.selector) {
                selector.selector.hasUnsupportedPseudoElement()
            }
        ) return false
        // The compiled evaluator is cached per selector: QueryParser.parse re-lexes the selector
        // and allocates a new evaluator tree on every call, which dominated parse time on large
        // chapters because this check runs per element × candidate rule.
        val evaluator = try {
            compiledSelectorCache.getOrPut(selector.selector) { QueryParser.parse(selector.selector) }
        } catch (e: Selector.SelectorParseException) {
            HtmlParserLog.w(e, "Jsoup failed to parse selector '${selector.selector}'.")
            return false
        }
        return element.`is`(evaluator)
    }

    private fun rulesForElement(element: Element, pseudoElement: String? = null): List<CssRule> {
        val cacheKey = pseudoElement ?: NULL_PSEUDO_ELEMENT_CACHE_KEY
        matchedRulesCache[element]?.get(cacheKey)?.let { return it }

        val matchedRules = rulesLikelyToMatch(element).filter { it.matchesElement(element, pseudoElement) }
        matchedRulesCache.getOrPut(element) { mutableMapOf() }[cacheKey] = matchedRules
        return matchedRules
    }

    private fun rulesLikelyToMatch(element: Element): List<CssRule> {
        val tagName = element.tagName().lowercase()
        val candidateBuckets = ArrayList<List<CssRule>>(element.classNames().size + 3)
        sortedRuleBuckets.byTag[tagName]?.let(candidateBuckets::add)
        // HTML class names are case-insensitive, and this stylesheet is authored in
        // lowercase (user-agent `strong`, book `.noindent`): a document written
        // `class="NoIndent"` matched no bucket and silently dropped the rule.
        element.classNames().forEach { className ->
            sortedRuleBuckets.byClass[className.lowercase()]?.let(candidateBuckets::add)
        }
        element.id().takeIf { it.isNotBlank() }?.let { id ->
            sortedRuleBuckets.byId[id]?.let(candidateBuckets::add)
        }
        if (sortedRuleBuckets.otherComplex.isNotEmpty()) {
            candidateBuckets += sortedRuleBuckets.otherComplex
        }
        return mergeCssRuleBuckets(candidateBuckets)
    }

    private fun getElementStyle(
        element: Element,
        inheritedCustomProperties: Map<String, String> = emptyMap(),
        authoredOnly: Boolean = false
    ): CssStyle {
        val baseStyle = rulesForElement(element).fold(CssStyle(customProperties = inheritedCustomProperties)) { acc, rule ->
            if (authoredOnly && rule.isUserAgent) acc else acc.merge(rule.style)
        }
        var elementStyle = baseStyle
        val inlineStyleAttribute = element.attr("style")
        if (inlineStyleAttribute.isNotBlank()) {
            val inlineStyle = CssParser.parseProperties(
                inlineStyleAttribute,
                textStyle.fontSize.value,
                density.density,
                constraints,
                onlyImportant = false,
                isDarkTheme = false,
                adaptThemeColors = adaptThemeColors,
                inheritedCustomProperties = elementStyle.customProperties
            )
            elementStyle = elementStyle.merge(inlineStyle)
            val inlineImportantStyle = CssParser.parseProperties(
                inlineStyleAttribute,
                textStyle.fontSize.value,
                density.density,
                constraints,
                onlyImportant = true,
                isDarkTheme = false,
                adaptThemeColors = adaptThemeColors,
                inheritedCustomProperties = elementStyle.customProperties
            )
            elementStyle = elementStyle.merge(inlineImportantStyle)
        }

        element.attr("align").takeIf { it.isNotBlank() }?.let { align ->
            val textAlign = when (align.lowercase()) {
                "center" -> TextAlign.Center; "right" -> TextAlign.End
                "justify" -> TextAlign.Justify; "left" -> TextAlign.Start
                else -> null
            }
            if (textAlign != null) {
                elementStyle = elementStyle.merge(CssStyle(paragraphStyle = ParagraphStyle(textAlign = textAlign)))
            }
        }
        return elementStyle
    }

    private fun getPseudoElementStyle(
        element: Element,
        pseudoElement: String,
        inheritedStyle: CssStyle
    ): CssStyle {
        val defaults = if (!legacyQuotes && element.normalName() == "q") defaultQuoteStyle(pseudoElement) else emptyPseudoStyle
        val pseudoStyle = rulesForElement(element, pseudoElement).fold(defaults) { acc, rule ->
            acc.merge(rule.style)
        }
        return inheritedStyle.pseudoInheritedBase().merge(pseudoStyle)
            .resolveCssWideKeywords(inheritedStyle)
            .withResolvedFontFamily()
    }

    /**
     * The style a box hands to the content it lays out. A box paints its own
     * background, borders, padding, margin and explicit sizes, so children must
     * not paint them a second time. Book CSS relies on this: a bubble inside a
     * window is transparent unless it declares its own background.
     */
    private fun CssStyle.withoutOwnBoxModel(): CssStyle = copy(
        blockStyle = blockStyle.copy(
            backgroundColor = Color.Unspecified,
            borderTop = null,
            borderRight = null,
            borderBottom = null,
            borderLeft = null,
            borderTopLeftRadius = 0.dp,
            borderTopRightRadius = 0.dp,
            borderBottomRightRadius = 0.dp,
            borderBottomLeftRadius = 0.dp,
            padding = BoxBorders(),
            margin = BoxBorders(),
            width = Dp.Unspecified,
            maxWidth = Dp.Unspecified,
            height = Dp.Unspecified,
            minWidth = Dp.Unspecified,
            minHeight = Dp.Unspecified,
            maxHeight = Dp.Unspecified
        )
    )

    /**
     * Base for a pseudo-element: it inherits the element's inherited properties
     * but owns its box. `display` and box properties are not inherited, and the
     * pseudo's own `display` initial value is `inline`, so the element's box must
     * be cleared instead of leaking into generated content.
     */
    private fun CssStyle.pseudoInheritedBase(): CssStyle =
        withoutOwnBoxModel().copy(
            display = null,
            blockStyle = blockStyle.copy(display = null, position = null, float = null, clear = null)
        )

    private fun CssStyle.withResolvedFontFamily(): CssStyle {
        if (spanStyle.fontFamily != null) return this
        val resolvedFontFamily = fontFamilies.asSequence()
            .mapNotNull { name ->
                val normalized = name.trim().lowercase()
                currentFontFamilyMap[normalized] ?: FontFamilyMapper.nameToFontFamily(normalized)
            }
            .firstOrNull()
            ?: return this
        return copy(spanStyle = spanStyle.copy(fontFamily = resolvedFontFamily))
    }

    /**
     * EPUB-specified `<rt>` font size as a fraction of the ruby base size.
     * Browsers honor author `rt` sizing; when the author specifies nothing
     * (or nothing resolvable) this returns null so renderers fall back to the
     * browser default scale instead of guessing.
     */
    private fun readingScaleForRt(rtOwnStyle: CssStyle, rubyStyle: CssStyle): Float? {
        if (!rtOwnStyle.fontSize.isSpecified) return null
        val resolved = rubyStyle.merge(rtOwnStyle).resolveFontSizeAgainst(rubyStyle)
        val rtSize = resolved.fontSize.takeIf { it.isSpecified && it.type != TextUnitType.Em }
            ?: return null
        val baseSize = rubyStyle.fontSize.takeIf { it.isSpecified && it.type != TextUnitType.Em }
            ?: textStyle.fontSize
        if (!baseSize.isSpecified || baseSize.value <= 0f) return null
        return (rtSize.value / baseSize.value).takeIf { it.isFinite() && it > 0f }
    }

    private fun CssStyle.resolveFontSizeAgainst(parent: CssStyle): CssStyle {
        val size = when {
            !fontSize.isSpecified -> parent.fontSize
            fontSize.type != TextUnitType.Em -> fontSize
            else -> {
                val parentSize = parent.fontSize.takeIf { it.isSpecified && it.type != TextUnitType.Em }
                    ?: textStyle.fontSize
                (parentSize.value * fontSize.value).sp
            }
        }
        // Preserve the publication's ratio before descendants resize their text.
        // A 12px caption on 15px lines needs 1.25em even on a 24sp reader base.
        val leading = paragraphStyle.lineHeight
        var paragraph = paragraphStyle
        if (size.type == TextUnitType.Sp && size.value > 0f) {
            if (leading.type == TextUnitType.Sp) {
                paragraph = paragraph.copy(lineHeight = (leading.value / size.value).em)
            }
            // Compose measures em indents against the base style, before the paragraph's
            // font-size span. Resolve here so descendants inherit a length, not a ratio.
            // Negative indents are already constrained against the base-sized padding.
            val indent = paragraph.textIndent
            if (indent != null) {
                fun TextUnit.resolveIndent() =
                    if (isEm && value > 0f) (value * size.value).sp else this
                val first = indent.firstLine.resolveIndent()
                val rest = indent.restLine.resolveIndent()
                if (first != indent.firstLine || rest != indent.restLine) {
                    paragraph = paragraph.copy(textIndent = indent.copy(firstLine = first, restLine = rest))
                }
            }
        }
        return if (size == fontSize && paragraph === paragraphStyle) this
            else copy(fontSize = size, paragraphStyle = paragraph)
    }

    private fun firstCssUrl(value: String): String? {
        return cssUrlRegex.find(value)?.groupValues?.getOrNull(2)?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun CssStyle.withResolvedBlockResources(): CssStyle {
        val resolvedBackgroundImage = blockStyle.backgroundImage?.let { raw ->
            val url = firstCssUrl(raw) ?: raw.takeIf { !it.contains("(") } ?: return@let raw
            resolveImagePath(url) ?: raw
        }
        return if (resolvedBackgroundImage == blockStyle.backgroundImage) {
            this
        } else {
            copy(blockStyle = blockStyle.copy(backgroundImage = resolvedBackgroundImage))
        }
    }

    private fun elementToSemanticBlocks(
        element: Element,
        elementStyle: CssStyle,
        inheritedLinkHref: String?
    ): List<SemanticBlock> {
        val elementId = element.id().ifBlank { null }
        val cfi = element.getCfiPath()

        // Byzantine chant EPUBs commonly encode every syllable as an inline grid whose
        // first row is a neume and whose second row is its lyric. Flattening the nested
        // divs destroys that relationship, so retain it as two nested native flex
        // containers. The renderer recognizes the private display markers and lays the
        // outer container out as a wrapping flow of atomic, vertically stacked units.
        if (element.hasClass("hymn-score-canvas") && element.directChantUnits().isNotEmpty()) {
            return listOf(parseChantScore(element, elementStyle, inheritedLinkHref, elementId, cfi))
        }

        if (element.tagName().equals("br", ignoreCase = true)) {
            return listOf(SemanticSpacer(style = elementStyle, elementId = elementId, cfi = cfi, isExplicitLineBreak = true, blockIndex = nextBlockIndex++))
        }

        if (elementStyle.blockStyle.display == "flex") {
            // Reuse the container walker so anonymous text items and generated
            // content survive; flex children must not repaint the container box.
            val children = parseContainer(element, elementStyle.withoutOwnBoxModel(), inheritedLinkHref)
            return listOf(SemanticFlexContainer(children, elementStyle, elementId, cfi, blockIndex = nextBlockIndex++))
        }

        val result = when (val tagName = element.tagName().lowercase()) {
            "div", "header", "section", "article", "aside", "main", "footer", "nav", "figure",
            "blockquote", "address" -> {
                if (hasOwnBoxStyles(elementStyle)) {
                    val children = parseContainer(element, elementStyle.withoutOwnBoxModel(), inheritedLinkHref)
                    listOf(SemanticFlexContainer(children, elementStyle, elementId, cfi, blockIndex = nextBlockIndex++))
                } else {
                    val children = parseContainer(element, elementStyle, inheritedLinkHref)
                    foldMissingFigureContainer(element, elementStyle, elementId, cfi, children)
                        ?: children
                }
            }

            "svg" -> parseSvgElementToSemantic(element, elementStyle)?.let { listOf(it) } ?: emptyList()
            "table" -> parseTableElementToSemantic(element, elementStyle, inheritedLinkHref)?.let { listOf(it) } ?: emptyList()
            "math-placeholder" -> parseMathPlaceholderToSemantic(element, elementStyle)
            "img" -> parseImageElementToSemantic(element, elementStyle)?.let { listOf(it) } ?: emptyList()
            "p" -> {
                if (element.hasSemanticBlockDescendant()) {
                    val parts = parseContainer(element, elementStyle, inheritedLinkHref)
                    imageParagraphSpacing(element, elementStyle, parts) ?: markParagraphInitial(element, parts) ?: parts
                } else {
                    textElementToSemanticParagraphs(element, elementStyle, inheritedLinkHref)
                }
            }
            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                val hasNonTextChildren = element.hasSemanticBlockDescendant()
                if (hasNonTextChildren) {
                    val level = tagName.substring(1).toIntOrNull() ?: 1
                    val fontSizeMultiplier = when (level) {
                        1 -> 1.5f; 2 -> 1.4f; 3 -> 1.3f; 4 -> 1.2f; 5 -> 1.1f; else -> 1.0f
                    }
                    val headerStyle = elementStyle.copy(
                        spanStyle = elementStyle.spanStyle.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = (textStyle.fontSize.value * fontSizeMultiplier).sp
                        )
                    )

                    if (hasOwnBoxStyles(headerStyle)) {
                        val children = parseContainer(element, headerStyle.withoutOwnBoxModel(), inheritedLinkHref)
                        // A linked chapter banner still lives in its heading's box. Replace
                        // the base-font estimate here, before pagination collapses that box's
                        // margin onto the next paragraph. The image owns no part of that gap.
                        val boxStyle = if (children.singleOrNull() is SemanticImage &&
                            headerStyle.fontSize.type == TextUnitType.Sp &&
                            (headerStyle.marginTopEm != null || headerStyle.marginBottomEm != null)
                        ) {
                            val box = headerStyle.blockStyle
                            val em = headerStyle.fontSize.value
                            headerStyle.copy(blockStyle = box.copy(margin = box.margin.copy(
                                top = headerStyle.marginTopEm?.let { (it * em).dp } ?: box.margin.top,
                                bottom = headerStyle.marginBottomEm?.let { (it * em).dp } ?: box.margin.bottom
                            )))
                        } else headerStyle
                        val image = children.singleOrNull() as? SemanticImage
                        val finalStyle = if (image == null) boxStyle else imageHeadingLine(boxStyle, image.style)
                        listOf(SemanticFlexContainer(children, finalStyle, elementId, cfi, blockIndex = nextBlockIndex++))
                    } else {
                        parseContainer(element, headerStyle, inheritedLinkHref)
                    }
                } else {
                    val (text, spans, rubies) = buildSemanticTextAndSpans(element, elementStyle, inheritedLinkHref)
                    if (text.isNotBlank()) {
                        val level = tagName.substring(1).toIntOrNull() ?: 1
                        listOf(SemanticHeader(level, text, spans, lineHeightAnnotated(elementStyle), elementId, cfi, blockIndex = nextBlockIndex++, rubies = rubies))
                    } else emptyList()
                }
            }
            "hr" -> listOf(SemanticSpacer(style = elementStyle, elementId = elementId, cfi = cfi, blockIndex = nextBlockIndex++))
            "ul", "ol" -> parseListElementToSemantic(element, elementStyle, inheritedLinkHref)
            else -> {
                val hasBlockDescendant = !element.isBlock && element.hasSemanticBlockDescendant()
                if (element.isBlock || hasBlockDescendant) {
                    parseContainer(element, elementStyle, inheritedLinkHref)
                } else {
                    val (text, spans, rubies) = buildSemanticTextAndSpans(element, elementStyle, inheritedLinkHref)
                    if (text.isNotBlank()) {
                        listOf(SemanticParagraph(text, spans, lineHeightAnnotated(elementStyle), elementId, cfi, blockIndex = nextBlockIndex++, rubies = rubies))
                    } else emptyList()
                }
            }
        }

        return result.inheritElementId(elementId)
    }

    private fun parseChantScore(
        score: Element,
        scoreStyle: CssStyle,
        inheritedLinkHref: String?,
        elementId: String?,
        cfi: String
    ): SemanticFlexContainer {
        fun parseUnit(unit: Element): SemanticFlexContainer {
            val unitStyle = getElementStyle(unit, scoreStyle.customProperties)
            val inheritedUnitStyle = scoreStyle.merge(unitStyle)
                .resolveFontSizeAgainst(scoreStyle)
                .withResolvedFontFamily()
            val rows = listOfNotNull(
                unit.children().firstOrNull { it.hasClass("neume-slot") && it.hasClass("dichrom-neumes") }
                    ?: unit.children().firstOrNull { it.hasClass("neume-slot") },
                unit.children().firstOrNull { it.hasClass("lyric-slot") }
            ).flatMap { row ->
                var rowStyle = inheritedUnitStyle.merge(
                    getElementStyle(row, inheritedUnitStyle.customProperties)
                ).resolveFontSizeAgainst(inheritedUnitStyle).withResolvedFontFamily()
                if (row.hasClass("dichrom-neumes")) {
                    rowStyle = rowStyle.copy(
                        display = "block",
                        blockStyle = rowStyle.blockStyle.copy(display = "block")
                    )
                }
                textElementToSemanticParagraphs(row, rowStyle, inheritedLinkHref)
            }
            val underlineBefore = unit.children().any { it.hasClass("pre-underscore") && it.hasClass("activated") }
            val underlineAfter = unit.children().any { it.hasClass("post-underscore") && it.hasClass("activated") }
            return SemanticFlexContainer(
                children = rows,
                style = inheritedUnitStyle.copy(
                    blockStyle = inheritedUnitStyle.blockStyle.copy(
                        display = buildString {
                            append("reader-chant-unit")
                            if (underlineBefore) append(":before")
                            if (underlineAfter) append(":after")
                        },
                        flexDirection = "column"
                    )
                ),
                elementId = unit.id().ifBlank { null },
                cfi = unit.getCfiPath(),
                blockIndex = nextBlockIndex++
            )
        }
        val units = score.children().flatMap { child ->
            when {
                child.hasClass("drop-cap-visual") -> {
                    val dropCapStyle = scoreStyle.merge(getElementStyle(child, scoreStyle.customProperties))
                        .resolveFontSizeAgainst(scoreStyle)
                        .withResolvedFontFamily()
                    listOf(
                        SemanticFlexContainer(
                            children = textElementToSemanticParagraphs(child, dropCapStyle, inheritedLinkHref),
                            style = dropCapStyle.copy(
                                blockStyle = dropCapStyle.blockStyle.copy(display = "reader-chant-dropcap", flexDirection = "column")
                            ),
                            elementId = child.id().ifBlank { null },
                            cfi = child.getCfiPath(),
                            blockIndex = nextBlockIndex++
                        )
                    )
                }
                child.hasClass("chant-unit") -> listOf(parseUnit(child))
                child.hasClass("non-breaking") -> {
                    val grouped = child.children().filter { it.hasClass("chant-unit") }.map(::parseUnit)
                    listOf(
                        SemanticFlexContainer(
                            children = grouped,
                            style = scoreStyle.copy(
                                blockStyle = scoreStyle.blockStyle.copy(
                                    display = "reader-chant-nonbreaking",
                                    flexDirection = "row",
                                    pageBreakInsideAvoid = true
                                )
                            ),
                            elementId = child.id().ifBlank { null },
                            cfi = child.getCfiPath(),
                            blockIndex = nextBlockIndex++
                        )
                    )
                }
                else -> emptyList()
            }
        }
        return SemanticFlexContainer(
            children = units,
            style = scoreStyle.copy(
                blockStyle = scoreStyle.blockStyle.copy(
                    display = "reader-chant-flow",
                    flexDirection = "row",
                    pageBreakInsideAvoid = false
                )
            ),
            elementId = elementId,
            cfi = cfi,
            blockIndex = nextBlockIndex++
        )
    }

    private fun Element.directChantUnits(): List<Element> = children().flatMap { child ->
        when {
            child.hasClass("chant-unit") -> listOf(child)
            child.hasClass("non-breaking") -> child.children().filter { it.hasClass("chant-unit") }
            else -> emptyList()
        }
    }

    private fun textElementToSemanticParagraphs(
        element: Element,
        style: CssStyle,
        inheritedLinkHref: String?
    ): List<SemanticBlock> {
        val textChunks = prepared.remove(element)?.takeIf { quoteDepth.atRoot }
            ?: buildSemanticTextAndSpanChunksFromNodes(
                nodes = element.childNodes(),
                rootStyle = style,
                rootElement = element,
                inheritedLinkHref = inheritedLinkHref
            )
        val elementId = element.id().ifBlank { null }
        val cfi = element.getCfiPath()
        return textChunks.mapIndexedNotNull { chunkIndex, chunk ->
            if (chunk.text.isBlank()) {
                null
            } else {
                SemanticParagraph(
                    text = chunk.text,
                    spans = chunk.spans,
                    style = lineHeightAnnotated(style),
                    elementId = elementId.takeIf { chunkIndex == 0 },
                    cfi = cfi,
                    startCharOffsetInSource = chunk.startCharOffsetInSource,
                    blockIndex = nextBlockIndex++,
                    rubies = chunk.rubies
                )
            }
        }
    }

    /** Container display values that make `::before`/`::after` generate their own block. */
    private val blockLevelPseudoDisplays = setOf("block", "flex", "grid", "table", "list-item", "flow-root")

    private fun CssStyle.isBlockLevelPseudoDisplay(): Boolean =
        display?.trim()?.lowercase() in blockLevelPseudoDisplays

    /** Materializes the text of a block-level pseudo-element at its position in document order. */
    private fun generatedPseudoText(element: Element, pseudoStyle: CssStyle): String? {
        if (pseudoStyle.content == null || pseudoStyle.display == "none") return null
        val raw = materializeCssGeneratedContent(pseudoStyle.content, quoteDepth, languages.pairs(pseudoStyle, element)) { attribute ->
            element.attr(attribute).ifBlank { null }
        } ?: return null
        val collapsed = when (pseudoStyle.whiteSpace) {
            "pre", "pre-wrap", "break-spaces" -> raw
            else -> raw.replace(whiteSpaceCollapseRegex, " ")
        }.trim()
        if (collapsed.isEmpty()) return null
        val transformed = when (pseudoStyle.textTransform) {
            "uppercase" -> collapsed.uppercase()
            "lowercase" -> collapsed.lowercase()
            "capitalize" -> collapsed.capitalizeWords()
            else -> collapsed
        }
        return transformed.takeIf { it.isNotBlank() }
    }

    private fun generatedPseudoParagraph(
        pseudoElement: String,
        text: String,
        pseudoStyle: CssStyle,
        inheritedStyle: CssStyle
    ): SemanticParagraph {
        val resolvedStyle = pseudoStyle.resolveFontSizeAgainst(inheritedStyle).withResolvedFontFamily()
        return SemanticParagraph(
            text = text,
            spans = listOf(
                SemanticSpan(
                    start = 0,
                    end = text.length,
                    style = resolvedStyle,
                    linkHref = null,
                    tag = "::$pseudoElement",
                    elementId = null
                )
            ),
            // Generated content is not part of the source text, so it carries no
            // element id or CFI: anchors keep pointing at the element's own text.
            style = lineHeightAnnotated(resolvedStyle),
            elementId = null,
            cfi = null,
            startCharOffsetInSource = 0,
            blockIndex = nextBlockIndex++
        )
    }

    private fun parseContainer(
        element: Element,
        style: CssStyle,
        inheritedLinkHref: String? = null
    ): List<SemanticBlock> {
        val children = mutableListOf<SemanticBlock>()
        val textNodesBuffer = mutableListOf<Node>()
        val linkHref = element.linkHrefOrNull() ?: inheritedLinkHref

        // Container ::before/::after were dropped entirely: only inline elements
        // and paragraph bodies emitted generated content. Block-level generated
        // text becomes its own block above the children; inline generated text
        // joins the first/last text run of the container.
        val before = getPseudoElementStyle(element, "before", style)
        val after = getPseudoElementStyle(element, "after", style)
        fun appendBlockPseudo(which: String, pseudo: CssStyle) {
            generatedPseudoText(element, pseudo)?.let { text ->
                sourceMap?.generated(element, which == "after", text)
                children.add(generatedPseudoParagraph(which, text, pseudo, style))
            }
        }
        if (before.isBlockLevelPseudoDisplay()) appendBlockPseudo("before", before)
        var attachInlineBefore = before.content != null && !before.isBlockLevelPseudoDisplay()
        val attachInlineAfter = after.content != null && !after.isBlockLevelPseudoDisplay()

        fun flushTextBuffer(
            attachGeneratedBefore: Boolean = false,
            attachGeneratedAfter: Boolean = false
        ) {
            if (textNodesBuffer.isEmpty() && !attachGeneratedBefore && !attachGeneratedAfter) return
            val textChunks = buildSemanticTextAndSpanChunksFromNodes(
                nodes = textNodesBuffer,
                rootStyle = style,
                rootElement = element.takeIf { attachGeneratedBefore || attachGeneratedAfter },
                inheritedLinkHref = linkHref,
                includeGeneratedBefore = attachGeneratedBefore,
                includeGeneratedAfter = attachGeneratedAfter
            )
            val containerElementId = element.id().ifBlank { null }
            val containerCfi = element.getCfiPath()
            textChunks.forEachIndexed { chunkIndex, chunk ->
                if (chunk.text.isBlank()) return@forEachIndexed

                children.add(
                    SemanticParagraph(
                        text = chunk.text,
                        spans = chunk.spans,
                        style = lineHeightAnnotated(style),
                        elementId = containerElementId.takeIf { chunkIndex == 0 },
                        cfi = containerCfi,
                        startCharOffsetInSource = chunk.startCharOffsetInSource,
                        blockIndex = nextBlockIndex++,
                        rubies = chunk.rubies
                    )
                )
            }
            textNodesBuffer.clear()
        }

        fun visit(node: Node) {
            if (node is Element) {
                // A stylesheet can promote an inline tag to a block box
                // (`blockquote cite { display: block }` in every Standard Ebooks
                // title, `<a style="display:block">` chapter links). Those carry
                // their own alignment and margins, so buffering their text into
                // the container's paragraph silently dropped the book's layout:
                // an epigraph's `cite` lost its right alignment.
                val isEffectivelyBlock = node.isEffectivelySemanticBlock() ||
                    (node.mayDeclareDisplay() && isBlockBreakingInlineElement(node, style))

                if (isEffectivelyBlock) {
                    flushTextBuffer(attachGeneratedBefore = attachInlineBefore)
                    attachInlineBefore = false
                    children.addAll(parseNodeToSemanticBlocks(node, style, linkHref))
                } else {
                    textNodesBuffer.add(node)
                }
            } else {
                textNodesBuffer.add(node)
            }
        }

        if (work == null) element.childNodes().forEach(::visit)
        else work.walk(element.childNodes(), { prepareParagraphs(it, style, linkHref) }, ::acceptParagraphs, ::visit)
        flushTextBuffer(attachGeneratedBefore = attachInlineBefore, attachGeneratedAfter = attachInlineAfter)
        if (after.isBlockLevelPseudoDisplay()) appendBlockPseudo("after", after)
        return children
    }

    private fun buildSemanticTextAndSpans(
        rootElement: Element,
        rootStyle: CssStyle,
        inheritedLinkHref: String? = null,
        excludedNodes: Set<Node> = emptySet()
    ): Triple<String, List<SemanticSpan>, List<SemanticRuby>> {
        val (text, spans, rubies) = buildSemanticTextAndSpansFromNodes(
            rootElement.childNodes(),
            rootStyle,
            rootElement,
            inheritedLinkHref,
            excludedNodes
        )
        return Triple(text, applyFirstLetterPseudoStyle(rootElement, rootStyle, text, spans), rubies)
    }

    /**
     * Applies `::first-letter` pseudo-element styling to the first non-whitespace grapheme.
     * CSS applies the pseudo element to the first letter including any preceding punctuation;
     * leading whitespace is skipped, matching the common browser behavior for indented text.
     */
    private fun applyFirstLetterPseudoStyle(
        element: Element?,
        inheritedStyle: CssStyle,
        text: String,
        spans: List<SemanticSpan>
    ): List<SemanticSpan> {
        if (element == null || text.isEmpty()) return spans
        if (rulesForElement(element, "first-letter").isEmpty()) return spans
        val styleStart = text.indexOfFirst { !it.isWhitespace() }
        if (styleStart < 0 || styleStart + 1 > text.length) return spans
        val firstLetterStyle = getPseudoElementStyle(element, "first-letter", inheritedStyle)

        val result = spans.toMutableList()
        val coveringIndex = result.indexOfFirst { it.start <= styleStart && it.end >= styleStart + 1 }
        if (coveringIndex >= 0) {
            val covering = result[coveringIndex]
            result[coveringIndex] = if (covering.end > styleStart + 1) {
                val head = covering.copy(
                    end = styleStart + 1,
                    style = covering.style.merge(firstLetterStyle)
                )
                val tail = covering.copy(start = styleStart + 1)
                result.add(coveringIndex + 1, tail)
                head
            } else {
                covering.copy(style = covering.style.merge(firstLetterStyle))
            }
        } else {
            result += SemanticSpan(
                start = styleStart,
                end = styleStart + 1,
                style = firstLetterStyle,
                tag = "::first-letter",
                elementId = element.id().ifBlank { null }
            )
        }
        return result
    }

    private fun buildSemanticTextAndSpansFromNodes(
        nodes: List<Node>,
        rootStyle: CssStyle,
        rootElement: Element? = null,
        inheritedLinkHref: String? = null,
        excludedNodes: Set<Node> = emptySet()
    ): Triple<String, List<SemanticSpan>, List<SemanticRuby>> {
        val chunks = buildSemanticTextAndSpanChunksFromNodes(
            nodes,
            rootStyle,
            rootElement,
            inheritedLinkHref,
            excludedNodes
        )
        val firstChunk = chunks.firstOrNull() ?: return Triple("", emptyList(), emptyList())
        return Triple(firstChunk.text, firstChunk.spans, firstChunk.rubies)
    }

    private fun buildSemanticTextAndSpanChunksFromNodes(
        nodes: List<Node>,
        rootStyle: CssStyle,
        rootElement: Element? = null,
        inheritedLinkHref: String? = null,
        excludedNodes: Set<Node> = emptySet(),
        includeGeneratedBefore: Boolean = true,
        includeGeneratedAfter: Boolean = true
    ): List<SemanticTextChunk> {
        val textBuilder = StringBuilder()
        val spans = mutableListOf<SemanticSpan>()
        val rubyRuns = mutableListOf<SemanticRuby>()
        val chunks = mutableListOf<SemanticTextChunk>()
        val trace = sourceMap?.Buffer()
        val activeSpans = mutableListOf<ActiveSemanticSpan>()
        var currentChunkStartOffset = 0

        fun addSpan(
            start: Int,
            end: Int,
            style: CssStyle,
            linkHref: String?,
            tag: String,
            elementId: String?,
            mathSvg: String? = null, noteReference: Boolean = false
        ) {
            if (start < end || elementId != null) {
                spans.add(
                    SemanticSpan(
                        start = start.coerceAtLeast(0),
                        end = end.coerceAtLeast(start),
                        style = style,
                        linkHref = linkHref,
                        tag = tag,
                        elementId = elementId,
                        mathSvg = mathSvg, noteReference = noteReference
                    )
                )
            }
        }

        fun trimTrailingWhitespace(
            text: String,
            sourceSpans: List<SemanticSpan>,
            sourceRubies: List<SemanticRuby>
        ): Triple<String, List<SemanticSpan>, List<SemanticRuby>> {
            var newLength = text.length
            while (newLength > 0 && text[newLength - 1].isWhitespace()) {
                newLength--
            }

            if (newLength == text.length) return Triple(text, sourceSpans.toList(), sourceRubies.toList())

            val adjustedSpans = sourceSpans.mapNotNull { span ->
                if (span.start >= newLength) {
                    null
                } else if (span.end > newLength) {
                    span.copy(end = newLength)
                } else {
                    span
                }
            }
            val adjustedRubies = sourceRubies.mapNotNull { ruby ->
                if (ruby.baseStart >= newLength) {
                    null
                } else if (ruby.baseEnd > newLength) {
                    ruby.copy(baseEnd = newLength)
                } else {
                    ruby
                }
            }
            return Triple(text.substring(0, newLength), adjustedSpans, adjustedRubies)
        }

        fun flushChunk(trimTrailing: Boolean) {
            if (textBuilder.isEmpty()) return

            activeSpans.forEach { active ->
                addSpan(
                    start = active.startInChunk,
                    end = textBuilder.length,
                    style = active.style,
                    linkHref = active.linkHref,
                    tag = active.tag,
                    elementId = active.elementId, noteReference = active.noteReference
                )
            }

            if (!inheritedLinkHref.isNullOrBlank()) {
                addSpan(
                    start = 0,
                    end = textBuilder.length,
                    style = rootStyle,
                    linkHref = inheritedLinkHref,
                    tag = "a",
                    elementId = rootElement?.id()?.ifBlank { null }
                )
            }

            val rawText = textBuilder.toString()
            val rawLength = rawText.length
            val (trimmedText, trimmedSpans, trimmedRubies) = if (trimTrailing) {
                trimTrailingWhitespace(rawText, spans, rubyRuns)
            } else {
                Triple(rawText, spans.toList(), rubyRuns.toList())
            }
            if (trimmedText.isNotBlank()) {
                chunks.add(
                    SemanticTextChunk(
                        text = trimmedText,
                        spans = trimmedSpans,
                        startCharOffsetInSource = currentChunkStartOffset,
                        rubies = trimmedRubies
                    )
                )
            }

            currentChunkStartOffset += rawLength
            textBuilder.clear()
            spans.clear()
            rubyRuns.clear()
            activeSpans.forEach { it.startInChunk = 0 }
        }

        fun appendText(text: String) {
            var offset = 0
            while (offset < text.length) {
                if (textBuilder.length >= MAX_SEMANTIC_TEXT_BLOCK_CHARS) {
                    flushChunk(trimTrailing = false)
                }
                val available = (MAX_SEMANTIC_TEXT_BLOCK_CHARS - textBuilder.length).coerceAtLeast(1)
                val end = (offset + available).coerceAtMost(text.length)
                textBuilder.append(text, offset, end)
                offset = end
                if (textBuilder.length >= MAX_SEMANTIC_TEXT_BLOCK_CHARS) {
                    flushChunk(trimTrailing = false)
                }
            }
        }

        /**
         * Starts a new line inside the run being built. Whitespace already at the
         * end of the buffer is dropped so a `<span style="display:block">`
         * that follows a space does not leave a trailing space on the previous
         * line; a newline is already a line break, so it is not doubled.
         */
        fun appendLineBreak() {
            while (textBuilder.isNotEmpty() && textBuilder.last().isWhitespace()) {
                textBuilder.setLength(textBuilder.length - 1)
            }
            trace?.clip(currentChunkStartOffset + textBuilder.length)
            if (textBuilder.isNotEmpty() && textBuilder.last() != '\n') textBuilder.append('\n')
        }

        fun appendTransformedText(rawText: String, style: CssStyle, node: Node, after: Boolean = false) {
            val left = currentChunkStartOffset + textBuilder.length
            val collapse = when (style.whiteSpace) {
                "pre", "pre-wrap", "break-spaces" -> null
                "pre-line" -> preLineWhiteSpaceCollapseRegex
                else -> whiteSpaceCollapseRegex
            }
            val normalizedText = collapse?.replace(rawText, " ") ?: rawText
            var start = 0
            while (start < normalizedText.length) {
                val end = (start + TEXT_APPEND_SLICE_CHARS).coerceAtMost(normalizedText.length)
                val normalizedSlice = buildString(end - start) {
                    for (i in start until end) {
                        append(if (normalizedText[i] == '\n' && style.whiteSpace !in listOf("pre", "pre-wrap", "pre-line", "break-spaces")) ' ' else normalizedText[i])
                    }
                }
                val transformedSlice = when (style.textTransform) {
                    "uppercase" -> normalizedSlice.uppercase()
                    "lowercase" -> normalizedSlice.lowercase()
                    "capitalize" -> normalizedSlice.capitalizeWords()
                    else -> normalizedSlice
                }
                appendText(transformedSlice)
                start = end
            }
            trace?.append(node, rawText, collapse, style.textTransform, left, currentChunkStartOffset + textBuilder.length, after)
        }

        fun appendGeneratedContent(element: Element, inheritedStyle: CssStyle, pseudoElement: String) {
            val generatedStyle = getPseudoElementStyle(element, pseudoElement, inheritedStyle)
            if (generatedStyle.content == null || generatedStyle.display == "none") return
            val text = materializeCssGeneratedContent(generatedStyle.content, quoteDepth, languages.pairs(generatedStyle, element)) { attribute ->
                element.attr(attribute).ifBlank { null }
            } ?: return
            val start = textBuilder.length
            appendTransformedText(text, generatedStyle, element, pseudoElement == "after")
            val end = textBuilder.length
            addSpan(start, end, generatedStyle, null, "::$pseudoElement", element.id().ifBlank { null })
        }

        fun appendInlineMathSpan(element: Element, inheritedStyle: CssStyle) {
            val svgContent = element.selectFirst("svg")?.outerHtml() ?: return
            if (textBuilder.length >= MAX_SEMANTIC_TEXT_BLOCK_CHARS) {
                flushChunk(trimTrailing = false)
            }
            val style = inheritedStyle
            val start = textBuilder.length
            appendText(MATH_PLACEHOLDER_CHAR)
            val end = textBuilder.length
            addSpan(
                start = start,
                end = end,
                style = style,
                linkHref = null,
                tag = "span.math",
                elementId = element.id().ifBlank { null },
                mathSvg = svgContent
            )
        }

        /**
         * Shared inline-element body: merges [element]'s style, pushes an
         * [ActiveSemanticSpan], recurses into children via [recurse] and pops
         * the span. Returns the appended text range, or null when empty.
         */
        fun processElementBody(
            element: Element,
            inheritedStyle: CssStyle,
            tag: String,
            newStyle: CssStyle,
            href: String?,
            elementId: String?,
            recurse: (Node, CssStyle) -> Unit
        ): IntRange? {
            val isNote = element.attr("epub:type").split(' ').contains("noteref") ||
                element.attr("role") == "doc-noteref" || element.hasClass("ltx_note_mark")
            val activeSpan = ActiveSemanticSpan(
                startInChunk = textBuilder.length,
                style = newStyle,
                linkHref = href, noteReference = isNote,
                tag = tag,
                elementId = elementId
            )
            activeSpans.add(activeSpan)
            appendGeneratedContent(element, newStyle, "before")
            element.childNodes().forEach { recurse(it, newStyle) }
            appendGeneratedContent(element, newStyle, "after")
            activeSpans.removeAt(activeSpans.lastIndex)
            val endIndex = textBuilder.length

            // Capture span if it has content OR if it has an ID (anchor)
            addSpan(
                start = activeSpan.startInChunk,
                end = endIndex,
                style = newStyle,
                linkHref = href, noteReference = isNote,
                tag = tag,
                elementId = elementId
            )
            return if (endIndex > activeSpan.startInChunk) {
                activeSpan.startInChunk until endIndex
            } else {
                null
            }
        }

        // Local mutual recursion needs one forward declaration.
        lateinit var processRubyFn: (Element, CssStyle) -> Unit

        fun processNode(node: Node, inheritedStyle: CssStyle) {
            if (node in excludedNodes) return
            when (node) {
                is TextNode -> {
                    appendTransformedText(node.wholeText, inheritedStyle, node)
                }
                is Element -> {
                    val tagName = node.tagName().lowercase()
                    if (tagName == "br") {
                        appendText("\n"); return
                    }
                    // An inline element promoted to a block box breaks the line
                    // before and after itself (CSS 2.1 anonymous block boxes).
                    // Books split a heading into `<span class="ti-first">` /
                    // `<span class="ti-second">` blocks to get two lines, so
                    // without this the parts join into one run.
                    if (isBlockBreakingInlineElement(node, inheritedStyle)) appendLineBreak()
                    // `<rp>` fallback parens are only meaningful without ruby
                    // support; this engine renders ruby itself, so skip them.
                    if (tagName == "rp") return
                    if (tagName in nonRenderableHtmlTags) return
                    if (node.isInlineMathSpan()) {
                        appendInlineMathSpan(node, inheritedStyle); return
                    }
                    if (tagName == "ruby") {
                        processRubyFn(node, inheritedStyle)
                        return
                    }
                    val currentElementStyle = getElementStyle(node, inheritedStyle.customProperties).resolveQuoteKeyword(inheritedStyle)
                    val newStyle = inheritedStyle.merge(currentElementStyle)
                        .resolveFontSizeAgainst(inheritedStyle)
                        .withResolvedFontFamily()
                    if (newStyle.display == "none") return
                    val href = node.linkHrefOrNull()
                        ?: activeSpans.asReversed().firstOrNull { !it.linkHref.isNullOrBlank() }?.linkHref
                        ?: inheritedLinkHref
                    val breaksBlock = isBlockBreakingInlineElement(node, inheritedStyle)
                    if (breaksBlock) appendLineBreak()
                    processElementBody(node, inheritedStyle, tagName, newStyle, href, node.id().ifBlank { null }, ::processNode)
                    if (breaksBlock) appendLineBreak()
                }
            }
        }

        /**
         * `<ruby>` pairing: base segments (`<rb>` elements or bare text)
         * followed by their `<rt>` reading. Only base text enters the flow;
         * readings are recorded as [SemanticRuby] runs. `<rp>` fallback parens
         * are skipped: this engine renders ruby itself.
         */
        fun processRubyElement(element: Element, inheritedStyle: CssStyle) {
            if (textBuilder.length >= MAX_SEMANTIC_TEXT_BLOCK_CHARS - RUBY_CHUNK_FLUSH_GUARD_CHARS) {
                flushChunk(trimTrailing = false)
            }
            val rubyStyle = inheritedStyle.merge(getElementStyle(element, inheritedStyle.customProperties))
                .resolveFontSizeAgainst(inheritedStyle)
                .withResolvedFontFamily()
            if (rubyStyle.display == "none") return
            val href = element.linkHrefOrNull()
                ?: activeSpans.asReversed().firstOrNull { !it.linkHref.isNullOrBlank() }?.linkHref
                ?: inheritedLinkHref
            val elementId = element.id().ifBlank { null }
            val rubySpan = ActiveSemanticSpan(
                startInChunk = textBuilder.length,
                style = rubyStyle,
                linkHref = href,
                tag = "ruby",
                elementId = elementId
            )
            activeSpans.add(rubySpan)
            appendGeneratedContent(element, rubyStyle, "before")
            val pendingBases = mutableListOf<IntRange>()
            fun commitReading(reading: String, readingScale: Float? = null) {
                if (reading.isBlank() || pendingBases.isEmpty()) {
                    pendingBases.clear()
                    return
                }
                val start = pendingBases.first().first
                val end = pendingBases.last().last + 1
                if (start < end) {
                    rubyRuns.add(
                        SemanticRuby(
                            baseStart = start,
                            baseEnd = end,
                            reading = reading,
                            readingScale = readingScale
                        )
                    )
                }
                pendingBases.clear()
            }
            element.childNodes().forEach { child ->
                if (child in excludedNodes) return@forEach
                when {
                    child is TextNode -> {
                        val start = textBuilder.length
                        appendTransformedText(child.wholeText, rubyStyle, child)
                        if (textBuilder.length > start) {
                            pendingBases.add(start until textBuilder.length)
                        }
                    }
                    child is Element && child.tagName().lowercase() == "rt" -> {
                        val rtOwnStyle = getElementStyle(child, rubyStyle.customProperties)
                        if (rtOwnStyle.blockStyle.display == "none") {
                            // Hidden readings contribute nothing; bases stay plain text.
                            pendingBases.clear()
                        } else {
                            commitReading(child.text(), readingScaleForRt(rtOwnStyle, rubyStyle))
                        }
                    }
                    child is Element && child.tagName().lowercase() == "rp" -> {
                        // Fallback parens for non-ruby agents; skipped, not rendered.
                    }
                    child is Element -> {
                        val baseStyle = rubyStyle.merge(getElementStyle(child, rubyStyle.customProperties))
                            .resolveFontSizeAgainst(rubyStyle)
                            .withResolvedFontFamily()
                        if (baseStyle.display != "none") {
                            val baseTag = child.tagName().lowercase()
                            val baseHref = child.linkHrefOrNull() ?: href
                            processElementBody(
                                child, rubyStyle, baseTag, baseStyle, baseHref,
                                child.id().ifBlank { null }, ::processNode
                            )?.let { pendingBases.add(it) }
                        }
                    }
                }
            }
            // Trailing bases without a reading stay plain base text.
            pendingBases.clear()
            appendGeneratedContent(element, rubyStyle, "after")
            activeSpans.removeAt(activeSpans.lastIndex)
            addSpan(
                start = rubySpan.startInChunk,
                end = textBuilder.length,
                style = rubyStyle,
                linkHref = href,
                tag = "ruby",
                elementId = elementId
            )
        }

        processRubyFn = ::processRubyElement

        if (includeGeneratedBefore) {
            rootElement?.let { appendGeneratedContent(it, rootStyle, "before") }
        }
        nodes.forEach { processNode(it, rootStyle) }
        if (includeGeneratedAfter) {
            rootElement?.let { appendGeneratedContent(it, rootStyle, "after") }
        }
        flushChunk(trimTrailing = true)
        if (trace != null) chunks.forEach { trace.bind(it.text, it.startCharOffsetInSource) }
        return chunks
    }

    private data class ActiveSemanticSpan(
        var startInChunk: Int,
        val style: CssStyle,
        val linkHref: String?,
        val tag: String,
        val elementId: String?, val noteReference: Boolean = false
    )

    private fun parseMathPlaceholderToSemantic(element: Element, style: CssStyle): List<SemanticBlock> {
        val uniqueId = element.id()
        val svgContent = mathSvgCache[uniqueId]
        val altText = element.attr("alttext").ifBlank { "Equation" }
        var svgWidth: String? = null
        var svgHeight: String? = null
        var svgViewBox: String? = null
        if (svgContent != null) {
            val svgDoc = Jsoup.parse(svgContent)
            svgDoc.getElementsByTag("svg").firstOrNull()?.let {
                svgWidth = it.attr("width")
                svgHeight = it.attr("height")
                svgViewBox = it.attr("viewBox")
            }
        }
        return listOf(
            SemanticMath(
                svgContent, altText, svgWidth, svgHeight, svgViewBox,
                isFromMathJax = true, style = style,
                elementId = element.id().ifBlank { null }, cfi = element.getCfiPath(), blockIndex = nextBlockIndex++
            )
        )
    }

    private fun parseSvgElementToSemantic(svgElement: Element, style: CssStyle): SemanticBlock? {
        val children = svgElement.children()
        val imageElement = children.firstOrNull()?.takeIf { children.size == 1 && it.tagName() == "image" }

        if (imageElement != null) {
            HtmlParserLog.d("Detected SVG acting as a wrapper for an image. Parsing as SemanticImage.")
            val href = imageElement.attr("href").ifBlank { imageElement.attr("xlink:href") }
            if (href.isBlank()) return null

            val imagePath = resolveImagePath(href) ?: return null

            val (width, height) = imageDimensionsCache[imagePath]
                ?: resourceResolver.imageDimensions(imagePath)
                ?: Pair(null, null)

            return SemanticImage(
                path = imagePath,
                altText = svgElement.getElementsByTag("title").firstOrNull()?.text() ?: "Cover Image",
                intrinsicWidth = width,
                intrinsicHeight = height,
                style = style,
                elementId = svgElement.id().ifBlank { null },
                cfi = svgElement.getCfiPath(),
                blockIndex = nextBlockIndex++
            )
        }

        HtmlParserLog.d("Parsing genuine SVG content into SemanticMath block.")
        val title = svgElement.getElementsByTag("title").firstOrNull()?.text()
        val desc = svgElement.getElementsByTag("desc").firstOrNull()?.text()
        val altText = title ?: desc ?: "SVG Image"

        return SemanticMath(
            svgContent = svgElement.outerHtml(),
            altText = altText,
            style = style,
            elementId = svgElement.id().ifBlank { null },
            cfi = svgElement.getCfiPath(),
            svgWidth = svgElement.attr("width").ifBlank { null },
            svgHeight = svgElement.attr("height").ifBlank { null },
            svgViewBox = svgElement.attr("viewBox").ifBlank { null },
            isFromMathJax = false,
            blockIndex = nextBlockIndex++
        )
    }

    // An inline image sits on the baseline. The line's descent is inside the heading,
    // so it must not collapse into the margin of the following paragraph.
    private fun imageHeadingLine(heading: CssStyle, image: CssStyle): CssStyle {
        val box = image.blockStyle
        if (box.display != "inline" || (image.verticalAlign != null && image.verticalAlign != "baseline") ||
            box.float == "left" || box.float == "right" || box.position == "absolute" || box.position == "fixed"
        ) return heading
        val family = heading.fontFamilies.firstOrNull() ?: return heading
        val size = heading.fontSize
        val height = heading.paragraphStyle.lineHeight
        if (size.type != TextUnitType.Sp || height.type != TextUnitType.Em) return heading
        val line = size.value * height.value
        if (!line.isFinite() || line <= 0f || size.value <= 0f) return heading
        val descent = fontFamilyLoader.headingDescent(family, size.value, line, density.density)
            ?.takeIf { it.isFinite() && it > 0f } ?: return heading
        val padding = heading.blockStyle.padding
        return heading.copy(blockStyle = heading.blockStyle.copy(
            padding = padding.copy(bottom = padding.bottom + descent.dp)
        ))
    }

    // A lone image replaces its paragraph in the flat stream. Retain the book's vertical
    // spacing on that same block, without adding the default 1em text margins to full-page art.
    private fun imageParagraphSpacing(
        element: Element, style: CssStyle, parts: List<SemanticBlock>
    ): List<SemanticBlock>? {
        val image = parts.singleOrNull() as? SemanticImage ?: return null
        if (element.childrenSize() != 1 || element.child(0).normalName() != "img" ||
            style.display == "inline" || style.display == "contents"
        ) return null
        val box = image.style.blockStyle
        if (box.float == "left" || box.float == "right" || box.position == "absolute" || box.position == "fixed") return null
        val parent = getElementStyle(element, style.customProperties, authoredOnly = true).blockStyle
        val margin = parent.margin
        val padding = parent.padding
        if (margin.top == 0.dp && margin.bottom == 0.dp && padding.top == 0.dp && padding.bottom == 0.dp) return null

        // A block image's margins collapse with the wrapper unless separated by padding
        // or a border. An inline image keeps its own spacing inside the paragraph.
        fun edge(outer: Dp, inner: Dp, separated: Boolean): Dp =
            if (box.display == "block" && !separated) maxOf(outer, inner) else outer + inner
        val spaced = box.copy(
            margin = box.margin.copy(
                top = edge(margin.top, box.margin.top, padding.top > 0.dp || parent.borderTop != null),
                bottom = edge(margin.bottom, box.margin.bottom, padding.bottom > 0.dp || parent.borderBottom != null)
            ),
            padding = box.padding.copy(top = box.padding.top + padding.top, bottom = box.padding.bottom + padding.bottom)
        )
        return listOf(image.copy(style = image.style.copy(blockStyle = spaced)))
    }

    /**
     * A small inline raster at the start of a paragraph can be its first letter.
     * Keep both source blocks intact. Only the native top-level layout groups
     * them, so images in table cells and flex children retain their own layout.
     */
    private fun markParagraphInitial(element: Element, parts: List<SemanticBlock>): List<SemanticBlock>? {
        if (parts.size != 2) return null
        val image = parts[0] as? SemanticImage ?: return null
        val paragraph = parts[1] as? SemanticParagraph ?: return null
        val img = element.childNodes().firstOrNull { it !is TextNode || !it.isBlank } as? Element ?: return null
        if (img.normalName() != "img" || img.nextSibling() !is TextNode) return null
        val first = paragraph.text.firstOrNull { !it.isWhitespace() } ?: return null
        if (!first.isLetter() || first.directionality != CharDirectionality.LEFT_TO_RIGHT ||
            element.closest("[dir]")?.attr("dir").equals("rtl", ignoreCase = true) ||
            paragraph.style.isVerticalWriting() || paragraph.rubies.isNotEmpty()
        ) return null
        val align = paragraph.style.paragraphStyle.textAlign
        if (align == TextAlign.Center || align == TextAlign.Right || align == TextAlign.End) return null

        val box = image.style.blockStyle
        if (box.display != null && box.display != "inline" || box.float != null && box.float != "none" ||
            box.position != null && box.position != "static" || box.isVisuallyHidden() || hasOwnBoxStyles(image.style)
        ) return null
        val width = image.intrinsicWidth?.takeIf { it.isFinite() && it > 0 } ?: return null
        val height = image.intrinsicHeight?.takeIf { it.isFinite() && it > 0 } ?: return null
        // Both native measurement and drawing size a float by width, even
        // when the publication gives only a cap height (typically 1em).
        val initialWidth = when {
            box.width.isSpecified -> box.width
            box.height.isSpecified -> box.height * (width / height)
            else -> width.dp
        }
        val em = paragraph.style.fontSize.value
        if (!em.isFinite() || em <= 0f || !initialWidth.isSpecified || initialWidth <= 0.dp ||
            initialWidth.value > 3 * em || initialWidth.value * height / width > 3 * em ||
            initialWidth.value * density.density > constraints.maxWidth / 4f
        ) return null
        val marked = box.copy(display = PARAGRAPH_INITIAL, width = initialWidth)
        return listOf(image.copy(style = image.style.copy(blockStyle = marked)), paragraph)
    }

    private fun parseImageElementToSemantic(element: Element, style: CssStyle): SemanticBlock? {
        val src = element.attr("src")
        if (src.isBlank()) return null

        val imagePath = resolveImagePath(src) ?: return null

        if (imagePath.substringAfterLast('.', "").equals("svg", ignoreCase = true)) {
            return try {
                val svgContent = resourceResolver.readText(imagePath) ?: return null
                val svgElement = Jsoup.parseBodyFragment(svgContent).body().children().firstOrNull()
                svgElement?.let { parseSvgElementToSemantic(it, style) }
            } catch (e: Exception) {
                HtmlParserLog.e(e, "Failed to read SVG from <img> tag: $imagePath")
                null
            }
        }

        val (width, height) = imageDimensionsCache[imagePath]
            ?: resourceResolver.imageDimensions(imagePath)
            ?: Pair(null, null)

        return SemanticImage(
            path = imagePath,
            altText = element.attr("alt"),
            intrinsicWidth = width,
            intrinsicHeight = height,
            style = style,
            elementId = element.id().ifBlank { null },
            cfi = element.getCfiPath(),
            blockIndex = nextBlockIndex++
        )
    }

    private fun resolveImagePath(src: String): String? {
        if (src.isBlank()) return null
        return resourceResolver.resolvePath(chapterAbsPath, extractionBasePath, src)
    }

    /**
     * Folds an image-less figure (ebookmaker `<span id="img_...">` marker, no `<img>`) into a
     * single missing-figure placeholder. The placeholder borrows the first text block's
     * source offset so page clipping and text-range locators keep working, and replaces the
     * container's caption/page-ref paragraphs so the caption does not render twice.
     * Returns null when this is not a missing-figure container.
     */
    private fun foldMissingFigureContainer(
        element: Element,
        elementStyle: CssStyle,
        elementId: String?,
        cfi: String?,
        children: List<SemanticBlock>
    ): List<SemanticBlock>? {
        val tag = element.tagName().lowercase()
        if (tag != "figure" && !element.hasClass("figcenter")) return null
        if (element.select("img").isNotEmpty()) return null
        val marker = element.select("span[id]").firstOrNull { it.id().isEbookmakerImageMarkerId() }
            ?: return null
        if (children.any { it is SemanticTable || it is SemanticImage || it is SemanticList || it is SemanticFlexContainer }) {
            return null
        }
        val captionNode = element.select("span.caption").firstOrNull()?.takeIf { it.text().isNotBlank() } ?: marker
        val caption = captionNode.text().takeIf { it.isNotBlank() }
        val label = readerMissingFigureText(caption)
        sourceMap?.figure(nextBlockIndex, marker, captionNode, label)
        val anchor = children.filterIsInstance<SemanticTextBlock>().firstOrNull()
        return listOf(
            SemanticParagraph(
                text = label,
                spans = emptyList(),
                style = lineHeightAnnotated(elementStyle.withReaderMissingFigure()),
                elementId = elementId ?: marker.id().ifBlank { null },
                cfi = cfi,
                startCharOffsetInSource = anchor?.startCharOffsetInSource ?: 0,
                blockIndex = nextBlockIndex++
            )
        )
    }

    private fun parseListElementToSemantic(
        listElement: Element,
        listStyle: CssStyle,
        inheritedLinkHref: String?
    ): List<SemanticBlock> {
        val isOrdered = listElement.tagName().lowercase() == "ol"
        fun parseItems(element: Element, inheritedStyle: CssStyle): List<SemanticListItem> {
            val ordered = element.tagName().equals("ol", ignoreCase = true)
            val listType = inheritedStyle.blockStyle.listStyleType
            var ordinal = element.attr("start").toIntOrNull() ?: 1
            return element.children().flatMap { child ->
                if (!child.tagName().equals("li", ignoreCase = true)) return@flatMap emptyList()
                val itemStyle = inheritedStyle
                    .merge(getElementStyle(child, inheritedStyle.customProperties))
                    .resolveFontSizeAgainst(inheritedStyle)
                    .withResolvedFontFamily()
                    .withResolvedBlockResources()
                val marker = when {
                    listType.equals("none", ignoreCase = true) -> ""
                    ordered -> "${child.attr("value").toIntOrNull() ?: ordinal}."
                    else -> "•"
                }
                ordinal = (child.attr("value").toIntOrNull() ?: ordinal) + 1
                // A nested list can be followed by more of the parent item.
                // Emit each run in DOM order, without repeating the parent's marker.
                val result = mutableListOf<SemanticListItem>()
                val nodes = child.childNodes()
                var start = 0
                var offset = 0
                fun emit(end: Int, last: Boolean) {
                    val pieces = buildSemanticTextAndSpanChunksFromNodes(
                        nodes.subList(start, end), itemStyle, child, inheritedLinkHref,
                        includeGeneratedBefore = start == 0, includeGeneratedAfter = last
                    )
                    for (piece in pieces) {
                        val first = start == 0 && offset == 0
                        result += SemanticListItem(
                            text = piece.text,
                            spans = if (first) applyFirstLetterPseudoStyle(child, itemStyle, piece.text, piece.spans)
                                else piece.spans,
                            style = lineHeightAnnotated(itemStyle),
                            elementId = if (first) child.id().ifBlank { null } else null,
                            cfi = child.getCfiPath(),
                            startCharOffsetInSource = offset,
                            itemMarkerImage = if (first) itemStyle.blockStyle.listStyleImage?.let { resolveImagePath(it) } else null,
                            blockIndex = nextBlockIndex++,
                            markerText = if (first) marker else "",
                            rubies = piece.rubies
                        )
                        offset += piece.text.length
                    }
                }
                for ((i, node) in nodes.withIndex()) {
                    if (node !is Element || !(node.tagName().equals("ol", true) || node.tagName().equals("ul", true))) continue
                    emit(i, last = false)
                    val nestedStyle = itemStyle.merge(getElementStyle(node, itemStyle.customProperties))
                        .resolveFontSizeAgainst(itemStyle)
                        .withResolvedFontFamily().withResolvedBlockResources()
                    if (nestedStyle.blockStyle.display != "none") result += parseItems(node, nestedStyle)
                    start = i + 1
                }
                emit(nodes.size, last = true)
                result
            }
        }
        val items = parseItems(listElement, listStyle)
        return listOf(SemanticList(items, isOrdered, listStyle, listElement.id().ifBlank { null }, listElement.getCfiPath(), blockIndex = nextBlockIndex++))
    }

    private fun parseTableElementToSemantic(
        tableElement: Element,
        tableStyle: CssStyle,
        inheritedLinkHref: String?
    ): SemanticTable? {
        val rows = tableElement.getElementsByTag("tr").mapNotNull { rowElement ->
            val rowStyle = getElementStyle(rowElement, tableStyle.customProperties)
            if (rowStyle.display == "none") return@mapNotNull null

            val cells = rowElement.children().mapNotNull { cellElement ->
                val tagName = cellElement.tagName().lowercase()
                if (tagName !in listOf("td", "th")) return@mapNotNull null

                var cellCssStyle = getElementStyle(cellElement, rowStyle.customProperties)
                    .withResolvedFontFamily()
                    .withResolvedBlockResources()
                if (cellCssStyle.display == "none") return@mapNotNull null

                if (!cellCssStyle.blockStyle.backgroundColor.isSpecified) {
                    if (rowStyle.blockStyle.backgroundColor.isSpecified) {
                        cellCssStyle = cellCssStyle.copy(
                            blockStyle = cellCssStyle.blockStyle.copy(
                                backgroundColor = rowStyle.blockStyle.backgroundColor
                            )
                        )
                    }
                }

                val cellContent = parseContainer(cellElement, cellCssStyle, inheritedLinkHref)
                val colspan = cellElement.attr("colspan").toIntOrNull()?.coerceAtLeast(1) ?: 1
                SemanticTableCell(cellContent, tagName == "th", colspan, cellCssStyle)
            }
            cells.ifEmpty { null }
        }
        if (rows.isEmpty()) return null
        return SemanticTable(rows, tableStyle, tableElement.id().ifBlank { null }, tableElement.getCfiPath(), blockIndex = nextBlockIndex++)
    }

    private fun Element.linkHrefOrNull(): String? {
        val normalizedTagName = tagName().substringAfter(':')
        if (!normalizedTagName.equals("a", ignoreCase = true)) return null

        return attr("href")
            .ifBlank { attr("xlink:href") }
            .ifBlank { attr("l:href") }
            .ifBlank { attr("epub:href") }
            .ifBlank { null }
    }
}
