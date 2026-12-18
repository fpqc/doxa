package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class EpubSyncLoadTest {
    private val sync = ReadAloudSyncController()
    private val origin = SpeechPosition.Page(1)
    private val passage = SpeechPosition.Passage(2, "/4/8", 10, true)
    private val vertical = SpeechPosition.Vertical(2, 3, 4)
    private val pages = mutableListOf<SpeechPosition.Page?>()
    private var paused = false
    private var wholeChunk = false
    private val selections = mutableListOf<SpeechPosition.Passage>()

    private fun CoroutineScope.load(
        target: SpeechPosition,
        play: Boolean = true,
    ): Long {
        sync.dispatch(SyncEvent.Adopt(play))
        sync.dispatch(SyncEvent.Open(origin))
        val action = sync.dispatch(SyncEvent.Close(target, selected = true)).single() as SyncAction.Load
        sync.loadForReader(
            action, this,
            startPage = { request, page, startPaused, whole ->
                assertTrue(ReaderSpeechRequests.valid(request))
                pages.add(page?.let { SpeechPosition.Page(it) })
                paused = startPaused
                wholeChunk = whole
            },
            startPassage = { selections.add(it) }
        )
        return ReaderSpeechRequests.current()
    }

    @Test
    fun retainedDragCollectorUsesTheBookAndSpreadFromTheLatestComposition() {
        val loads = mutableListOf<Int>()
        fun composition(firstPage: Int?): (Long) -> Unit {
            fun settle(sequence: Long) {
                if (sequence == sync.state.request && firstPage != null) loads += firstPage
            }
            return ::settle
        }
        val opening = composition(null)
        val single = composition(36)
        val spread = composition(72)
        assertEquals(opening, single) // Structural equality would keep the unprepared callback.
        val latest = speechCallbackState(opening)
        val onStop = { sequence: Long -> latest.value(sequence) }
        sync.dispatch(SyncEvent.Adopt(true))
        sync.dispatch(SyncEvent.BeginTurn(origin))
        val first = sync.state.request
        latest.value = single
        onStop(first)
        sync.dispatch(SyncEvent.BeginTurn(origin))
        latest.value = spread
        onStop(first)
        onStop(sync.state.request)
        assertEquals(listOf(36, 72), loads)
    }

    @Test
    fun pausedPreviewSelectionKeepsItsPageAndWaitsForPlay() = runTest {
        val before = ReaderSpeechRequests.current()
        val request = load(SpeechPosition.Page(7), play = false)
        assertEquals(before + 1, request)
        assertTrue(pages.isEmpty())
        testScheduler.runCurrent()
        assertEquals(SpeechPosition.Page(7), pages.single())
        assertTrue(paused)
        assertFalse(wholeChunk)
        sync.abandonStart(request)
        assertEquals(SyncPhase.Inactive, sync.state.phase)
    }

    @Test
    fun verticalUsesLivePositionAndWholeChunk() = runTest {
        load(vertical)
        testScheduler.runCurrent()
        assertNull(pages.single())
        assertFalse(paused)
        assertTrue(wholeChunk)
    }

    @Test
    fun explicitPassageKeepsItsSourceAndOffset() = runTest {
        load(passage)
        testScheduler.runCurrent()
        assertEquals(passage, selections.single())
        assertTrue(pages.isEmpty())
    }

    @Test
    fun replacementBeforeDispatchCannotSubmitAnObsoletePassage() = runTest {
        load(passage)
        val newer = ReaderSpeechRequests.next()
        sync.trackStart(newer)
        testScheduler.runCurrent()
        assertTrue(selections.isEmpty())
        assertTrue(ReaderSpeechRequests.valid(newer))
    }
}
