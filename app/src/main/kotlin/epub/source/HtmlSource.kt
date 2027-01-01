package io.github.fpqc.doxa.epub.source

import io.github.fpqc.doxa.epub.HTML_IMPORT_BASE_URI
import io.github.fpqc.doxa.epub.SourceSpine
import io.github.fpqc.doxa.epub.toEpubTocEntries
import io.github.fpqc.doxa.shared.docparse.SharedDocumentOutline
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.BufferedReader
import java.io.File
import java.io.Writer

/** Join Office fragments without constructing one large string. */
private fun capture(directory: File, write: (Writer) -> Unit): Document {
    val input = File.createTempFile("decoded-", ".partial", directory)
    try {
        input.bufferedWriter().use(write)
        return input.bufferedReader().use { Parser.htmlParser().parseInput(it, HTML_IMPORT_BASE_URI) }
    } finally {
        input.delete()
    }
}

internal fun SharedDocumentOutline.Result.sourceHtml(directory: File): Document =
    capture(directory) { output ->
        // Outline pieces tile the fragment after heading IDs were injected.
        chapters.forEach { output.write(it.html) }
    }

internal fun Document.publishHtmlSource(
    directory: File, title: String, outline: SharedDocumentOutline.Result?,
    sanitize: (Document, String?) -> Element, cssLimit: Int
): SourceSpine {
    val css = importedHeadCss(cssLimit)
    val breaks = body().getElementsByTag("page-break").toList()
    for (marker in breaks) {
        marker.nextElementSibling()?.addClass("doxa-import-break")
        marker.unwrap()
    }
    val clean = sanitize(this, title)
    if (clean.childNodeSize() == 0) clean.appendElement("p").text("(Empty File)")
    val spine = SourceDocumentWriter(directory).use { writer ->
        writer.begin(if (breaks.isEmpty()) css else "$css\n.doxa-import-break { page-break-before: always }")
        writer.writeBody(clean)
        writer.finish(title)
    }
    if (outline == null) return spine
    val path = spine.files.single().path
    return spine.copy(navigation = outline.toEpubTocEntries().map { it.copy(absolutePath = path) })
}

internal fun Document.importedHeadCss(cssLimit: Int): String = buildString {
    for (style in head().getElementsByTag("style")) {
        if (length >= cssLimit) break
        val raw = style.data()
        append(raw, 0, minOf(raw.length, cssLimit - length))
        append('\n')
    }
}

internal fun BufferedReader.readSourceHtml(): Document =
    Parser.htmlParser().parseInput(this, HTML_IMPORT_BASE_URI)
