package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import io.github.fpqc.doxa.paginatedreader.NativeVerticalLocation
import org.junit.Assert.*
import org.junit.Test

class EpubRendererSwitchTest {
    private val requests = EpubReaderVerticalScrollRequests()
    private val exit = EpubReaderExit()
    private val passage = Locator(7, 11, 203)

    private fun render(initial: Locator?, layout: EpubLayoutSession): EpubRenderState {
        val mode = mutableStateOf(RenderMode.PAGINATED)
        val locator = mutableStateOf(initial)
        val chapter = androidx.compose.runtime.mutableIntStateOf(0)
        return mockk {
            every { layoutSession } returns layout
            every { currentRenderModeState } returns mode
            every { lastKnownLocatorState } returns locator
            every { currentChapterIndexState } returns chapter
        }
    }

    @Test fun restoringPagerCannotStealPositionAndRapidReturnUsesTheSameEntry() = runTest {
        val layout = EpubLayoutSession(SourceLanding(null), passage)
        val book = mockk<BookPaginator> { every { layoutSources } returns null }
        layout.attach(book, passage, paged = true)
        val state = render(passage, layout)
        val viewport = mockk<EpubViewport> {
            every { verticalScrollRequests } returns requests
            every { currentSpreadFirstBookPage() } returns 0
        }
        val navigation = EpubReaderNavigationState()
        val scroll = ReaderAutoScrollSession(this)
        layout.requestedMode = RenderMode.VERTICAL_SCROLL
        layout.requestedMode = RenderMode.PAGINATED
        assertNull(state.switchRenderer(viewport, navigation, scroll, exit))
        assertSame(book, layout.paginator)
        layout.requestedMode = RenderMode.VERTICAL_SCROLL
        assertEquals(RenderMode.VERTICAL_SCROLL, state.switchRenderer(viewport, navigation, scroll, exit))
        assertEquals(passage, requests.nativeEntry?.position)
        scroll.start()
        scroll.pauseTemporarily(100)
        val move = navigation.moves.launch(this) { awaitCancellation() }
        layout.requestedMode = RenderMode.VERTICAL_SCROLL
        assertNull(state.switchRenderer(viewport, navigation, scroll, exit))
        assertTrue(scroll.active)
        assertTrue(move.isActive)
        layout.requestedMode = RenderMode.PAGINATED
        assertEquals(RenderMode.PAGINATED, state.switchRenderer(viewport, navigation, scroll, exit))
        assertTrue(move.isCancelled)
        assertFalse(scroll.active)
        assertEquals(passage, state.lastKnownLocatorState.value)
        assertEquals(7, navigation.chapterToLoadOnSwitch)
        assertEquals(RenderMode.PAGINATED, state.currentRenderModeState.value)
        assertNull(layout.paginator)
    }

    @Test fun exitingBookDropsAQueuedModeChange() = runTest {
        val layout = EpubLayoutSession(SourceLanding(null), passage)
        val state = render(passage, layout)
        layout.requestedMode = RenderMode.VERTICAL_SCROLL
        exit.request(this, {}, {})
        assertNull(state.switchRenderer(mockk(), EpubReaderNavigationState(), ReaderAutoScrollSession(this), exit))
        assertNull(layout.requestedMode)
        assertEquals(RenderMode.PAGINATED, state.currentRenderModeState.value)
    }

    @Test fun reflowAnchorWinsOnlyWhileTheLayoutIsRestoring() = runTest {
        val layout = EpubLayoutSession(SourceLanding(null), null)
        val book = mockk<BookPaginator> {
            every { layoutSources } returns null
            every { getLocatorForPage(2) } returns Locator(3, 1, 50)
        }
        layout.attach(book, null, paged = true)
        val viewport = mockk<EpubViewport> {
            every { verticalScrollRequests } returns requests
            every { currentSpreadFirstBookPage() } returns 2
        }
        val navigation = EpubReaderNavigationState()
        val scroll = ReaderAutoScrollSession(this)
        navigation.paginatedReconfigurationAnchor = passage
        navigation.isPaginatedReconfigurationRestoring = true
        layout.requestedMode = RenderMode.VERTICAL_SCROLL
        render(null, layout).switchRenderer(viewport, navigation, scroll, exit)
        assertEquals(passage, requests.nativeEntry?.position)
        navigation.isPaginatedReconfigurationRestoring = false
        layout.requestedMode = RenderMode.VERTICAL_SCROLL
        render(null, layout).switchRenderer(viewport, navigation, scroll, exit)
        assertEquals(Locator(3, 1, 50), requests.nativeEntry?.position)
    }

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
