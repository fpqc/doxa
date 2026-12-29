package io.github.fpqc.doxa.paginatedreader

// HTML user-agent defaults precede every author declaration, including none.
internal val emptyPseudoStyle = CssStyle()
private val opening = CssStyle(content = "open-quote")
private val closing = CssStyle(content = "close-quote")

internal fun defaultQuoteStyle(pseudo: String) = when (pseudo) {
    "before" -> opening
    "after" -> closing
    else -> emptyPseudoStyle
}

/** Only consulted for generated content. Cache resolved ancestor languages per document. */
internal class QuoteLanguages(private val legacy: Boolean, language: String) {
    private val fallback = CssQuotationPairs.language(language)
    private val resolved = java.util.IdentityHashMap<org.jsoup.nodes.Element, CssQuotationPairs>()

    fun pairs(style: CssStyle, element: org.jsoup.nodes.Element): CssQuotationPairs {
        if (legacy) return CssQuotationPairs.english
        style.quotes?.let { if (it !== CssQuotationPairs.auto) return it }
        resolved[element]?.let { return it }
        var node: org.jsoup.nodes.Element? = element
        while (node != null) {
            val value = resolved[node] ?: when {
                node.hasAttr("xml:lang") -> CssQuotationPairs.language(node.attr("xml:lang"))
                node.hasAttr("lang") -> CssQuotationPairs.language(node.attr("lang"))
                else -> null
            }
            if (value != null) {
                resolved[node] = value
                resolved[element] = value
                return value
            }
            node = node.parent()
        }
        resolved[element] = fallback
        return fallback
    }
}

internal fun CssStyle.resolveQuoteKeyword(parent: CssStyle): CssStyle =
    if (cascadeDeclarations["quotes"] == null) this else copy(
        quotes = if (cascadeDeclarations["quotes"] == "initial") CssQuotationPairs.auto else parent.quotes
    )

internal inline fun CssStyle.withRootQuotes(root: () -> CssStyle): CssStyle {
    if (quotes != null && cascadeDeclarations["quotes"] == null) return this
    val inherited = root()
    val style = resolveQuoteKeyword(inherited)
    return if (style.quotes == null && inherited.quotes != null) style.copy(quotes = inherited.quotes) else style
}
