package io.github.fpqc.doxa.epub

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.paginatedreader.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceHtmlWorkTest {
    private val html = """
        <html lang="en"><head><style>
        section::before { content: 'prefix' }
        section::after { content: 'suffix' }
        .begin::before { content: open-quote }
        .end::after { content: close-quote }
        p + p em { text-transform: uppercase }
        p:nth-child(3)::first-letter { color: red }
        .end { page-break-after: always }
        @media (max-width:400px) { p.hide { display:none } }
        </style></head><body><section> leading <b>text</b>
        <p class="begin">Opening</p>
        <p><q>nested</q> <em id="anchor">straße</em></p>
        <p class="end">Ending</p>
        <p class="hide">Wide only</p>
        <p lang="ja"><q>日本語</q></p>
        <div><p><ruby>水<rt>みず</rt></ruby></p><p><a href="#anchor">return</a></p></div>
        <p><b>${"word ".repeat(6800)}</b> tail</p>
        <p>Final</p> closing <i>run</i></section></body></html>
    """.trimIndent()

    @Test fun orderedProjectionPreservesDepthVisibilityAndAnchors() {
        val reference = ConditionalSource.compile(html, emptyList(), "en")
        for (count in listOf(2, 4)) {
            val actual = ConditionalSource.compile(html, emptyList(), "en", HtmlWork(8, count))
            assertEquals(reference.text, actual.text)
            assertEquals(reference.anchors, actual.anchors)
            for (width in listOf(600, 320, 600)) {
                val bounds = Constraints(maxWidth = width, maxHeight = 720)
                val expected = reference.project(bounds)
                assertTrue(expected.text.contains("‘nested’"))
                assertEquals(width > 400, expected.text.contains("Wide only"))
                assertEquals(expected, actual.project(bounds))
            }
        }
    }

    @Test fun spansCfisAndSourceRunsMatchAcrossOversizedBlocks() {
        val bounds = Constraints(maxWidth = 600, maxHeight = 720)
        val ua = CssParser.parse(UserAgentStylesheet.default, null, 16f, 1f, bounds, false)
        fun parse(map: HtmlSourceMap, work: HtmlWork?) = htmlToSemanticBlocks(
            html, ua.rules, TextStyle(fontSize = 16.sp), "", "", Density(1f), emptyMap(), bounds,
            bookLanguage = "en", sourceMap = map, media = SourceMedia(), work = work)
        val original = HtmlSourceMap()
        val expected = parse(original, null)
        for (work in listOf(HtmlWork(1, 2), HtmlWork(23, 4))) {
            val mapped = HtmlSourceMap()
            assertEquals(expected, parse(mapped, work))
            expected.filterIsInstance<SemanticTextBlock>().forEach {
                assertEquals(original.runs(it.blockIndex), mapped.runs(it.blockIndex))
            }
        }
    }
}
