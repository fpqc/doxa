package io.github.fpqc.doxa.shared.reader

internal fun readerDocumentScript(pageAnchorJson: String): String = listOf(
    readerHtmlNavigationScript(pageAnchorJson),
    readerHtmlSelectionScript(),
    readerHtmlAnnotationScript(),
    readerHtmlThemeFixupScript()
).joinToString("\n")
