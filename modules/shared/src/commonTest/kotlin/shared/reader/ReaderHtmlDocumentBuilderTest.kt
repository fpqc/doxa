package io.github.fpqc.doxa.shared.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import io.github.fpqc.doxa.paginatedreader.BlockStyle
import io.github.fpqc.doxa.paginatedreader.BorderStyle
import io.github.fpqc.doxa.paginatedreader.BoxBorders
import io.github.fpqc.doxa.paginatedreader.CssStyle
import io.github.fpqc.doxa.paginatedreader.SemanticImage
import io.github.fpqc.doxa.paginatedreader.SemanticList
import io.github.fpqc.doxa.paginatedreader.SemanticListItem
import io.github.fpqc.doxa.paginatedreader.SemanticParagraph
import io.github.fpqc.doxa.paginatedreader.SemanticSpan
import io.github.fpqc.doxa.paginatedreader.SemanticTable
import io.github.fpqc.doxa.paginatedreader.SemanticTableCell
import io.github.fpqc.doxa.shared.HighlightColor
import io.github.fpqc.doxa.shared.HighlightStyle
import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.shared.UserHighlight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReaderHtmlDocumentBuilderTest {

    @Test
    fun `vertical chapter chunks preserve top level nodes in android sized groups`() {
        val body = (0 until 45).joinToString("") { index -> "<p id=\"p$index\">Paragraph $index</p>" }
        val book = SharedEpubBook(
            id = "virtual-book",
            fileName = "virtual.epub",
            title = "Virtual",
            chapters = listOf(SharedEpubChapter("chapter", "Chapter", "Paragraph", htmlContent = body))
        )

        val chunks = ReaderHtmlDocumentBuilder.verticalChapterChunks(book, chapterIndex = 0)

        assertEquals(3, chunks.size)
        assertTrue(chunks[0].contains("id=\"p0\""))
        assertTrue(chunks[0].contains("id=\"p19\""))
        assertFalse(chunks[0].contains("id=\"p20\""))
        assertTrue(chunks[2].contains("id=\"p44\""))
    }

    @Test
    fun `section wrapped chapter chunks by inner nodes instead of one giant chunk`() {
        val inner = (0 until 45).joinToString("") { index -> "<p id=\"p$index\">Paragraph $index</p>" }
        val book = SharedEpubBook(
            id = "wrapped-book",
            fileName = "wrapped.epub",
            title = "Wrapped",
            chapters = listOf(
                SharedEpubChapter(
                    "chapter",
                    "Chapter",
                    "Paragraph",
                    htmlContent = "<section id=\"the-path-to-rome\">$inner</section>"
                )
            )
        )

        val chunks = ReaderHtmlDocumentBuilder.verticalChapterChunks(book, chapterIndex = 0)

        assertEquals(3, chunks.size)
        assertTrue(chunks[0].contains("id=\"p0\""))
        assertTrue(chunks[2].contains("id=\"p44\""))
        assertFalse(chunks[0].contains("<section"))
    }

    @Test
    fun `small single container stays intact`() {
        val inner = (0 until 3).joinToString("") { index -> "<p id=\"q$index\">Q $index</p>" }
        val book = SharedEpubBook(
            id = "small-book",
            fileName = "small.epub",
            title = "Small",
            chapters = listOf(
                SharedEpubChapter(
                    "chapter",
                    "Chapter",
                    "Q",
                    htmlContent = "<div class=\"wrapper\">$inner</div>"
                )
            )
        )

        val chunks = ReaderHtmlDocumentBuilder.verticalChapterChunks(book, chapterIndex = 0)

        assertEquals(1, chunks.size)
        assertTrue(chunks[0].contains("<div"))
    }

    @Test
    fun `huge single node chapter splits into bounded chunks`() {
        val bigText = buildString {
            repeat(30_000) { append("word ") }
        }
        val body = "<pre>$bigText</pre>"
        val book = SharedEpubBook(
            id = "big-book",
            fileName = "big.epub",
            title = "Big",
            chapters = listOf(SharedEpubChapter("chapter", "Chapter", bigText, htmlContent = body))
        )

        val chunks = ReaderHtmlDocumentBuilder.verticalChapterChunks(book, chapterIndex = 0)

        assertTrue(chunks.size > 1, "Single huge <pre> must split, got ${chunks.size}")
        assertTrue(
            chunks.all { it.length <= ReaderHtmlDocumentBuilder.MaxVirtualReaderChunkChars },
            "All chunks bounded, sizes=${chunks.map { it.length }}"
        )
        assertTrue(chunks.all { it.contains("<pre") && it.contains("</pre>") })
    }

    @Test
    fun plainChapterFallbackPreservesSpacingAndEscapesText() {
        val text = "[ID]          72694621\n[Title]       A & B\n\n[1]     <Song>\n[2]     Track"
        val book = SharedEpubBook(
            id = "plain",
            fileName = "plain.txt",
            title = "Text",
            chapters = listOf(SharedEpubChapter("one", "One", text)),
        )

        val html = ReaderHtmlDocumentBuilder.verticalChapterChunks(book, 0).joinToString("")

        assertEquals(2, Regex("white-space:pre-wrap").findAll(html).count())
        assertTrue(html.contains("[ID]          72694621\n[Title]       A &amp; B"))
        assertTrue(html.contains("[1]     &lt;Song&gt;\n[2]     Track"))
        assertTrue(ReaderHtmlDocumentBuilder.verticalChapterChunks(book, 1).isEmpty())
    }

    @Test
    fun `semantic chapter fallback preserves images and source anchors`() {
        val book = SharedEpubBook(
            id = "book",
            fileName = "book.epub",
            title = "Book",
            chapters = listOf(
                SharedEpubChapter(
                    id = "one",
                    title = "One",
                    plainText = "Before image after image.",
                    semanticBlocks = listOf(
                        SemanticParagraph("Before image", emptyList(), CssStyle(), null, null, startCharOffsetInSource = 0, blockIndex = 7),
                        SemanticImage("data:image/png;base64,abc", "Cover", null, null, CssStyle(), "cover-image", "/4/2"),
                        SemanticParagraph("after image", emptyList(), CssStyle(), null, null, startCharOffsetInSource = 13)
                    )
                )
            )
        )

        val html = ReaderHtmlDocumentBuilder.verticalChapterChunks(book, 0).joinToString("")

        assertTrue(html.contains("""<img src="data:image/png;base64,abc" alt="Cover""""))
        assertTrue(html.contains("""loading="lazy" decoding="async""""))
        assertTrue(html.contains("""data-reader-block-index="7""""))
        assertTrue(html.contains("""data-reader-cfi="/4/2""""))
        assertTrue(html.contains("""data-reader-block-index="0""""))
    }

    @Test
    fun `semantic chapter fallback preserves links`() {
        val text = "Open the reference"
        val book = SharedEpubBook(
            id = "book",
            fileName = "book.epub",
            title = "Book",
            chapters = listOf(
                SharedEpubChapter(
                    id = "one",
                    title = "One",
                    plainText = text,
                    semanticBlocks = listOf(
                        SemanticParagraph(
                            text = text,
                            spans = listOf(
                                SemanticSpan(
                                    start = 9,
                                    end = text.length,
                                    style = CssStyle(),
                                    linkHref = "notes.xhtml#ref",
                                    tag = "a"
                                )
                            ),
                            style = CssStyle(),
                            elementId = null,
                            cfi = null,
                            startCharOffsetInSource = 0
                        )
                    )
                )
            )
        )

        val html = ReaderHtmlDocumentBuilder.verticalChapterChunks(book, 0).joinToString("")

        assertTrue(html.contains("""<a href="notes.xhtml#ref" data-reader-link="true">reference</a>"""))
    }

    @Test
    fun `semantic chapter fallback preserves table cell styles`() {
        val text = "Styled cell"
        val book = SharedEpubBook(
            id = "book",
            fileName = "book.epub",
            title = "Book",
            chapters = listOf(
                SharedEpubChapter(
                    id = "one",
                    title = "One",
                    plainText = text,
                    semanticBlocks = listOf(
                        SemanticTable(
                            rows = listOf(
                                listOf(
                                    SemanticTableCell(
                                        content = listOf(
                                            SemanticParagraph(
                                                text = text,
                                                spans = listOf(
                                                    SemanticSpan(
                                                        start = 0,
                                                        end = 6,
                                                        style = CssStyle(
                                                            spanStyle = SpanStyle(fontWeight = FontWeight.Bold),
                                                            textTransform = "uppercase"
                                                        ),
                                                        tag = "span"
                                                    )
                                                ),
                                                style = CssStyle(),
                                                elementId = null,
                                                cfi = null,
                                                startCharOffsetInSource = 0
                                            )
                                        ),
                                        isHeader = false,
                                        colspan = 1,
                                        style = CssStyle(
                                            blockStyle = BlockStyle(
                                                padding = BoxBorders(left = 4.dp),
                                                borderBottom = BorderStyle(width = 2.dp, color = Color.Red, style = "solid")
                                            )
                                        )
                                    )
                                )
                            ),
                            style = CssStyle(),
                            elementId = null,
                            cfi = null
                        )
                    )
                )
            )
        )

        val html = ReaderHtmlDocumentBuilder.verticalChapterChunks(book, 0).joinToString("")

        assertTrue(html.contains("border-bottom:2.0px solid #ff0000"))
        assertTrue(html.contains("padding-left:4.0px"))
        assertTrue(html.contains("font-weight:700"))
        assertTrue(html.contains("text-transform:uppercase"))
    }

    @Test
    fun `semantic chapter fallback preserves all list items and marker styles`() {
        val first = "Chapter one"
        val second = "Chapter two"
        val book = SharedEpubBook(
            id = "book",
            fileName = "book.epub",
            title = "Book",
            chapters = listOf(
                SharedEpubChapter(
                    id = "toc",
                    title = "Contents",
                    plainText = "$first\n$second",
                    semanticBlocks = listOf(
                        SemanticList(
                            items = listOf(
                                SemanticListItem(
                                    text = first,
                                    spans = emptyList(),
                                    style = CssStyle(),
                                    elementId = null,
                                    cfi = null,
                                    startCharOffsetInSource = 0,
                                    itemMarkerImage = null
                                ),
                                SemanticListItem(
                                    text = second,
                                    spans = listOf(
                                        SemanticSpan(
                                            start = 0,
                                            end = second.length,
                                            style = CssStyle(),
                                            linkHref = "chap02.xhtml",
                                            tag = "a"
                                        )
                                    ),
                                    style = CssStyle(
                                        blockStyle = BlockStyle(
                                            padding = BoxBorders(left = 2.dp),
                                            listStyleImage = "icons/toc-dot.png"
                                        )
                                    ),
                                    elementId = null,
                                    cfi = null,
                                    startCharOffsetInSource = first.length + 1,
                                    itemMarkerImage = "icons/toc-dot.png"
                                )
                            ),
                            isOrdered = false,
                            style = CssStyle(
                                fontSize = 0.85.em,
                                blockStyle = BlockStyle(listStyleType = "none")
                            ),
                            elementId = null,
                            cfi = null
                        )
                    )
                )
            )
        )

        val html = ReaderHtmlDocumentBuilder.verticalChapterChunks(book, 0).joinToString("")

        val page = ReaderPage(0, 0, "Contents", second, first.length + 1, first.length + 1 + second.length)
        val visible = book.chapters.single().semanticBlocks.blocksForPage(page).single() as SemanticList
        assertEquals(second, visible.items.single().text)

        assertTrue(html.contains(first))
        assertTrue(html.contains(second))
        assertTrue(html.contains("list-style-type:none"))
        assertTrue(html.contains("font-size:0.85em"))
        assertTrue(html.contains("list-style-image:url(&#39;icons/toc-dot.png&#39;)"))
        assertTrue(html.contains("""<a href="chap02.xhtml" data-reader-link="true">Chapter two</a>"""))
    }

    @Test
    fun `locator offsets highlight only the requested occurrence`() {
        val text = "alpha beta alpha beta"
        val highlight = UserHighlight(
            id = "highlight-1",
            cfi = "desktop:0:11:16",
            text = "alpha",
            color = HighlightColor.YELLOW,
            colorArgb = 0xFF12ABEF.toInt(),
            chapterIndex = 0,
            locator = ReaderLocator(
                chapterIndex = 0,
                pageIndex = 0,
                startOffset = 11,
                endOffset = 16,
                textQuote = "alpha",
                cfi = "desktop:0:11:16"
            )
        )

        val html = text.textToParagraphHtml("", ReaderSearchOptions())
            .applyUserHighlights(listOf(highlight), 0, text.length)

        assertEquals(1, Regex("<span class=\"reader-user-highlight").findAll(html).count())
        assertTrue(html.contains("""alpha beta <span class="reader-user-highlight user-highlight-yellow" style="background-color:rgba(18,171,239,0.4) !important" data-reader-highlight-style="background" data-reader-highlight-color-argb="4279413743" data-reader-highlight-id="highlight-1" data-cfi="desktop:0:11:16" data-reader-start-offset="11" data-reader-end-offset="16">alpha</span> beta"""))
    }

    @Test
    fun `stored highlights split around paragraph markup`() {
        val text = "alpha\n\nbeta"
        val highlight = UserHighlight(
            id = "highlight-1",
            cfi = "desktop:0:0:${text.length}",
            text = "alpha beta",
            color = HighlightColor.YELLOW,
            chapterIndex = 0,
            locator = ReaderLocator(
                chapterIndex = 0,
                pageIndex = 0,
                startOffset = 0,
                endOffset = text.length,
                textQuote = "alpha beta",
                cfi = "desktop:0:0:${text.length}"
            )
        )

        val html = text.textToParagraphHtml("", ReaderSearchOptions())
            .applyUserHighlights(listOf(highlight), 0, text.length)

        assertEquals(2, Regex("<span class=\"reader-user-highlight").findAll(html).count())
        assertFalse(html.contains("<span class=\"reader-user-highlight user-highlight-yellow\" data-reader-highlight-id=\"highlight-1\" data-cfi=\"desktop:0:0:${text.length}\" data-reader-start-offset=\"0\" data-reader-end-offset=\"${text.length}\"><p"))
        assertFalse(html.contains("</p></span>"))
    }

    @Test
    fun highlightsWithIdenticalTextRespectBlockAndSourceCfi() {
        val text = "prefix  target suffix"
        fun page(index: Int, offset: Int, cfi: String, block: Int) = ReaderPage(
            index, 0, "One", text, offset, offset + text.length,
            semanticBlocks = listOf(
                SemanticParagraph(text, emptyList(), CssStyle(), null, cfi, startCharOffsetInSource = offset, blockIndex = block)
            )
        )
        val left = page(0, 100, "/4/2", 42)
        val right = page(1, 200, "/4/4", 43)
        for (cfi in listOf("android-locator:0:42:108", "/4/2:8|/4/2:14")) {
            val highlight = UserHighlight(
                id = "highlight", cfi = cfi, text = "target", color = HighlightColor.YELLOW, chapterIndex = 0,
                locator = ReaderLocator.fromLegacy(chapterIndex = 0, cfi = cfi, textQuote = "target")
            )
            assertTrue(highlight.belongsToPage(left), cfi)
            assertFalse(highlight.belongsToPage(right), cfi)
        }
    }

    @Test
    fun `highlight inline style declarations never carry box padding`() {
        val argb = 0xFF123456.toInt()
        assertFalse(highlightStyleDeclarations(HighlightStyle.BACKGROUND, argb).contains("padding"))
        assertFalse(highlightStyleDeclarations(HighlightStyle.UNDERLINE, argb).contains("padding"))
        assertFalse(highlightStyleDeclarations(HighlightStyle.WAVY_UNDERLINE, argb).contains("padding"))
        assertFalse(highlightStyleDeclarations(HighlightStyle.STRIKETHROUGH, argb).contains("padding"))
        // Background highlights are paint-only: background color, no box metrics.
        assertTrue(highlightStyleDeclarations(HighlightStyle.BACKGROUND, argb).contains("background-color"))
    }
}
