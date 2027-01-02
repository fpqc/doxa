package io.github.fpqc.doxa.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfSpeechPageTest {
    @Test fun selectionInsideRepeatedTextUsesTheSecondOccurrence() {
        val raw = "Again!    Again!"
        val page = checkNotNull(PdfSpeechPage.prepare(0, raw, raw.lastIndexOf("Again")))
        assertEquals("Again!", page.chunks[page.startChunkIndex].text)
        assertEquals(TtsHighlightData(10, 6), page.highlight(page.startChunkIndex, "Again!"))
        assertNull(page.highlight(page.startChunkIndex, "Other"))
        assertNull(page.highlight(-1, "Again!"))
    }

    @Test fun highlightUsesOriginalOffsetsAcrossHyphenationAndJoinedSentences() {
        val raw = "  understand-\ning!   Yes?  "
        val page = checkNotNull(PdfSpeechPage.prepare(3, raw, null))
        assertEquals("understanding! Yes?", page.chunks.single().text)
        assertEquals(TtsHighlightData(2, raw.trim().length), page.highlight(0, page.chunks.single().text))
    }

    @Test fun repeatedChunksResolveByOrdinalAndEmptyPagesHaveNoSpeech() {
        assertNull(PdfSpeechPage.prepare(0, " \n ", null))
        val raw = "Reading this again! ".repeat(100)
        val page = checkNotNull(PdfSpeechPage.prepare(2, raw, null))
        val second = page.chunks[1]
        assertEquals(page.chunks.first().text.length + 1, page.highlight(1, second.text)?.startIndex)
    }
}
