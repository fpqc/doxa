package io.github.fpqc.doxa.epub

import org.jsoup.nodes.Document

internal const val MAX_HTML_CHAPTER_CHARS = 8_000_000

internal fun Document.importedHtmlAuthor(): String? =
    head().select("meta[name=author], meta[property=article:author], meta[property=author], meta[name=article:author]")
        .firstNotNullOfOrNull { it.attr("content").trim().ifBlank { null } }

/**
 * Use the same DOM for legacy chapters and the source spine. A physical line
 * boundary has no bearing on script, style, image or paragraph boundaries.
 */
internal fun Document.writeImportedChapters(write: (String) -> Unit) {
    val writer = ImportedHtmlChapters(write)
    outputSettings().prettyPrint(false)
    body().select("script, style, noscript, template").remove()
    body().html(writer)
    writer.flush()
}

/** Receives serialized body markup directly, avoiding a book-sized string. */
internal class ImportedHtmlChapters(
    private val write: (String) -> Unit,
    private val limit: Int = MAX_HTML_CHAPTER_CHARS,
) : Appendable {
    private val buffer = StringBuilder()
    private var tagStart = -1
    private var quoted = false

    override fun append(value: CharSequence?): Appendable =
        append(value, 0, value?.length ?: 4)

    override fun append(value: CharSequence?, start: Int, end: Int): Appendable {
        val text = value ?: "null"
        for (i in start until end) append(text[i])
        return this
    }

    override fun append(c: Char): Appendable {
        if (tagStart < 0 && c == '<') tagStart = buffer.length
        buffer.append(c)
        if (tagStart >= 0) {
            // Jsoup quotes attributes with double quotes and escapes inner quotes.
            if (c == '"') quoted = !quoted
            if (!quoted && c == '>') {
                if (buffer.length - tagStart == 12 && buffer.endsWith("<page-break>")) {
                    buffer.setLength(tagStart)
                    flush()
                } else if (buffer.length - tagStart == 13 && buffer.endsWith("</page-break>")) {
                    buffer.setLength(tagStart)
                }
                tagStart = -1
            }
        }
        // Allow one chapter of overflow to finish a data URI, as before.
        if (buffer.length >= limit && !c.isHighSurrogate() && (tagStart < 0 || buffer.length >= 2 * limit)) {
            flush()
        }
        return this
    }

    fun flush() {
        if (buffer.isNotBlank()) write(buffer.toString())
        buffer.clear()
        tagStart = -1
        quoted = false
    }
}
