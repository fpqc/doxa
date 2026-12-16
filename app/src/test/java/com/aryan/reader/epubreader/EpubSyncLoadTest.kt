package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.TtsChunk
import com.aryan.reader.tts.ReaderSpeechRequests
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class EpubSyncLoadTest {
    private val sync = ReadAloudSyncController()
    private val origin = SpeechPosition.Page(1)
    private val passage = SpeechPosition.Passage(2, "/4/8", 10, true)
    private val vertical = SpeechPosition.Vertical(2, 3, 4)
    private val chunks = listOf(TtsChunk("Hello", "/4/8", 10))
    private val pages = mutableListOf<SpeechPosition.Page?>()
    private var paused = false
    private var wholeChunk = false
    private val selections = mutableListOf<Pair<SpeechPosition.Passage, List<TtsChunk>?>>()

    private fun CoroutineScope.load(
        target: SpeechPosition,
        native: Boolean = false,
        play: Boolean = true,
        web: Boolean = false,
        fetch: suspend (Int) -> List<TtsChunk>? = { error("Unexpected chapter lookup") },
    ): Long {
        sync.dispatch(SyncEvent.Adopt(play))
        sync.dispatch(SyncEvent.Open(origin))
        val action = sync.dispatch(SyncEvent.Close(target, selected = true)).single() as SyncAction.Load
        sync.loadForReader(
            action, this, native, { web }, fetch, { error("Unexpected WebView query") },
            startPage = { request, page, startPaused, whole ->
                assertTrue(ReaderSpeechRequests.valid(request))
                pages.add(page?.let { SpeechPosition.Page(it) })
                paused = startPaused
                wholeChunk = whole
            },
            startPassage = { position, chapterChunks, index ->
                assertNull(index)
                selections.add(position to chapterChunks)
            }
        )
        return ReaderSpeechRequests.current()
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
    fun nativeUsesLivePositionAndWholeChunkWithoutLoadingWebText() = runTest {
        load(vertical, native = true)
        testScheduler.runCurrent()
        assertNull(pages.single())
        assertFalse(paused)
        assertTrue(wholeChunk)
    }

    @Test
    fun explicitPassageUsesOnlyWebViewChapterText() = runTest {
        load(passage)
        testScheduler.runCurrent()
        assertEquals(passage to null, selections.single())
        load(passage, web = true) { chapter ->
            assertEquals(2, chapter)
            chunks
        }
        testScheduler.runCurrent()
        assertEquals(passage to chunks, selections.last())
    }

    @Test
    fun replacementDuringLookupCannotSubmitOrStopANewerStart() = runTest {
        val deferred = CompletableDeferred<List<TtsChunk>>()
        load(passage, web = true) { deferred.await() }
        testScheduler.runCurrent()
        sync.dispatch(SyncEvent.Start(origin))
        sync.trackStart(ReaderSpeechRequests.next())
        deferred.complete(chunks)
        testScheduler.runCurrent()
        assertTrue(selections.isEmpty())
        assertEquals(SyncPhase.Starting(origin, true), sync.state.phase)
    }

    @Test
    fun emptyWebChapterAbandonsStartWithoutQueryingTheView() = runTest {
        load(vertical, web = true) { emptyList() }
        testScheduler.runCurrent()
        assertEquals(SyncPhase.Inactive, sync.state.phase)
        assertTrue(selections.isEmpty())
        assertTrue(pages.isEmpty())
    }
}
