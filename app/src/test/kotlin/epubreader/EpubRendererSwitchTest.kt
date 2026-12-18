package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.NativeVerticalLocation
import org.junit.Assert.*
import org.junit.Test

class EpubRendererSwitchTest {
    private val requests = EpubReaderVerticalScrollRequests()
    private val passage = Locator(7, 11, 203)

    @Test
    fun shortFinalSectionKeepsItsEntryUntilTheViewportMoves() {
        val previous = NativeVerticalLocation(
            locator = Locator(6, 1, 0), chapterIndex = 6, progressPercent = 100f,
            compatPageIndex = 2, compatTotalPages = 3, firstVisibleItemIndex = 1,
            firstVisibleItemScrollOffset = 30, firstVisibleItemSize = 200, isAtStart = false, isAtEnd = true,
        )
        requests.prepareNativeEntry(7, passage, null)
        requests.observeNativeViewport(previous)
        assertEquals(passage, requests.nativeEntry?.position)
        requests.observeNativeViewport(previous.copy(firstVisibleItemScrollOffset = 29))
        assertNull(requests.nativeEntry)
    }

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
