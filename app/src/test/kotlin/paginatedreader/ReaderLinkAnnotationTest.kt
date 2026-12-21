package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.text.buildAnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderLinkAnnotationTest {
    @Test
    fun linkInterceptionIgnoresOtherAnnotationsButIncludesNestedParagraphs() {
        val plain = buildAnnotatedString {
            append("Read more")
            addStringAnnotation("note", "1", 0, length)
        }
        assertFalse(plain.hasReaderLinks())
        val nested = FlexContainerBlock(
            children = listOf(
                ParagraphBlock(content = plain, blockIndex = 1),
                ParagraphBlock(content = linkText(), blockIndex = 2)
            ),
            blockIndex = 0
        )
        assertTrue(listOf(nested).extractTextBlocks().any { it.content.hasReaderLinks() })
    }

    @Test
    fun urlAnnotationAtOffsetFindsLinkInsideRange() {
        val text = linkText()

        assertEquals("chapter2.xhtml#start", text.readerUrlAnnotationAtOffset(4))
    }

    @Test
    fun urlAnnotationAtOffsetFindsLinkAtEndBoundary() {
        val text = linkText()

        assertEquals("chapter2.xhtml#start", text.readerUrlAnnotationAtOffset("Read more".length))
    }

    @Test
    fun urlAnnotationAtOffsetReturnsNullOutsideRange() {
        val text = buildAnnotatedString {
            append("Read more later")
            addStringAnnotation("URL", "chapter2.xhtml#start", 0, "Read more".length)
        }

        assertNull(text.readerUrlAnnotationAtOffset(text.length))
    }

    @Test
    fun readerExternalHrefDetectsCommonExternalSchemesCaseInsensitively() {
        assertTrue("HTTPS://example.com".isReaderExternalHref())
        assertTrue("//example.com/path".isReaderExternalHref())
        assertTrue("mailto:test@example.com".isReaderExternalHref())
        assertTrue("tel:+1234567890".isReaderExternalHref())

        assertFalse("chapter2.xhtml#start".isReaderExternalHref())
        assertFalse("#footnote-1".isReaderExternalHref())
    }

    private fun linkText() = buildAnnotatedString {
        val label = "Read more"
        append(label)
        addStringAnnotation("URL", "chapter2.xhtml#start", 0, label.length)
    }
}
