package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.Locator
import org.junit.Assert.*
import org.junit.Test

class EpubRendererSwitchTest {
    private val requests = EpubReaderVerticalScrollRequests()
    private val passage = Locator(7, 11, 203)

    @Test
    fun volumeStepsUseTheLiveViewport() {
        assertEquals(0, requests.volumeStep(1))
        requests.viewportHeight = 2000
        assertEquals(500, requests.volumeStep(1))
        assertEquals(-500, requests.volumeStep(-1))
        requests.viewportHeight = 900
        assertEquals(225, requests.volumeStep(1))
    }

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
    fun missingPageKeepsSameChapterOffset() {
        assertEquals(passage, requests.prepareNativeEntry(7, null, passage))
    }

    @Test
    fun staleCaptureCannotOpenThePreviousChapter() {
        assertEquals(Locator(8, 0, 0), requests.prepareNativeEntry(8, passage, passage))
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
