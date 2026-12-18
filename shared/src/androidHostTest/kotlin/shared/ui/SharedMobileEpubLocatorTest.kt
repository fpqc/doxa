package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.ReaderLocator
import io.github.fpqc.doxa.paginatedreader.SemanticHeader
import io.github.fpqc.doxa.paginatedreader.SemanticList
import io.github.fpqc.doxa.paginatedreader.SemanticListItem
import io.github.fpqc.doxa.paginatedreader.SemanticParagraph
import io.github.fpqc.doxa.shared.reader.ReaderPage
import io.github.fpqc.doxa.shared.reader.SharedEpubBook
import io.github.fpqc.doxa.shared.reader.SharedEpubChapter
import io.github.fpqc.doxa.shared.reader.sharedEpubHtmlToSemanticBlocks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SharedMobileEpubLocatorTest {

    @Test
    fun `page locator carries block cfi and source offsets`() {
        val blocks = sharedEpubHtmlToSemanticBlocks("<h1>Title</h1><p>Body text here</p>")
        val page = ReaderPage(
            pageIndex = 3,
            chapterIndex = 1,
            chapterTitle = "chapter",
            text = "Title\nBody text here",
            startOffset = 0,
            endOffset = 18,
            semanticBlocks = blocks
        )
        val locator = page.toMobileEpubLocator(
            SharedEpubBook(
                id = "book",
                fileName = "book.epub",
                title = "Book",
                chapters = listOf(
                    SharedEpubChapter(id = "a", title = "a", plainText = "x"),
                    SharedEpubChapter(id = "b", title = "chapter", plainText = "Title\nBody text here")
                )
            )
        )
        assertEquals(1, locator.chapterIndex)
        assertEquals(3, locator.pageIndex)
        val firstTextBlock = blocks.filterIsInstance<SemanticParagraph>().first()
        val header = blocks[0] as SemanticHeader
        assertEquals(header.blockIndex, locator.blockIndex)
        assertEquals(header.startCharOffsetInSource, locator.charOffset)
        assertEquals("/4/2:0", locator.cfi)
        assertEquals("Title\nBody text here", locator.textQuote?.take(120))
    }

    @Test
    fun `list items resolve through the list container`() {
        val blocks = sharedEpubHtmlToSemanticBlocks("<ul><li>Alpha</li><li>Beta</li></ul>")
        val list = blocks[0] as SemanticList
        val page = ReaderPage(
            pageIndex = 0,
            chapterIndex = 0,
            chapterTitle = "",
            text = "Alpha\nBeta",
            startOffset = 0,
            endOffset = 10,
            semanticBlocks = listOf(list)
        )
        val locator = page.toMobileEpubLocator(null)
        assertEquals(list.items[0].blockIndex, locator.blockIndex)
        assertEquals(list.items[0].startCharOffsetInSource, locator.charOffset)
        assertEquals("/4/2/2:0", locator.cfi)
    }

    @Test
    fun `header page produces cfi from header block`() {
        val blocks = sharedEpubHtmlToSemanticBlocks("<h1>Intro</h1>")
        val header = blocks[0] as SemanticHeader
        val page = ReaderPage(
            pageIndex = 0,
            chapterIndex = 0,
            chapterTitle = "",
            text = "Intro",
            startOffset = 0,
            endOffset = 5,
            semanticBlocks = listOf(header)
        )
        val locator = page.toMobileEpubLocator(null)
        assertEquals(header.blockIndex, locator.blockIndex)
        assertEquals(header.startCharOffsetInSource, locator.charOffset)
        assertEquals("/4/2:0", locator.cfi)
    }

    @Test
    fun `mid block page start keeps intra block cfi offset`() {
        val blocks = sharedEpubHtmlToSemanticBlocks("<p>0123456789</p>")
        val page = ReaderPage(
            pageIndex = 1,
            chapterIndex = 0,
            chapterTitle = "",
            text = "56789",
            startOffset = 5,
            endOffset = 10,
            semanticBlocks = blocks
        )
        val locator = page.toMobileEpubLocator(null)
        assertEquals(5, locator.startOffset)
        assertEquals(5, locator.charOffset)
        assertEquals("/4/2:5", locator.cfi)
    }

    @Test
    fun `missing blocks fall back to plain text locator`() {
        val page = ReaderPage(
            pageIndex = 1,
            chapterIndex = 0,
            chapterTitle = "",
            text = "just text",
            startOffset = 4,
            endOffset = 9
        )
        val locator = page.toMobileEpubLocator(null)
        assertEquals(1, locator.pageIndex)
        assertEquals(4, locator.startOffset)
        assertNull(locator.blockIndex)
        assertNull(locator.charOffset)
        assertNull(locator.cfi)
        assertEquals("just text", locator.textQuote?.take(120))
    }
}