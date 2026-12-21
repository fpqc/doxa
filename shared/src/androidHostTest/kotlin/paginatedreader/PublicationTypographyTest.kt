package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals

class PublicationTypographyTest {
    @Test
    fun nestedContentsLinksResolveRelativeSizeBeforeComputingLeading() {
        val bounds = Constraints(maxWidth = 400, maxHeight = 800)
        val base = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
        val rules = CssParser.parse(
            cssContent = "body { line-height: 1.48 } nav ol ol { font-size: .94em } li.small { font-size: 90% }",
            cssPath = "book.css", baseFontSizeSp = 16f, density = 1f, constraints = bounds, isDarkTheme = false
        ).rules
        val blocks = htmlToSemanticBlocks(
            html = """<html><body><nav><ol><li>Part II<ol>
                <li><a href="ch17.xhtml">Of the causes, generation, and definition of a commonwealth</a></li>
                <li class="small">Of the rights of sovereigns by institution</li>
                </ol></li></ol></nav></body></html>""",
            cssRules = rules, textStyle = base, chapterAbsPath = "contents.xhtml",
            extractionBasePath = "", density = Density(1f), fontFamilyMap = emptyMap(), constraints = bounds
        )
        val items = blocks.filterIsInstance<SemanticList>().single().items
        assertEquals(3, items.size)
        for ((item, size) in items.drop(1).zip(listOf(16f * .94f, 16f * .94f * .9f))) {
            val paragraph = resolveReaderParagraphStyle(base, item.style, false, ReaderParagraphTypography())
            assertEquals(size * 1.48f, paragraph.lineHeight.value, .001f)
            assertEquals(TextUnitType.Sp, item.style.fontSize.type)
            assertEquals(size, item.style.fontSize.value, .001f)
        }
    }
}
