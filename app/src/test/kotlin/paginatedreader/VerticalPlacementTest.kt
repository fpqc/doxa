package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.ui.text.AnnotatedString
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class VerticalPlacementTest {
    private fun paragraph(start: Int) = ParagraphBlock(
        content = AnnotatedString("abc"),
        cfi = "/4/2",
        startCharOffsetInSource = start,
        endCharOffsetInSource = start + 3,
        blockIndex = 7
    )

    private val blocks = listOf(paragraph(0), paragraph(3))
    private val chapter = NativeVerticalFlowChapter(0, "Chapter", blocks)
    private val items = blocks.mapIndexed { index, block ->
        NativeVerticalFlowItem("block-$index", 0, index, block, NativeVerticalFlowItemKind.BLOCK, 3)
    }

    @Test
    fun staleIndexAfterBackfillCannotAuthorizeRecycledCoordinates() {
        val destination = checkNotNull(VerticalDestination.resolve(items, listOf(chapter), Locator(0, 7, 3)))
        val reused = mockk<LazyListItemInfo>()
        every { reused.index } returns 1
        every { reused.key } returns "block-0"
        assertFalse(destination.isVisibleIn(listOf(reused)))
        val shifted = mockk<LazyListItemInfo>()
        every { shifted.index } returns 2
        every { shifted.key } returns "block-1"
        assertTrue(destination.isVisibleIn(listOf(reused, shifted)))
    }

    @Test
    fun sharedBoundaryKeepsTheSelectedFragmentAcrossBackfillAndReplacement() {
        val destination = checkNotNull(VerticalDestination.resolve(items, listOf(chapter), Locator(0, 7, 3)))
        assertSame(blocks[1], destination.textBlock)
        assertEquals(1, destination.indexIn(items))
        val gap = NativeVerticalFlowItem("gap", 0, -1, null, NativeVerticalFlowItemKind.CHAPTER_GAP, 0)
        assertEquals(2, destination.indexIn(listOf(gap) + items))
        assertEquals(-1, destination.indexIn(listOf(gap)))
        assertEquals(1, destination.indexIn(items))
    }

    @Test
    fun frameLookupDoesNotTraverseChapterOrScanUnchangedItems() {
        var reads = 0
        val counted = object : AbstractList<ContentBlock>() {
            override val size get() = blocks.size
            override fun get(index: Int): ContentBlock = blocks[index].also { reads++ }
        }
        val destination = checkNotNull(
            VerticalDestination.resolve(items, listOf(chapter.copy(blocks = counted)), Locator(0, 7, 6))
        )
        assertSame(blocks.last(), destination.textBlock)
        assertEquals(blocks.size, reads)
        val initialReads = reads
        val stable = object : AbstractList<NativeVerticalFlowItem>() {
            override val size get() = items.size
            override fun get(index: Int): NativeVerticalFlowItem {
                check(index == 1)
                return items[index]
            }
        }
        repeat(60) {
            assertEquals(1, destination.indexIn(stable))
            assertSame(blocks.last(), destination.textBlock)
        }
        assertEquals(initialReads, reads)
    }

    @Test
    fun fallbackToTheNextBlockDoesNotBorrowItsTextCoordinates() {
        val missing = Locator(0, 4, 0)
        val destination = checkNotNull(VerticalDestination.resolve(items, listOf(chapter), missing))
        assertNull(destination.textBlock)
        assertEquals("block-0", destination.key)
        assertNull(VerticalDestination.resolve(emptyList(), listOf(chapter), missing))
    }

    @Test
    fun chapterFallbackSkipsGapsAndNeverBorrowsAnUnrelatedFragment() {
        val gap = NativeVerticalFlowItem("gap", 0, -1, null, NativeVerticalFlowItemKind.CHAPTER_GAP, 0)
        val pastEnd = Locator(0, 99, 0)
        val destination = checkNotNull(VerticalDestination.resolve(listOf(gap) + items, listOf(chapter), pastEnd))
        assertEquals("block-0", destination.key)
        assertNull(destination.textBlock)
        assertNull(VerticalDestination.resolve(listOf(gap), listOf(chapter), pastEnd))
    }
}
