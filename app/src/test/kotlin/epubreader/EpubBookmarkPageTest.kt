package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.text.AnnotatedString
import io.github.fpqc.doxa.paginatedreader.ContentBlock
import io.github.fpqc.doxa.paginatedreader.ImageBlock
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.ParagraphBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubBookmarkPageTest {
    private val image = ImageBlock("art.jpg", null, cfi = "image", blockIndex = 3)
    private val paragraph = ParagraphBlock(
        AnnotatedString("Text".repeat(50)), cfi = "paragraph", startCharOffsetInSource = 12, blockIndex = 4,
    )
    private fun page(vararg blocks: ContentBlock) = EpubBookmarkPage(2, "Chapter", 24, 20, 11, blocks.toList())

    @Test fun pagePrefersTextAndPersistsTheSplitOffset() {
        val mark = page(image, paragraph).paginated()!!
        assertEquals("paragraph:12", mark.cfi)
        assertEquals(Locator(2, 4, 12).toEpubJumpLocator(cfiOverride = mark.cfi), mark.locator)
        assertEquals(paragraph.content.text.take(150), mark.snippet)
        assertEquals(5, mark.pageInChapter)
        assertEquals(11, mark.totalPagesInChapter)
        assertEquals(mark.identity!!.createdAtMillis, mark.createdAtMillis)
    }

    @Test fun pageNeedsAnAnchorButCanBookmarkAnIllustration() {
        val missing = paragraph.copy(cfi = null)
        assertNull(page(missing).paginated())
        val mark = page(missing, image).paginated()!!
        assertEquals("image", mark.cfi)
        assertEquals("", mark.snippet)
        assertEquals(0, mark.locator.charOffset)
    }

    @Test fun verticalPrefersMatchingTextThenMatchingImageOverNearbyText() {
        val locator = Locator(2, 3, 24)
        val exact = paragraph.copy(blockIndex = 3, content = AnnotatedString("Exact match"))
        val mark = page(image, paragraph, exact).vertical(locator, "resolved")
        assertEquals("Exact match", mark.snippet)
        assertEquals(locator.toEpubJumpLocator(cfiOverride = "resolved"), mark.locator)
        assertEquals("Chapter", page(image, paragraph).vertical(locator, "resolved").snippet)
    }

    @Test fun verticalRetainsTheViewportAnchorWhenThePageIsMissingOrOnlyNearbyTextIsAvailable() {
        val locator = Locator(2, 9, 8)
        val mark = EpubBookmarkPage(2, "Chapter", 24, null, null, emptyList()).vertical(locator, null)
        assertEquals("android-locator:2:9:8", mark.cfi)
        assertEquals(locator.toEpubJumpLocator(), mark.locator)
        assertEquals("Chapter", mark.snippet)
        assertNull(mark.pageInChapter)
        assertNull(mark.totalPagesInChapter)
        val neighbor = page(image, paragraph).vertical(locator, null)
        assertEquals(mark.locator, neighbor.locator)
        assertEquals(paragraph.content.text.take(150), neighbor.snippet)
    }
}
