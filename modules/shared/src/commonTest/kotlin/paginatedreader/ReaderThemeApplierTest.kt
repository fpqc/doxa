package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.readerThemeById
import kotlin.test.Test
import kotlin.test.assertEquals

class ReaderThemeApplierTest {

    @Test
    fun slateRemapsBlackButKeepsReadableGrayAndPublisherAccents() {
        val slate = requireNotNull(readerThemeById("slate"))
        fun parse(adapt: Boolean) = CssParser.parse(
            cssContent = "p { color: black } em { color: #ccc } b { color: #e00000 }",
            cssPath = null,
            baseFontSizeSp = 16f,
            density = 1f,
            constraints = Constraints(maxWidth = 400, maxHeight = 800),
            isDarkTheme = slate.isDark,
            themeBackgroundColor = slate.backgroundColor,
            themeTextColor = slate.textColor,
            adaptThemeColors = adapt,
        ).rules.byTag

        val tags = listOf("p", "em", "b")
        val raw = parse(false)
        val content = buildAnnotatedString {
            for (tag in tags) withStyle(raw.getValue(tag).single().style.spanStyle) { append(tag) }
        }
        val page = Page(listOf(ParagraphBlock(content = content, blockIndex = 0)))
        val themed = page.applyReaderThemeForDisplayPolicy(slate.isDark, slate.backgroundColor, slate.textColor)
        val paragraph = themed.content.single() as ParagraphBlock
        val expected = listOf(slate.textColor, Color(0xFFCCCCCC), Color(0xFFE00000))
        assertEquals(expected, paragraph.content.spanStyles.map { it.item.color })
        assertEquals(Color.Black, content.spanStyles.first().item.color)

        val direct = parse(true)
        assertEquals(expected, tags.map { direct.getValue(it).single().style.spanStyle.color })
    }

    @Test
    fun customDarkThemeUsesChosenInkWithoutChangingBackgroundThresholdsOrTransparency() {
        val ink = Color(0xFFDFD0B8)
        fun adapt(color: Color, background: Boolean = false) =
            CssParser.adaptColorForTheme(color, true, background, Color(0xFF333333), ink)
        assertEquals(ink, adapt(Color.Black))
        assertEquals(ink, adapt(ink))
        assertEquals(Color.Transparent, adapt(Color.Transparent))
        assertEquals(Color(0x80000000), adapt(Color(0x80000000)))
        assertEquals(Color(0xFF555555), adapt(Color(0xFF555555), background = true))
        assertEquals(Color.Transparent, adapt(Color(0xFF999999), background = true))
    }

    @Test
    fun recolorsPageWithoutMutatingSource() {
        val source = Page(
            listOf(
                ParagraphBlock(
                    content = buildAnnotatedString {
                        withStyle(SpanStyle(color = Color.Black)) { append("Hello") }
                    },
                    style = BlockStyle(
                        backgroundColor = Color.White,
                        borderTop = BorderStyle(width = 1.dp, color = Color.Black)
                    ),
                    blockIndex = 1
                )
            )
        )

        val themed = source.applyReaderThemeForDisplayPolicy(true, Color.Black, Color.White)
        val sourceParagraph = source.content.single() as ParagraphBlock
        val themedParagraph = themed.content.single() as ParagraphBlock

        assertEquals(Color.Black, sourceParagraph.content.spanStyles.single().item.color)
        assertEquals(Color.White, themedParagraph.content.spanStyles.single().item.color)
        assertEquals(Color.White, sourceParagraph.style.backgroundColor)
        assertEquals(Color.Transparent, themedParagraph.style.backgroundColor)
        assertEquals(Color.Black, sourceParagraph.style.borderTop?.color)
        assertEquals(Color.White, themedParagraph.style.borderTop?.color)
    }

    @Test
    fun recolorsUnderlineAndRoutesOnlyNonMathJaxSvgThroughPlatformAdapter() {
        val underlineColor = Color.Black.value.toString()
        val source = Page(
            listOf(
                TableBlock(
                    rows = listOf(
                        listOf(
                            TableCell(
                                content = listOf(
                                    ParagraphBlock(
                                        content = buildAnnotatedString {
                                            append("Hello")
                                            addStringAnnotation("CustomUnderline", "solid|$underlineColor|0", 0, 5)
                                        },
                                        blockIndex = 2
                                    ),
                                    MathBlock("book-svg", null, BlockStyle(), null, null, isFromMathJax = false, blockIndex = 3),
                                    MathBlock("mathjax-svg", null, BlockStyle(), null, null, isFromMathJax = true, blockIndex = 4)
                                )
                            )
                        )
                    ),
                    blockIndex = 1
                )
            )
        )

        val themed = source.applyReaderThemeForDisplayPolicy(true, Color.Black, Color.White) { svg, color ->
            "$svg:${color.value}"
        }
        val content = ((themed.content.single() as TableBlock).rows.single().single()).content
        val paragraph = content[0] as ParagraphBlock

        assertEquals(
            "solid|${Color.White.value}|0",
            paragraph.content.getStringAnnotations("CustomUnderline", 0, 5).single().item
        )
        assertEquals("book-svg:${Color.White.value}", (content[1] as MathBlock).svgContent)
        assertEquals("mathjax-svg", (content[2] as MathBlock).svgContent)
    }
}
