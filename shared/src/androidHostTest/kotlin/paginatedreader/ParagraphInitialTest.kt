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

    private fun parse(body: String, map: HtmlSourceMap = HtmlSourceMap()): List<SemanticBlock> {
        val rules = CssParser.parse(
            cssContent = "img.cap { height: 1em }", cssPath = "book.css", baseFontSizeSp = 20f,
            density = density.density, constraints = bounds, isDarkTheme = false
        ).rules
        return htmlToSemanticBlocks(
            html = "<body>$body</body>", cssRules = rules, textStyle = base, chapterAbsPath = "chapter.xhtml",
            extractionBasePath = "", density = density, fontFamilyMap = emptyMap(), constraints = bounds,
            imageDimensionsCache = mapOf("cap.png" to (180f to 120f), "i.png" to (26f to 18f)),
            resourceResolver = resources, sourceMap = map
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
