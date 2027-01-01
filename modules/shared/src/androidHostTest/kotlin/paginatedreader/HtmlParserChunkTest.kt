package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HtmlParserChunkTest {
    private val map = HtmlSourceMap()

    private fun parse(html: String): List<SemanticTextBlock> = htmlToSemanticBlocks(
        html, OptimizedCssRules(), TextStyle(fontSize = 16.sp), "chapter.xhtml", "",
        Density(1f), emptyMap(), Constraints(maxWidth = 400, maxHeight = 800), sourceMap = map,
    ).filterIsInstance<SemanticTextBlock>()

    @Test fun chunkBoundaryPreservesSupplementaryCharactersWithLinksAndTrace() {
        val prefix = "x".repeat(31_999)
        val blocks = parse("""<p><a href="#target"><b>$prefix😀end</b></a></p>""")
        assertEquals(listOf(prefix.length, 5), blocks.map { it.text.length })
        assertEquals("😀end", blocks.last().text)
        for (block in blocks) {
            assertTrue(block.spans.any { it.linkHref == "#target" && it.start == 0 && it.end == block.text.length })
        }
        val runs = map.runs(blocks.last().blockIndex)
        val sourceStart = map.text.indexOf("😀")
        assertEquals(listOf(sourceStart..sourceStart + 1), runs.mapNotNull { it.source(0, 2) })
        assertEquals(listOf(0..1), runs.mapNotNull { it.displayed(sourceStart, sourceStart + 2) })
    }

    @Test fun rubyCrossingBoundaryKeepsItsReadingAndNestedStyles() {
        val prefix = "a".repeat(31_000)
        val base = "字".repeat(1_500)
        val blocks = parse("""<p>$prefix<ruby><rb><em>$base</em></rb><rt>じ</rt></ruby>!</p>""")
        assertEquals(listOf(31_000, 1_501), blocks.map { it.text.length })
        val last = blocks.last()
        assertEquals(listOf(SemanticRuby(0, base.length, "じ")), last.rubies)
        assertTrue(last.spans.any { it.tag == "em" && it.start == 0 && it.end == base.length })
        assertTrue(blocks.first().spans.none { it.tag == "ruby" })
    }

    @Test fun rubyEndingExactlyAtBoundaryGetsItsReadingBeforeFlush() {
        val blocks = parse("<p>" + "a".repeat(31_999) + "<ruby>字<rt>じ</rt>本<rt>ほん</rt></ruby></p>")
        assertEquals(listOf(SemanticRuby(31_999, 32_000, "じ")), blocks.first().rubies)
        assertEquals(listOf(SemanticRuby(0, 1, "ほん")), blocks.last().rubies)
    }

    @Test fun oversizedRubyKeepsTextWithoutAttachingReadingToPartialBase() {
        val base = "字".repeat(32_001)
        val blocks = parse("<p><ruby>$base<rt>じ</rt>本<rt>ほん</rt></ruby></p>")
        assertEquals(listOf(32_000, 2), blocks.map { it.text.length })
        assertTrue(blocks.first().rubies.isEmpty())
        assertEquals(listOf(SemanticRuby(1, 2, "ほん")), blocks.last().rubies)
    }

    @Test fun headerKeepsTextPastFirstChunk() {
        val source = "a".repeat(32_000) + "end"
        val blocks = parse("<h2>$source</h2>")
        assertEquals(listOf(32_000, 3), blocks.map { it.text.length })
        assertEquals("end", blocks.last().text)
    }

    @Test fun capitalizeDoesNotMistakeTransformSliceForWordStart() {
        val source = "a".repeat(2_049)
        val blocks = parse("""<p><span style="text-transform:capitalize">$source</span></p>""")
        assertEquals("Aa", blocks.single().text.take(1) + blocks.single().text.takeLast(1))
    }
}
