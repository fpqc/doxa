package io.github.fpqc.doxa.epub

import java.io.File
import org.jsoup.Jsoup
import org.jsoup.nodes.Entities
import org.xmlpull.v1.XmlPullParser

/** Receives only body events, never markup from annotations or document metadata. */
internal class Fb2Chapters(private val extractionDir: File, private val bookId: String) {
    val chapters = mutableListOf<EpubChapter>()
    private val currentChapterHtml = StringBuilder()
    private var currentChapterTitle = "Chapter 1"
    private var sectionDepth = 0
    private var inTitle = false
    private val titleBuilder = StringBuilder()

    fun open(name: String, parser: XmlPullParser) {
        when (name) {
            "section" -> {
                flush()
                sectionDepth++
            }
            "title" -> {
                if (sectionDepth > 0 && currentChapterHtml.isEmpty()) {
                    inTitle = true
                    titleBuilder.clear()
                }
                currentChapterHtml.append("<h2>")
            }
            "p" -> {
                if (!inTitle) {
                    currentChapterHtml.append("<p>")
                } else if (titleBuilder.isNotEmpty()) {
                    titleBuilder.append(" ")
                    currentChapterHtml.append("<br>")
                }
            }
            "v" -> {
                if (!inTitle) {
                    currentChapterHtml.append("<p style='text-indent: 0; text-align: left;'>")
                } else if (titleBuilder.isNotEmpty()) {
                    titleBuilder.append(" ")
                    currentChapterHtml.append("<br>")
                }
            }
            "subtitle" -> currentChapterHtml.append("<h3>")
            "empty-line" -> {
                if (!inTitle) {
                    currentChapterHtml.append("<div class='empty-line'></div>")
                } else if (titleBuilder.isNotEmpty()) {
                    titleBuilder.append(" ")
                    currentChapterHtml.append("<br>")
                }
            }
            "strong" -> currentChapterHtml.append("<b>")
            "emphasis" -> currentChapterHtml.append("<i>")
            "strikethrough" -> currentChapterHtml.append("<s>")
            "sup" -> currentChapterHtml.append("<sup>")
            "sub" -> currentChapterHtml.append("<sub>")
            "epigraph" -> currentChapterHtml.append("<div class='epigraph'>")
            "cite" -> currentChapterHtml.append("<blockquote class='cite'>")
            "poem" -> currentChapterHtml.append("<div class='poem'>")
            "stanza" -> currentChapterHtml.append("<div class='stanza'>")
            "a" -> if (!inTitle) {
                val href = parser.fb2Href()?.let { Entities.escape(it).replace("\"", "&quot;") }
                currentChapterHtml.append(if (href == null) "<a>" else "<a href=\"$href\">")
            }
            "image" -> parser.fb2Href()?.removePrefix("#")?.let(::fb2ResourceFileName)?.let {
                currentChapterHtml.append("<img src=\"$it\" />")
            }
        }
    }

    fun text(text: String) {
        if (text.isBlank() && (currentChapterHtml.isEmpty() || text.contains('\n'))) return
        if (inTitle) titleBuilder.append(text)
        currentChapterHtml.append(Entities.escape(text))
    }

    fun close(name: String) {
        when (name) {
            "section" -> sectionDepth--
            "title" -> {
                if (inTitle) {
                    currentChapterTitle = titleBuilder.toString().replace("\\s+".toRegex(), " ").trim()
                    if (currentChapterTitle.isBlank()) {
                        currentChapterTitle = "Chapter ${chapters.size + 1}"
                    }
                    inTitle = false
                }
                currentChapterHtml.append("</h2>\n")
            }
            "p", "v" -> if (!inTitle) currentChapterHtml.append("</p>\n")
            "subtitle" -> currentChapterHtml.append("</h3>\n")
            "strong" -> currentChapterHtml.append("</b>")
            "emphasis" -> currentChapterHtml.append("</i>")
            "strikethrough" -> currentChapterHtml.append("</s>")
            "sup" -> currentChapterHtml.append("</sup>")
            "sub" -> currentChapterHtml.append("</sub>")
            "epigraph" -> currentChapterHtml.append("</div>\n")
            "cite" -> currentChapterHtml.append("</blockquote>\n")
            "poem", "stanza" -> currentChapterHtml.append("</div>\n")
            "a" -> if (!inTitle) currentChapterHtml.append("</a>")
        }
    }

    fun flush() {
        if (currentChapterHtml.isBlank()) return
        val chapterCount = chapters.size + 1
        val fileName = "chapter_$chapterCount.html"
        val file = File(extractionDir, fileName)

        val fullHtml = """
            <!DOCTYPE html>
            <html>
            <head>
                <title>${Entities.escape(currentChapterTitle)}</title>
                <style>${cssStyle}</style>
            </head>
            <body>
            $currentChapterHtml
            </body>
            </html>
        """.trimIndent()

        file.writeText(fullHtml)
        val plainText = Jsoup.parse(fullHtml).text()

        chapters.add(
            EpubChapter(
                chapterId = "${bookId}_${chapterCount}",
                absPath = fileName,
                title = currentChapterTitle,
                htmlFilePath = fileName,
                plainTextContent = plainText,
                htmlContent = "",
                depth = 0,
                isInToc = true
            )
        )
        currentChapterHtml.clear()
        currentChapterTitle = "Chapter ${chapterCount + 1}"
    }
}

private val cssStyle = """
    body { font-family: sans-serif; line-height: 1.6; padding: 1em; max-width: 800px; margin: 0 auto; }
    p { margin-bottom: 1em; text-indent: 1.5em; text-align: justify; }
    h1, h2, h3, h4 { text-align: center; margin-top: 1.5em; margin-bottom: 1em; }
    .empty-line { height: 1.5em; }
    img { max-width: 100%; height: auto; display: block; margin: 1em auto; }
    .epigraph { margin-left: 2em; font-style: italic; margin-bottom: 1.5em; }
    .cite { border-left: 4px solid currentColor; padding-left: 1em; margin-left: 0; opacity: 0.8; font-style: italic; }
    .poem { margin: 1.5em 0; padding-left: 2em; }
    .stanza { margin-bottom: 1em; }
""".trimIndent()
