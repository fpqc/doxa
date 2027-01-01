package io.github.fpqc.doxa.shared.reader

private val SharedEpubVoidElementNames = setOf(
    "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta",
    "param", "source", "track", "wbr"
)

private val SharedEpubBlockTags = setOf(
    "p", "div", "section", "article", "aside", "main", "header", "footer", "nav",
    "figure", "figcaption", "blockquote", "pre", "address", "center", "details",
    "summary", "caption", "dt", "dd", "h1", "h2", "h3", "h4", "h5", "h6", "ul",
    "ol", "li", "table", "tr", "td", "th", "br", "hr", "img", "math"
)

/** Listen needs only the ordered text below each SMIL anchor. */
internal sealed interface TranscriptNode

internal class TranscriptElement(
    val localName: String,
    val id: String?,
) : TranscriptNode {
    val children = mutableListOf<TranscriptNode>()

    /** This element's own text with descendants, for transcript anchoring. */
    fun elementTextContent(): String = buildString {
        fun append(node: TranscriptNode) {
            when (node) {
                is TranscriptText -> {
                    if (appendedSinceSpace(node.text)) append(' ')
                    append(node.text)
                }
                is TranscriptElement -> node.children.forEach(::append)
            }
        }
        children.forEach(::append)
    }

    private fun StringBuilder.appendedSinceSpace(value: String): Boolean =
        isNotEmpty() && !last().isWhitespace() && value.isNotEmpty() && !value.first().isWhitespace()
}

private class TranscriptText(val text: String) : TranscriptNode

internal fun parseTranscriptElements(html: String): TranscriptElement {
    val root = TranscriptElement("#document", null)
    val stack = ArrayDeque<TranscriptElement>().apply { addLast(root) }
    var cursor = 0
    for (token in sharedEpubXmlTokens(html)) {
        if (token.start > cursor) {
            val raw = html.substring(cursor, token.start)
            // Whitespace-only runs between inline elements are word separators, not
            // Preserve whitespace between inline elements for transcript matching.
            if (raw.isNotBlank() || parent.localName !in SharedEpubBlockTags) {
                parent.children += TranscriptText(raw.decodeEpubEntities())
            }
        }
        cursor = token.endExclusive
        val value = token.value
        when {
            value.startsWith("<!--") || value.startsWith("<?") || value.startsWith("<!DOCTYPE", ignoreCase = true) -> Unit
            value.startsWith("<![CDATA[") -> {
                val content = value.removePrefix("<![CDATA[").removeSuffix("]]>")
                if (content.isNotBlank()) {
                    stack.last().children += TranscriptText(content)
                }
            }
            value.startsWith("</") -> {
                val closingName = value.removePrefix("</").substringBefore('>').trim()
                    .takeWhile { !it.isWhitespace() && it != '/' && it != '>' }
                if (closingName.isBlank()) continue
                val matched = stack.indexOfLast {
                    it.localName == closingName.substringAfter(':').lowercase()
                }
                if (matched > 0) {
                    while (stack.size > matched) stack.removeLast()
                }
            }
            value.startsWith("<") -> {
                val selfClosing = value.trimEnd().endsWith("/>")
                val inside = value.removePrefix("<").removeSuffix(">").removeSuffix("/").trim()
                val rawName = inside.takeWhile { !it.isWhitespace() }
                if (rawName.isBlank()) continue
                val localName = rawName.substringAfter(':').lowercase()
                val attributeText = inside.substring(rawName.length)
                val element = TranscriptElement(localName, transcriptId(attributeText))
                stack.last().children += element
                if (!selfClosing && localName !in SharedEpubVoidElementNames) {
                    stack.addLast(element)
                }
            }
        }
    }
    if (cursor < html.length && html.substring(cursor).isNotBlank()) {
        stack.last().children += TranscriptText(html.substring(cursor).decodeEpubEntities())
    }
    return root
}

private fun transcriptId(raw: String): String? {
    var offset = 0
    var id: String? = null
    while (offset < raw.length) {
        while (offset < raw.length && raw[offset].isWhitespace()) offset++
        val match = EpubXmlAttributeRegex.find(raw, offset)
        if (match == null || match.range.first != offset) break
        if (match.groupValues[1].substringAfter(':').equals("id", ignoreCase = true)) {
            id = match.groupValues[3].decodeEpubEntities().trim().takeIf(String::isNotBlank)
        }
        offset = match.range.last + 1
    }
    return id
}
