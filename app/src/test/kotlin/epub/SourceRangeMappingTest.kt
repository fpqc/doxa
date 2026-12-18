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
class SourceRangeMappingTest {
    private fun parse(html: String, css: String = "", width: Int = 400): Pair<HtmlSourceMap, List<SemanticTextBlock>> {
        val constraints = Constraints(maxWidth = width, maxHeight = 800)
        fun rules(value: String) = CssParser.parse(value, null, 16f, 1f, constraints, false).rules
        val map = HtmlSourceMap()
        val result = htmlToSemanticBlocks(html, rules(UserAgentStylesheet.default).merge(rules(css)),
            TextStyle(fontSize = 16.sp), "a.xhtml", "", Density(1f), emptyMap(), constraints, sourceMap = map)
        return map to result.filterIsInstance<SemanticTextBlock>()
    }

    @Test fun hiddenInlineAndWholeBlocksDoNotRenumberARepeatedWord() {
        val html = """<p>same</p><p class="x">same</p><p>same <span class="x">same </span><b id="here">same</b></p>"""
        val css = "@media (max-width: 400px) { .x { display: none } }"
        val (small, a) = parse(html, css)
        val (large, b) = parse(html, css, 401)
        assertEquals(small.text, large.text)
        assertEquals(small.anchors, large.anchors)
        val start = small.anchors.getValue("here")
        assertEquals(small.text.lastIndexOf("same"), start)
        assertEquals(2, a.size)
        assertEquals(3, b.size)
        for ((map, block) in listOf(small to a.last(), large to b.last())) {
            val runs = map.runs(block.blockIndex)
            val left = block.text.lastIndexOf("same")
            assertEquals(listOf(left until left + 4), runs.mapNotNull { it.displayed(start, start + 4) })
            assertEquals(listOf(start until start + 4), runs.mapNotNull { it.source(left, left + 4) })
        }
        assertTrue(small.runs(a.last().blockIndex).none { it.displayed(start - 5, start) != null })
    }

    @Test fun whitespaceAndCaseExpansionHaveBiasedEndpoints() {
        val (map, blocks) = parse("<p>A   B <span>stra\u00dfe</span></p>", "span {text-transform: uppercase}")
        val block = blocks.single()
        assertEquals("A B STRASSE", block.text)
        val runs = map.runs(block.blockIndex)
        assertEquals(1..3, runs.mapNotNull { it.source(1, 2) }.single())
        assertEquals(1..1, runs.mapNotNull { it.displayed(2, 3) }.single())
        val at = map.text.indexOf('\u00df')
        assertEquals(8..9, runs.mapNotNull { it.displayed(at, at + 1) }.single())
        assertEquals(at..at, runs.mapNotNull { it.source(9, 10) }.single())
    }

    @Test fun generatedQuotesOwnNoAuthoredCharacters() {
        val (map, blocks) = parse("<p><q>Alpha</q> after</p>")
        val block = blocks.single()
        assertEquals("\u201cAlpha\u201d after", block.text)
        val runs = map.runs(block.blockIndex)
        assertTrue(runs.none { it.source(0, 1) != null || it.source(6, 7) != null })
        assertEquals(0..4, runs.mapNotNull { it.source(1, 6) }.single())
        assertEquals(8..12, runs.mapNotNull { it.displayed(6, 11) }.single())
    }

    @Test fun longEqualChunksAndRepeatedParagraphsKeepDistinctAddresses() {
        val (map, blocks) = parse("<p>" + "a".repeat(64005) + "</p><p>aaaaa</p>")
        assertEquals(4, blocks.size)
        assertEquals(listOf(0, 32000, 64000, 64006), blocks.map { map.runs(it.blockIndex).single().from })
        assertEquals(32000..32003, map.runs(blocks[1].blockIndex).single().source(0, 4))
    }

    @Test fun defaultHiddenAnchorStillExistsAndFirstDuplicateWins() {
        val (map, blocks) = parse("""<p id="dup">First</p><p id="dup">Last</p><img id="art" src="x"/>""",
            "#dup { display: none }")
        assertTrue(blocks.isEmpty())
        assertEquals(0, map.anchors["dup"])
        assertEquals("First\nLast\n\uFFFC", map.text)
        assertEquals(11, map.anchors["art"])
    }

    @Test fun effectiveNestedConditionsRetainSlotsAndRespectBothAxes() {
        val css = """
            @media (max-width:400px) {
                @media (min-height:800px) and (orientation:portrait) { p {display:none} }
            }
            @media print { p {display:none} }
            @media (prefers-color-scheme:dark), (orientation:landscape) { p {display:none} }
        """
        fun outcomes(w: Int, h: Int, dark: Boolean = false, print: Boolean = false): List<Boolean> {
            val media = SourceMedia(print)
            CssParser.parse(css, null, 16f, 1f, Constraints(maxWidth = w, maxHeight = h), dark, media = media)
            assertEquals(listOf(null, 0, null, null), media.ordered.map { it.parent })
            return media.outcomes
        }
        assertEquals(listOf(true, true, false, false), outcomes(400, 800))
        assertEquals(outcomes(400, 800), outcomes(320, 900))
        assertEquals(listOf(false, false, false, false), outcomes(401, 800))
        assertEquals(listOf(true, false, false, true), outcomes(400, 799, dark = true))
        assertEquals(listOf(false, false, true, true), outcomes(800, 400, print = true))
    }

    @Test fun conditionalRevealKeepsAHiddenBookmarkAndFileLocalIds() {
        val html = """<p>Read <span id="x">this</span> now.</p>"""
        val css = "#x {display:none} @media (min-width:401px) { #x {display:inline} }"
        val (wide, shown) = parse(html, css, 401)
        val (small, hidden) = parse(html, css)
        val (other, _) = parse("""<p id="x">Different file</p>""")
        val point = SourcePoint(0, wide.anchors.getValue("x"))
        assertNotEquals(point, SourcePoint(1, other.anchors.getValue("x")))
        assertEquals(point.offset, small.anchors["x"])
        assertEquals("this", small.text.substring(point.offset, point.offset + 4))
        assertTrue(small.runs(hidden.single().blockIndex).none { it.displayed(point.offset, point.offset + 4) != null })
        val block = shown.single()
        val range = wide.runs(block.blockIndex).mapNotNull { it.displayed(point.offset, point.offset + 4) }.single()
        assertEquals("this", block.text.substring(range))
    }

    @Test fun ordinaryAndRecordedMediaAgreeOnHeightAndOrientation() {
        val css = "@media (orientation: landscape) and (max-height: 500px) { p { display:none } }"
        val html = "<p>Portrait</p>"
        assertEquals("Portrait", parse(html, css).second.single().text)
        val media = SourceMedia()
        val constraints = Constraints(maxWidth = 400, maxHeight = 800)
        fun rules(value: String) = CssParser.parse(value, null, 16f, 1f, constraints, false, media = media).rules
        val blocks = htmlToSemanticBlocks(html, rules(UserAgentStylesheet.default).merge(rules(css)),
            TextStyle(fontSize = 16.sp), "a.xhtml", "", Density(1f), emptyMap(), constraints)
        assertEquals("Portrait", blocks.filterIsInstance<SemanticTextBlock>().single().text)
    }

    @Test fun earlierConditionalDepthAffectsAnUnconditionalQuoteInAnotherBlock() {
        val html = """<p class="lead">First</p><p><q>Later</q></p>"""
        val css = ".lead::before {content: no-open-quote} @media (max-width:400px) { .lead {display:none} }"
        val (small, a) = parse(html, css, 400)
        val (large, b) = parse(html, css, 401)
        assertEquals(small.text, large.text)
        assertEquals("\u201cLater\u201d", a.last().text)
        assertEquals("\u2018Later\u2019", b.last().text)
        assertEquals(small.runs(a.last().blockIndex), large.runs(b.last().blockIndex))
    }

    @Test fun ebookmakerPlaceholderIsGeneratedButItsCaptionIsAuthored() {
        val (map, blocks) = parse("""<p>Intro</p><div class="figcenter"><span id="img_a"></span></div>
            <p>Middle</p><div class="figcenter"><span id="img_b">A   ship</span></div>""")
        val figures = blocks.filter { it.text.startsWith("[Illustration]") }
        assertEquals(listOf("[Illustration]", "[Illustration] A ship"), figures.map { it.text })
        for ((i, id) in listOf("img_a", "img_b").withIndex()) {
            val first = map.runs(figures[i].blockIndex).first()
            assertEquals(map.anchors.getValue(id), first.from)
            assertEquals(first.from, first.until)
        }
        val at = map.text.indexOf("ship")
        val left = figures.last().text.indexOf("ship")
        assertEquals(listOf(at until at + 4), map.runs(figures.last().blockIndex).mapNotNull { it.source(left, left + 4) })
    }

    @Test fun oneTapeReplaysSilentOperationsAcrossBlockBoundaries() {
        val html = """<style>
            .lead::before {content: no-open-quote}
            @media (max-width:400px) { .lead {display:none} }
            </style><p class="lead">First</p><p><q id="target">Later</q></p>"""
        val source = ConditionalSource.compile(html, emptyList())
        val word = source.anchors.getValue("target")
        for (width in listOf(400,401,800,320)) {
            val displayed = source.project(Constraints(maxWidth=width,maxHeight=800))
            val expected = parse(html, width=width).second.joinToString("\n") { it.text }
            assertEquals(expected, displayed.text)
            val range = displayed.runs.mapNotNull { it.displayed(word,word+5) }.single()
            assertEquals("Later", displayed.text.substring(range))
        }
    }

    @Test fun hiddenInlineCascadeAndNestedConditionsSurviveRepeatedProjection() {
        val css = """.x {display:none}
            @media (orientation:landscape) { @media (min-height:400px) { .x {display:inline} } }
            @media (prefers-color-scheme:dark) { .x {display:none !important} }"""
        val source = ConditionalSource.compile("""<p>One <span class="x">two </span><b id="here">three</b></p>""", listOf(css))
        val point = source.anchors.getValue("here")
        fun project(w: Int,h: Int,dark: Boolean=false) = source.project(Constraints(maxWidth=w,maxHeight=h),dark)
        val wide = project(800,400)
        assertSame(wide,project(900,450))
        assertEquals("One two three",wide.text)
        assertEquals("One three",project(800,399).text)
        assertEquals("One three",project(400,400).text)
        val dark = project(800,400,true)
        assertEquals("One three",dark.text)
        assertEquals(point, dark.runs.last().from)
        assertEquals(point, wide.runs.last().from)
        assertEquals("One two three",project(800,400).text)
    }

    @Test fun conditionalCloseUnderflowAndLanguageAreDocumentScoped() {
        val html = """<p class="lead">A</p><p lang="ja"><q>B</q></p>"""
        val css = """.lead::before {content:no-close-quote}
            @media (max-height:600px) { .lead::after {content:no-open-quote} }"""
        val source = ConditionalSource.compile(html,listOf(css))
        fun show(h: Int) = source.project(Constraints(maxWidth=320,maxHeight=h)).text
        assertEquals("A\n\u300cB\u300d",show(601))
        assertEquals("A\n\u300eB\u300f",show(600))
        assertEquals("A\n\u300cB\u300d",show(601))
    }

    @Test fun staticProjectionKeepsPublishedBlockOffsetsAcrossReflow() {
        val source = ConditionalSource.compile("<p>Before</p><p><q>Word</q> after</p>", emptyList())
        val view = source.project(Constraints(maxWidth=300,maxHeight=600))
        assertSame(view,source.project(Constraints(maxWidth=900,maxHeight=400),true))
        assertEquals("Before\n\u201cWord\u201d after", view.text)
        assertEquals(7..10, view.runs.mapNotNull { it.source(8,12) }.single())
    }

    @Test fun explicitEnglishAndAutoIgnoreSystemLocale() {
        val original = java.util.Locale.getDefault()
        try {
            for (locale in listOf(java.util.Locale.FRANCE, java.util.Locale.JAPAN, java.util.Locale("tr","TR"))) {
                java.util.Locale.setDefault(locale)
                val html = """<p lang="en-GB"><q>A</q> <q lang="ja">B</q> <q>C</q></p>"""
                val css = """p {quotes: "[" "]"} q {quotes:auto}"""
                val expected = "\u201cA\u201d \u300cB\u300d \u201cC\u201d"
                assertEquals(expected, parse(html,css).second.single().text)
                val source = ConditionalSource.compile(html,listOf(css,"@media (max-height:10px){p{display:none}}"),"fr")
                assertEquals(expected,source.project(Constraints(maxWidth=400,maxHeight=800)).text)
                assertEquals("\u201cA\u201d",ConditionalSource.compile("<p><q>A</q></p>",emptyList(),"en")
                    .project(Constraints()).text)
            }
        } finally { java.util.Locale.setDefault(original) }
    }

    @Test fun regionalAndScriptPairsAreResolvedFromContent() {
        for ((lang, marks) in mapOf(
            "ru" to "\u00ab\u00bb\u201e\u201c", "uk" to "\u00ab\u00bb\u201e\u201c",
            "it" to "\u00ab\u00bb\u201c\u201d", "pt_PT" to "\u00ab\u00bb\u201c\u201d",
            "pt-BR" to "\u201c\u201d\u2018\u2019", "zh-Hant" to "\u300c\u300d\u300e\u300f",
            "zh-TW" to "\u300c\u300d\u300e\u300f", "zh-Hans" to "\u201c\u201d\u2018\u2019",
            "ar" to "\u201d\u201c\u2019\u2018", "fa" to "\u00ab\u00bb\u2039\u203a"
        )) {
            val html = """<p lang="$lang"><q>A<q>B</q></q></p>"""
            assertEquals(lang, marks[0]+"A"+marks[2]+"B"+marks[3]+marks[1],parse(html).second.single().text)
        }
    }

    @Test fun constantPrintExclusionKeepsScreenBlockAndBreakSemantics() {
        val html = "<div><p>A<br>B</p><p>C</p></div>"
        val css = "@media print { p { display:none } }"
        val view = ConditionalSource.compile(html,listOf(css)).project(Constraints(maxWidth=400,maxHeight=800))
        assertEquals("A\nB\nC",view.text)
        assertEquals(parse(html,css).second.joinToString("\n") { it.text },view.text)
    }

    private fun compareResponsiveBody(body: String) {
        val css = "@media (max-width:400px) { .lead {display:none} }"
        val html = """<p class="lead">First</p>""" + body
        val compiled = ConditionalSource.compile(html,listOf(css))
        for (width in listOf(400,401)) {
            val (_,blocks) = parse(html,css,width)
            val expected = blocks.joinToString("\n") { it.text }
            val view = compiled.project(Constraints(maxWidth=width,maxHeight=800))
            assertEquals(expected, view.text)
        }
    }

    @Test fun responsiveImagePlaceholder() {
        compareResponsiveBody("""<div class="figcenter"><span id="img_a">Sea</span></div>""")
    }

    @Test fun responsiveRuby() {
        compareResponsiveBody("<p><ruby>base<rt>reading</rt></ruby></p>")
    }

    @Test fun responsivePreformatted() {
        compareResponsiveBody("<pre> abc\n    def</pre>")
    }

    @Test fun responsiveSoftBreak() {
        compareResponsiveBody("<p>A <br> B</p>")
    }

    @Test fun mediaPaddingChangesTheGeneratedLabelWithoutChangingDisplay() {
        val body = """<div class="figcenter"><span id="img_a">Sea</span></div>"""
        val css = "@media (max-width:400px) { .figcenter {padding:1px} }"
        fun render(w: Int): Pair<String,String> {
            val bounds = Constraints(maxWidth=w,maxHeight=800)
            val map = HtmlSourceMap()
            fun rules(s: String) = CssParser.parse(s, null, 16f, 1f, bounds, false).rules
            val blocks = htmlToSemanticBlocks(body,rules(UserAgentStylesheet.default).merge(rules(css)),
                TextStyle(fontSize=16.sp),"a.xhtml","",Density(1f),emptyMap(),bounds,sourceMap=map)
            val texts = blocks.flatMap { if (it is SemanticFlexContainer) it.children else listOf(it) }
            return map.text to texts.filterIsInstance<SemanticTextBlock>().single().text
        }
        val narrow = render(400)
        val wide = render(401)
        assertEquals(narrow.first,wide.first)
        assertEquals("Sea",narrow.second)
        assertEquals("[Illustration] Sea",wide.second)
        val source = ConditionalSource.compile(body, listOf(css))
        for (width in listOf(400,401,400)) {
            assertEquals(render(width).second,source.project(Constraints(maxWidth=width,maxHeight=800)).text)
        }
    }
}
