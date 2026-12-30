package io.github.fpqc.doxa.paginatedreader

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import org.jsoup.parser.Tag

/** An empty XHTML destination must end at the slash. HTML recovery would
 * otherwise reconstruct the anchor around every following paragraph. */
fun parseBookHtml(html: String, baseUri: String = ""): Document {
    val parser = Parser.htmlParser()
    parser.tagSet().valueOf("a", Parser.NamespaceHtml).set(Tag.SelfClose)
    return Jsoup.parse(html, baseUri, parser)
}
