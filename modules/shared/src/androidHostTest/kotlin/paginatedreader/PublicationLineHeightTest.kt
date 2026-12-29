package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals

class PublicationLineHeightTest {
    private val base = TextStyle(fontSize = 24.sp, lineHeight = 36.sp)

    private fun leading(css: String, body: String): List<Float> {
        val bounds = Constraints(maxWidth = 400, maxHeight = 800)
        val rules = CssParser.parse(
            cssContent = css, cssPath = "book.css", baseFontSizeSp = 24f,
            density = 1f, constraints = bounds, isDarkTheme = false
        ).rules
        return htmlToSemanticBlocks(
            html = "<body>$body</body>", cssRules = rules, textStyle = base,
            chapterAbsPath = "chapter.xhtml", extractionBasePath = "", density = Density(1f),
            fontFamilyMap = emptyMap(), constraints = bounds
        ).filterIsInstance<SemanticParagraph>().map {
            resolveReaderParagraphStyle(base, it.style, true, ReaderParagraphTypography()).lineHeight.value
        }
    }

    @Test
    fun zeroLeadingDoesNotCollapseTheFollowingParagraph() {
        assertEquals(listOf(0f, 36f), leading(
            ".ornament { line-height: 0 }",
            """<p class="ornament">*</p><p>The next paragraph wraps onto several lines.</p>"""
        ))
    }

    @Test
    fun aNestedDeclarationStopsAtItsOwnParent() {
        assertEquals(listOf(30f, 48f, 36f), leading(
            "div { line-height: 2 } .tight { line-height: 1.25 }",
            """<div><p class="tight">Caption</p><p>Inside</p></div><p>Outside</p>"""
        ))
    }

    @Test
    fun absoluteLeadingUsesTheDeclaringFontSizeAndScalesForChildren() {
        assertEquals(listOf(15f, 30f, 36f), leading(
            "div { font-size: 50%; line-height: 15px } .larger { font-size: 2em }",
            """<div><p>Caption</p><p class="larger">Larger</p></div><p>Body</p>"""
        ))
    }
}
