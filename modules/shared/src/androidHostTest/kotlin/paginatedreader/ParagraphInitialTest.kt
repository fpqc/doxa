package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ParagraphInitialTest {
    private val density = Density(2f)
    private val bounds = Constraints(maxWidth = 720, maxHeight = 1440)
    private val base = TextStyle(fontSize = 20.sp, lineHeight = 28.sp)
    private val resources = object : HtmlResourceResolver by NoOpHtmlResourceResolver {
        override fun resolvePath(chapterAbsPath: String, extractionBasePath: String, src: String) = src
    }
    private val styler = SharedContentStyler(
        baseTextStyle = base, fontFamilyMap = emptyMap(), density = density, isDarkTheme = false,
        themeBackgroundColor = Color.White, themeTextColor = Color.Black,
        applyThemeToSvg = { it }, embedImagesInSvg = { it }
    )

    private fun parse(
        body: String, map: HtmlSourceMap = HtmlSourceMap(), css: String = "img.cap { height: 1em }",
        fonts: HtmlFontFamilyLoader = NoOpHtmlFontFamilyLoader
    ): List<SemanticBlock> {
        val defaults = CssParser.parse(
            cssContent = UserAgentStylesheet.default, cssPath = null, baseFontSizeSp = 20f,
            density = density.density, constraints = bounds, isDarkTheme = false
        ).rules
        val rules = CssParser.parse(
            cssContent = css, cssPath = "book.css", baseFontSizeSp = 20f,
            density = density.density, constraints = bounds, isDarkTheme = false
        ).rules
        return htmlToSemanticBlocks(
            html = "<body>$body</body>", cssRules = defaults.merge(rules), textStyle = base, chapterAbsPath = "chapter.xhtml",
            extractionBasePath = "", density = density, fontFamilyMap = emptyMap(), constraints = bounds,
            imageDimensionsCache = mapOf("cap.png" to (180f to 120f), "i.png" to (26f to 18f)),
            resourceResolver = resources, sourceMap = map, fontFamilyLoader = fonts
        )
    }

    @Test
    fun initialUsesTheImageAspectAndOnlyItsOwnParagraphWithoutChangingSourceOffsets() {
        val map = HtmlSourceMap()
        val source = parse(
            """<p id="opening"><img class="cap" id="initial" src="cap.png" alt="I">remember.</p><p>Later.</p>""",
            map
        )
        val image = assertIs<SemanticImage>(source[0])
        val text = assertIs<SemanticParagraph>(source[1])
        assertEquals(map.text.indexOf('\uFFFC'), map.objects[image.blockIndex])
        assertEquals(map.text.indexOf("remember."), map.runs(text.blockIndex).first().from)

        val blocks = styler.style(source)
        assertEquals(2, blocks.size)
        val initial = assertIs<WrappingContentBlock>(blocks.first())
        assertEquals(30.dp, initial.floatedImage.style.width)
        assertEquals("left", initial.floatedImage.style.float)
        assertEquals("initial", initial.floatedImage.elementId)
        assertEquals(image.blockIndex, initial.floatedImage.blockIndex)
        val line = initial.paragraphsToWrap.single()
        assertEquals("remember.", line.content.text)
        assertEquals("opening", line.elementId)
        assertEquals(text.blockIndex, line.blockIndex)
        assertEquals(text.cfi, line.cfi)
        assertEquals("Later.", assertIs<ParagraphBlock>(blocks.last()).content.text)
    }

    @Test
    fun imageParagraphKeepsOnlyPublicationSpacingAndTheSameSourceObject() {
        val map = HtmlSourceMap()
        val blocks = styler.style(parse(
            """<p class="chapter"><img id="banner" src="cap.png"></p><p>Opening line.</p>""",
            map, css = ".chapter { margin-bottom: 2em; padding-bottom: .5em }"
        ))
        assertEquals(2, blocks.size)
        val image = assertIs<ImageBlock>(blocks.first())
        assertEquals("banner", image.elementId)
        assertEquals(map.text.indexOf('\uFFFC'), map.objects[image.blockIndex])
        assertEquals(0.dp, image.style.margin.top)
        assertEquals(40.dp, image.style.margin.bottom)
        assertEquals(10.dp, image.style.padding.bottom)
        assertEquals("Opening line.", assertIs<ParagraphBlock>(blocks.last()).content.text)
    }

    @Test
    fun blockImageMarginsCollapseOnceAndUnstyledArtGetsNoParagraphGap() {
        fun image(html: String) = assertIs<ImageBlock>(styler.style(parse(html)).single()).style
        val bare = image("""<p><img src="cap.png"></p>""")
        assertEquals(BoxBorders(), bare.margin)
        val banner = image("""<p style="margin: 2em 0"><img src="cap.png" style="display:block; margin: 1em 0 3em"></p>""")
        assertEquals(40.dp, banner.margin.top)
        assertEquals(60.dp, banner.margin.bottom)
        val padded = image("""<p style="margin-bottom:2em; padding-bottom:1em"><img src="cap.png" style="display:block; margin-bottom:1em"></p>""")
        assertEquals(60.dp, padded.margin.bottom)
        assertEquals(20.dp, padded.padding.bottom)
    }

    @Test
    fun onlyBaselineAlignedHeadingImagesReserveMeasuredDescentInsideTheMargin() {
        val fonts = object : HtmlFontFamilyLoader by NoOpHtmlFontFamilyLoader {
            override fun headingDescent(family: String, size: Float, lineHeight: Float, density: Float): Float {
                assertEquals("sans-serif", family)
                assertEquals(35f, size)
                assertEquals(42f, lineHeight)
                return 9f
            }
        }
        fun heading(image: String) = parse(
            """<h1><a href="#toc"><img src="cap.png"/></a></h1>""",
            css = "h1 { font-family: sans-serif; font-size: 1.75em; line-height: 1.2em; margin-bottom: .5em; padding-bottom: 2px } img { $image }",
            fonts = fonts
        ).single().style.blockStyle
        val inline = heading("display: inline")
        assertEquals(17.5.dp, inline.margin.bottom)
        assertEquals(11.dp, inline.padding.bottom)
        assertEquals(2.dp, heading("display: block").padding.bottom)
        assertEquals(2.dp, heading("display: inline; vertical-align: bottom").padding.bottom)
        assertEquals(2.dp, heading("display: inline; vertical-align: middle").padding.bottom)
    }

    @Test
    fun linkedChapterImageUsesTheHeadingEmExactlyOnceInPageFill() = kotlinx.coroutines.test.runTest {
        val css = """
            body { font-size: 1em; line-height: 1.2em }
            p { display: block; margin: 0; text-indent: 20pt }
            .noindent { text-indent: 0 }
            h1 { font-size: 1.55em; margin-top: 2em; margin-bottom: 1em; line-height: 1.2em }
            h1.chapter-number { font-size: 1.75em; margin-top: 0%; margin-bottom: .5em; text-align: right }
            img { display: inline }
            .width { width: 80%; text-align: right }
        """
        val blocks = styler.style(parse(
            """<h1 class="chapter-number"><a id="page-1"/><a href="toc.xhtml#one"><img class="width" src="cap.png"/></a></h1><p class="noindent">Opening.</p>""",
            css = css
        ))
        val heading = assertIs<FlexContainerBlock>(blocks.first())
        assertEquals(0.dp, heading.style.margin.top)
        assertEquals(17.5.dp, heading.style.margin.bottom)
        val image = assertIs<ImageBlock>(heading.children.single())
        assertEquals(BoxBorders(), image.style.margin)

        val provider = object : BlockMeasurementProvider {
            override suspend fun measure(block: ContentBlock) = 100
            override suspend fun split(block: ParagraphBlock, availableHeight: Int) = null
            override suspend fun split(block: WrappingContentBlock, availableHeight: Int) = null
            override suspend fun split(block: TableBlock, availableHeight: Int) = null
            override suspend fun split(block: FlexContainerBlock, availableHeight: Int) = null
            override suspend fun split(block: ChantScoreBlock, availableHeight: Int) = null
        }
        val page = paginateReaderBlocks(blocks, 235, provider, density).single()
        assertEquals(0.dp, page.content.first().style.margin.bottom)
        assertEquals(17.5.dp, page.content.last().style.margin.top)
        assertEquals(235, page.content.sumOf { it.expectedHeight })
    }

    @Test
    fun imageHeadingMarginRespectsTheWinningUnitOnEachEdge() {
        fun heading(inline: String) = styler.style(parse(
            """<h1 style="$inline"><img src="cap.png"/></h1>""",
            css = "h1 { font-size: 2em; margin: .25em 0 .5em }"
        )).single().style.margin
        assertEquals(BoxBorders(top = 10.dp, bottom = 20.dp), heading(""))
        assertEquals(BoxBorders(top = 10.dp, bottom = 10.dp), heading("margin-bottom: .5rem"))
        assertEquals(BoxBorders(), heading("margin: 0"))
    }

    @Test
    fun anUnsizedSmallRasterKeepsItsIntrinsicWidth() {
        val block = styler.style(parse("""<p><img src="i.png"> remember.</p>""")).single()
        assertEquals(26.dp, assertIs<WrappingContentBlock>(block).floatedImage.style.width)
    }

    @Test
    fun unrelatedImagesStayOutOfTheInitialLayout() {
        for (html in listOf(
            """<p><img src="i.png"></p><p>Caption.</p>""",
            """<p><img src="i.png" style="display:block">Caption.</p>""",
            """<p><img src="cap.png">Large plate.</p>""",
            """<p><img src="unknown.png">No dimensions.</p>""",
            """<p>Before <img src="i.png">after.</p>""",
            """<p><img src="i.png"><br>Caption.</p>""",
            """<p dir="rtl"><img src="i.png">Title.</p>"""
        )) {
            val blocks = styler.style(parse(html))
            assertTrue(blocks.any { it is ImageBlock }, html)
            assertTrue(blocks.none { it is WrappingContentBlock }, html)
        }
    }
}
