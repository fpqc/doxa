package com.aryan.reader.paginatedreader

// HTML user-agent defaults precede every author declaration, including none.
internal val emptyPseudoStyle = CssStyle()
private val opening = CssStyle(content = "open-quote")
private val closing = CssStyle(content = "close-quote")

internal fun defaultQuoteStyle(pseudo: String) = when (pseudo) {
    "before" -> opening
    "after" -> closing
    else -> emptyPseudoStyle
}

internal fun CssStyle.quotePairs(legacy: Boolean): CssQuotationPairs =
    if (legacy) CssQuotationPairs.english else quotes ?: CssQuotationPairs.auto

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
