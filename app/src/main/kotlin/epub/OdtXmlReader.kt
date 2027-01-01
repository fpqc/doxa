package io.github.fpqc.doxa.epub

import android.util.Base64
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import timber.log.Timber
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class OdtXmlReader(
    private val extractionDir: File,
    private val isFlat: Boolean,
    var title: String,
) {
    var author = "Unknown"
    var coverBytes: ByteArray? = null
    private val styleMap = mutableMapOf<String, List<String>>()
    private var styleName: String? = null
    private val spanStack = ArrayDeque<List<String>>()
    private val headerStack = ArrayDeque<String>()
    private var inMath = false
    private var currentImageHref: String? = null
    private var binary: StringBuilder? = null

    suspend fun readStyles(input: InputStream) {
        try {
            read(input, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to parse styles.xml")
        } finally {
            styleName = null
        }
    }

    suspend fun read(input: InputStream, output: OdtChapters?) {
        val context = currentCoroutineContext()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        var inBody = false
        while (true) {
            context.ensureActive()
            val event = parser.next()
            if (event == XmlPullParser.END_DOCUMENT) break
            if (!inBody) {
                if (event == XmlPullParser.START_TAG && parser.name == "office:body") {
                    if (output == null) return
                    inBody = true
                } else if (event == XmlPullParser.START_TAG) {
                    readHeader(parser)
                } else if (event == XmlPullParser.END_TAG && parser.name == "style:style") {
                    styleName = null
                }
                continue
            }
            val html = checkNotNull(output).html
            when (event) {
                XmlPullParser.START_TAG -> start(parser, html)
                XmlPullParser.TEXT -> {
                    // Preserve spaces between inline spans.
                    val data = binary
                    if (data != null) data.append(parser.text) else html.append(escape(parser.text))
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "office:body") return
                    end(parser.name, html)
                    if (parser.name == "text:p" && html.length >= 64 * 1024) output.flush()
                }
            }
        }
    }

    private fun readHeader(parser: XmlPullParser) {
        when (parser.name) {
            "dc:title" -> parser.nextText().trim().takeIf { it.isNotEmpty() }?.let { title = it }
            "dc:creator" -> parser.nextText().trim().takeIf { it.isNotEmpty() }?.let { author = it }
            "style:style" -> {
                styleName = parser.getAttributeValue(null, "style:name")
                styleName?.let { styleMap[it] = emptyList() }
            }
            "style:text-properties" -> {
                val name = styleName ?: return
                styleMap[name] = buildList {
                    if (parser.getAttributeValue(null, "fo:font-weight") == "bold") add("b")
                    if (parser.getAttributeValue(null, "fo:font-style") == "italic") add("i")
                    if (parser.getAttributeValue(null, "style:text-underline-style") !in disabledOdtStyles) add("u")
                    if (parser.getAttributeValue(null, "style:text-line-through-style") !in disabledOdtStyles) add("s")
                }
            }
        }
    }

    private fun start(parser: XmlPullParser, html: StringBuilder) {
        val name = parser.name
        if (inMath) {
            html.append("<${name.removePrefix("math:")}")
            for (i in 0 until parser.attributeCount) {
                val attrName = parser.getAttributeName(i)
                val attrValue = escape(parser.getAttributeValue(i))
                html.append(" $attrName=\"$attrValue\"")
            }
            html.append(">")
            return
        }
        when (name) {
            "text:h" -> {
                val levelStr = parser.getAttributeValue(null, "text:outline-level")
                val level = levelStr?.toIntOrNull() ?: 2
                val hTag = "h${level.coerceIn(1, 6)}"
                headerStack.addLast(hTag)
                html.append("<$hTag>")
            }
            "text:p" -> html.append("<p>")
            "text:span" -> {
                val styleName = parser.getAttributeValue(null, "text:style-name")
                val tags = styleMap[styleName].orEmpty()
                for (tag in tags) html.append("<$tag>")
                spanStack.addLast(tags)
            }
            "text:a" -> {
                val href = parser.getAttributeValue(null, "xlink:href") ?: ""
                html.append("<a href=\"${escape(href)}\">")
            }
            "text:list" -> html.append("<ul>\n")
            "text:list-item" -> html.append("<li>")
            "table:table" -> html.append("<table>")
            "table:table-row" -> html.append("<tr>")
            "table:table-cell" -> {
                val colspan = parser.getAttributeValue(null, "table:number-columns-spanned") ?: "1"
                val rowspan = parser.getAttributeValue(null, "table:number-rows-spanned") ?: "1"
                html.append("<td colspan=\"${escape(colspan)}\" rowspan=\"${escape(rowspan)}\">")
            }
            "text:line-break" -> html.append("<br/>")
            "text:tab" -> html.append("&nbsp;&nbsp;&nbsp;&nbsp;")
            "text:note" -> html.append("<span class=\"footnote\">[Note: ")
            "math:math" -> {
                inMath = true
                html.append("<math xmlns=\"http://www.w3.org/1998/Math/MathML\">")
            }
            "draw:image" -> {
                val href = parser.getAttributeValue(null, "xlink:href")
                if (isFlat) currentImageHref = href
                else if (href != null) html.append("<img src=\"${escape(href)}\" />")
            }
            "office:binary-data" -> if (isFlat) binary = StringBuilder()
        }
    }

    private fun end(name: String, html: StringBuilder) {
        if (inMath) {
            html.append("</").append(name.removePrefix("math:")).append(">")
            if (name == "math:math") inMath = false
            return
        }
        when (name) {
            "text:h" -> {
                val hTag = if (headerStack.isNotEmpty()) headerStack.removeLast() else "h2"
                html.append("</$hTag>\n")
            }
            "text:p" -> {
                html.append("</p>\n")
            }
            "text:span" -> {
                val openedTags = if (spanStack.isNotEmpty()) spanStack.removeLast() else emptyList()
                for (tag in openedTags.reversed()) {
                    html.append("</$tag>")
                }
            }
            "text:a" -> html.append("</a>")
            "text:list" -> html.append("</ul>\n")
            "text:list-item" -> html.append("</li>\n")
            "table:table" -> html.append("</table>\n")
            "table:table-row" -> html.append("</tr>\n")
            "table:table-cell" -> html.append("</td>\n")
            "text:note" -> html.append("]</span>")
            "office:binary-data" -> {
                binary?.let { writeImage(it, html) }
                binary = null
            }
            "draw:image" -> currentImageHref = null
        }
    }

    private fun writeImage(data: StringBuilder, html: StringBuilder) {
        try {
            val bytes = Base64.decode(data.toString(), Base64.DEFAULT)
            val imgName = currentImageHref
                ?.substringAfterLast("/")
                ?.substringAfterLast("\\")
                ?.takeIf { it.isNotBlank() }
                ?: "${UUID.randomUUID()}.png"
            val imgFile = safeFileInRoot(extractionDir, imgName)
            if (imgFile != null) {
                imgFile.writeBytes(bytes)
                html.append("<img src=\"${escape(imgName)}\" />")
            } else {
                Timber.w("Skipping unsafe FODT image path: $imgName")
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to decode FODT image")
        }
    }

    private fun escape(text: String) =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

private val disabledOdtStyles = setOf(null, "none")
