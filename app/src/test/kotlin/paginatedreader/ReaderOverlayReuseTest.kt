package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import io.github.fpqc.doxa.shared.reader.paintOnlyColorOverlayText
import io.github.fpqc.doxa.shared.reader.withoutForegroundColorSpans
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderOverlayReuseTest {
    private fun themedLinks(): AnnotatedString {
        val text = buildAnnotatedString {
            append("a\u0301 and b")
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), 0, length)
            addStringAnnotation("URL", "#one", 0, 2)
            addStringAnnotation("URL", "#two", 7, 8)
        }
        val page = Page(listOf(ParagraphBlock(content = text, blockIndex = 0)))
        val themed = page.applyReaderThemeForDisplayPolicy(true, Color.Black, Color.White)
        return (themed.content.single() as ParagraphBlock).content
    }

    @Test fun themedLinksReuseTheSameStyleAndSkipDuplicateSpans() {
        val text = themedLinks()
        assertSame(text.spanStyles[1].item, text.spanStyles[2].item)
        assertSame(text, text.withReaderLinkDisplayStyle(true, Color.Black, Color.White))
    }

    @Test fun laterPaintOrAChangedThemeStillRestoresTheFinalLinkStyles() {
        val text = themedLinks()
        val marked = buildAnnotatedString {
            append(text)
            addStyle(SpanStyle(background = Color.Yellow), 0, 2)
        }
        val refreshed = marked.withReaderLinkDisplayStyle(true, Color.Black, Color.White)
        assertEquals(text.spanStyles.takeLast(2), refreshed.spanStyles.takeLast(2))
        val light = text.withReaderLinkDisplayStyle(false, Color.White, Color.Black)
        assertNotSame(text, light)
        assertEquals(readerLinkSpanStyle(false, Color.White, Color.Black), light.spanStyles.last().item)
    }

    @Test fun reuseKeepsTheSameShapingAndColorRangesForLinksAndCombiningMarks() {
        val text = buildAnnotatedString {
            append(themedLinks())
            addStyle(SpanStyle(color = Color.Red), 1, 2)
        }
        val shaping = text.withoutForegroundColorSpans()
        val overlay = text.paintOnlyColorOverlayText(Color.White, normalizedText = shaping)
        assertEquals(text.paintOnlyColorOverlayText(Color.White), overlay)
        assertEquals(text.getStringAnnotations(0, text.length), overlay.getStringAnnotations(0, overlay.length))
        assertTrue(overlay.spanStyles.any { it.start == 1 && it.end == 2 && it.item.color == Color.Red })
    }

    @Test fun baseInkAndWeightOnlyNeedNoOverlay() {
        val text = buildAnnotatedString {
            append("abc")
            addStyle(SpanStyle(color = Color.White), 0, 3)
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), 1, 2)
        }
        assertTrue(text.paintOnlyColorOverlayText(Color.White, text.withoutForegroundColorSpans()).isEmpty())
        assertTrue(text.paintOnlyColorOverlayText(Color.Black).isNotEmpty())
    }
}
