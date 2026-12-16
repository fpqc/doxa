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
