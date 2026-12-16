package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.Locator
import org.junit.Assert.*
import org.junit.Test
import org.jsoup.Jsoup

class EpubRendererSwitchTest {
    private val requests = EpubReaderVerticalScrollRequests()
    private val passage = Locator(7, 11, 203)

    @Test
    fun liveTextWinsWithoutASecondCompetingScroll() {
        requests.nativeVerticalScrollRequest = 1063
        requests.nativeVerticalLocatorScrollRequest = Locator(13, 0, 0)
        requests.nativeVerticalLocatorScrollKeepVisible = true
        requests.nativeVerticalProgressScrollRequest = 69.7f
        requests.nativeVerticalScrollDeltaRequest = 45f
        assertEquals(passage, requests.prepareNativeEntry(7, passage, Locator(7, 0, 0)))
        assertNull(requests.nativeVerticalScrollRequest)
        assertNull(requests.nativeVerticalLocatorScrollRequest)
        assertFalse(requests.nativeVerticalLocatorScrollKeepVisible)
        assertNull(requests.nativeVerticalProgressScrollRequest)
        assertNull(requests.nativeVerticalScrollDeltaRequest)
    }

    @Test
    fun missingWebCaptureKeepsSameChapterOffset() {
        assertEquals(passage, requests.prepareNativeEntry(7, null, passage))
    }

    @Test
    fun staleCaptureCannotOpenThePreviousChapter() {
        assertEquals(Locator(8, 0, 0), requests.prepareNativeEntry(8, passage, passage))
    }

    @Test
    fun onlyLiftedContainersNeedAnExtraCfiStep() {
        val paragraphs = "<p>text</p>".repeat(21)
        fun lifted(html: String) = splitBodyNodesIntoReaderChunks(
            Jsoup.parseBodyFragment(html).body().childNodes()
        ).first().liftedFromWrapper
        assertTrue(lifted("  <section>$paragraphs</section>"))
        assertFalse(lifted(paragraphs))
        assertFalse(lifted("<section><p>short</p></section>"))
        assertFalse(lifted("<h1>Title</h1><div>$paragraphs</div>"))
    }

    @Test
    fun preserveCharacterOnlyUntilNativeViewportMoves() {
        requests.prepareNativeEntry(7, passage, null)
        val entry = requireNotNull(requests.nativeEntry)
        assertEquals(passage, entry.position)
        assertTrue(entry.unchanged(10, 42))
        assertTrue(entry.unchanged(10, 42))
        assertFalse(entry.unchanged(10, 43))
        assertFalse(entry.unchanged(11, 42))
    }
}
