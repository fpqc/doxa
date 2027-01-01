package io.github.fpqc.doxa.audiobook

import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.shared.SharedBookTtsListenState
import io.github.fpqc.doxa.shared.SharedListenAudioSource
import io.github.fpqc.doxa.shared.SharedListenMediaOverlayInfo
import io.github.fpqc.doxa.shared.SharedTtsPlaybackSnapshot
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayPlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenSheetStateTest {
    private val book = ListeningBook(
        "a", "Book", null, null, FileType.EPUB,
        listOf(ListeningChapter(0, "x", "Intro", 5), ListeningChapter(1, "y", "End", 5)),
        mediaOverlay = SharedListenMediaOverlayInfo(hasNarration = true),
    )
    private val speech = MutableStateFlow(SharedTtsPlaybackSnapshot(
        playbackSource = "AUDIOBOOK_TTS", bookId = "a", isPlaying = true,
        transcriptChunks = listOf("speech"),
    ))
    private val prepared = MutableStateFlow(BookTtsAudiobookUiState(
        book = book, savedProgress = BookTtsListeningProgressEntity("a", speechRate = 1.4f),
    ))
    private val timer = MutableStateFlow(90_000L)
    private val source = MutableStateFlow(SharedListenAudioSource.MEDIA_OVERLAY)
    private val narration = MutableStateFlow(ListenOverlayHost.OverlayUi(
        playback = SharedMediaOverlayPlaybackState(isPlaying = true, spineItemIndex = 1),
        progress = BookTtsListeningProgressEntity("a", chapterIndex = 1, progressPercent = 80f),
        book = book, transcriptBookId = "a", transcriptChunks = listOf("narration"),
    ))

    private fun state(scope: CoroutineScope) = listenSheetState(scope, speech, prepared, timer, source, narration)

    @Test fun switchesBetweenNarrationAndSpeechKeepingTheSameSleepTimer() = runTest {
        val sheet = state(backgroundScope)
        backgroundScope.launch { sheet.collect() }
        testScheduler.runCurrent()
        assertTrue(sheet.value.isPlaying)
        assertEquals("End", sheet.value.chapterTitle)
        assertEquals(0.8f, sheet.value.progressPercent)
        assertEquals(listOf("narration"), sheet.value.transcriptChunks)
        assertEquals(90_000L, sheet.value.sleepTimerRemainingMs)
        source.value = SharedListenAudioSource.TTS
        timer.value = 89_000L
        testScheduler.runCurrent()
        assertEquals(listOf("speech"), sheet.value.transcriptChunks)
        assertEquals(1.4f, sheet.value.speechRate)
        assertEquals(89_000L, sheet.value.sleepTimerRemainingMs)
    }

    @Test fun hidesAForeignTranscriptAndFallsBackToSpeechForAnotherNarratedBook() = runTest {
        val sheet = state(backgroundScope)
        backgroundScope.launch { sheet.collect() }
        narration.value = narration.value.copy(transcriptBookId = "b")
        testScheduler.runCurrent()
        assertTrue(sheet.value.transcriptChunks.isEmpty())
        assertEquals("End", sheet.value.chapterTitle)
        narration.value = narration.value.copy(book = book.copy(bookId = "b"))
        testScheduler.runCurrent()
        assertEquals(listOf("speech"), sheet.value.transcriptChunks)
        assertEquals("a", sheet.value.bookId)
    }

    @Test fun preparedTranscriptWithoutLiveAudioUsesSavedProgress() = runTest {
        val sheet = state(backgroundScope)
        backgroundScope.launch { sheet.collect() }
        narration.value = narration.value.copy(book = null, transcriptChapterIndex = 0)
        prepared.value = prepared.value.copy(savedProgress = BookTtsListeningProgressEntity("a", progressPercent = 25f))
        testScheduler.runCurrent()
        assertFalse(sheet.value.connected)
        assertFalse(sheet.value.isPlaying)
        assertEquals("Intro", sheet.value.chapterTitle)
        assertEquals(0.25f, sheet.value.progressPercent)
        assertEquals(listOf("narration"), sheet.value.transcriptChunks)
    }

    @Test fun observersShareInputsAndReopeningUsesCurrentPlayback() = runTest {
        val sheet = state(backgroundScope)
        fun assertSubscribers(count: Int) {
            testScheduler.runCurrent()
            for (input in listOf(speech, prepared, timer, source, narration)) {
                assertEquals(count, input.subscriptionCount.value)
            }
        }
        assertSubscribers(0)
        val first = backgroundScope.launch { sheet.collect() }
        val second = backgroundScope.launch { sheet.collect() }
        assertSubscribers(1)
        first.cancel()
        assertSubscribers(1)
        second.cancel()
        assertSubscribers(0)
        assertEquals(SharedBookTtsListenState(), sheet.value)
        timer.value = 10_000L
        source.value = SharedListenAudioSource.TTS
        backgroundScope.launch { sheet.collect() }
        assertSubscribers(1)
        assertEquals(10_000L, sheet.value.sleepTimerRemainingMs)
        assertEquals(listOf("speech"), sheet.value.transcriptChunks)
    }
}
