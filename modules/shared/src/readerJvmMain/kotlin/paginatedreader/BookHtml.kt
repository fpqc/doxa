package io.github.fpqc.doxa.paginatedreader

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import org.jsoup.parser.Tag

// XHTML permits these empty elements. HTML recovery can otherwise wrap prose in
// a link or consume the rest of the document as title, style or script text.
private val selfClosingBookTags = arrayOf("a", "title", "style", "script", "textarea")

fun parseBookHtml(html: String, baseUri: String = ""): Document {
    val parser = Parser.htmlParser()
    val tags = parser.tagSet()
    for (name in selfClosingBookTags) tags.valueOf(name, Parser.NamespaceHtml).set(Tag.SelfClose)
    return Jsoup.parse(html, baseUri, parser)
}
