package io.github.fpqc.doxa.epub

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.epub.stream.SourceRange
import io.github.fpqc.doxa.epub.stream.SourceText
import io.github.fpqc.doxa.epub.stream.SourceVisibility
import io.github.fpqc.doxa.epub.stream.SourceVisibilityCache
import io.github.fpqc.doxa.paginatedreader.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SourceProjectionTest {
    private fun projected(width: Int, font: Int = 16, css: String = SourceFixtures.condition): List<SemanticTextBlock> {
        val constraints = Constraints(maxWidth = width, maxHeight = 800)
        fun rules(text: String) = CssParser.parse(text, null, font.toFloat(), 1f, constraints, false).rules
        return androidHtmlToSemanticBlocks(
            SourceFixtures.responsiveBody, rules(UserAgentStylesheet.default).merge(rules(css)), TextStyle(fontSize = font.sp),
            "s0.xhtml", "", Density(1f), emptyMap(), constraints
        ).filterIsInstance<SemanticTextBlock>()
    }

    @Test fun existingProjectionDoesNotRetainFullOffsets() {
        val narrow = projected(400)
        val wide = projected(401)
        assertEquals(listOf("First.", "Before after."), narrow.map { it.text })
        assertEquals(listOf("First.", "Wide only.", "Before after."), wide.map { it.text })
        assertNotEquals(wide.last().blockIndex, narrow.last().blockIndex)
        assertNotEquals(semanticTextOffset(narrow, narrow.last().blockIndex, 7),
            semanticTextOffset(wide, wide.last().blockIndex, 7))
    }

    @Test fun fullSourceKeepsBookmarkHighlightAndTocPointWhileVisibilityChanges() {
        val full = projected(400, css = "")
        val source = SourceText.build(0, "en", full.asSequence().map { it.text })
        val original = source.text
        val ids = source.sentences.map { it.id }
        val bookmark = source.point(2, 7)
        val highlight = SourceRange(bookmark, bookmark.offset + 5)
        val toc = SourceToc.resolve(listOf(SourceDocument(0, "s0.xhtml", "File")),
            listOf(EpubTocEntry("Middle", "s0.xhtml", "inside", 0)), emptyList()) {
            full.last().spans.asSequence().mapNotNull { span ->
                span.elementId?.let { it to source.point(2, span.start).offset }
            }
        }
        assertNull(toc.rows.single().missingFragment)
        assertEquals(bookmark, toc.rows.single().start)
        val cache = SourceVisibilityCache()
        var evaluations = 0
        fun resize(width: Int, font: Int): SourceVisibility {
            val visible = projected(width, font)
            val mask = cache.resolve(listOf(width <= 400)) {
                evaluations++
                val idsShown = visible.map { it.cfi }.toSet()
                SourceVisibility.hiding(full.indices.asSequence().filter { full[it].cfi !in idsShown })
            }
            assertEquals(visible.map { it.text }, source.blocks.filterIndexed { i, _ -> mask.shown(i) }.map(source::read))
            assertEquals("after", source.read(highlight))
            assertEquals("after.", source.text.substring(toc.rows.single().start.offset))
            assertEquals("after.", visible.last().let { block ->
                block.text.substring(block.spans.first { it.elementId == "inside" }.start)
            })
            val rebuilt = SourceText.build(0, "en", projected(width, font, "").asSequence().map { it.text })
            assertEquals(original, rebuilt.text)
            assertEquals(ids, rebuilt.sentences.map { it.id })
            return mask
        }
        val narrow = resize(400, 16)
        assertSame(narrow, resize(320, 24))
        val wide = resize(401, 24)
        assertSame(wide, resize(900, 14))
        assertEquals(2, evaluations)
        val first = source.sentences.first()
        val middle = source.sentences[1]
        val last = source.sentences.last()
        assertSame(first, narrow.atOrAfter(source, source.point(0, 3)))
        assertSame(first, wide.atOrAfter(source, source.point(0, 3)))
        assertSame(middle, wide.atOrAfter(source, source.point(1, 2)))
        assertSame(last, narrow.atOrAfter(source, source.point(1, 2)))
        assertSame(last, wide.atOrAfter(source, bookmark))
        assertNull(wide.atOrAfter(source, source.point(2, 13)))
    }

    @Test fun unconditionalTextNeedsOnlyOneMask() {
        val cache = SourceVisibilityCache()
        assertSame(SourceVisibility.all, cache.resolve(emptyList()) { SourceVisibility.all })
        repeat(5) { assertSame(SourceVisibility.all, cache.resolve(emptyList()) { error("recomputed") }) }
    }

    @Test fun conditionalInlineTextIsNotRepresentableByDroppingAParagraph() {
        val css = "@media (max-width: 400px) { span { display: none } }"
        val wide = projected(401, css = css)
        val narrow = projected(400, css = css)
        assertEquals(wide.size, narrow.size)
        assertTrue("after" in wide.last().text)
        assertFalse("after" in narrow.last().text)
    }
}
