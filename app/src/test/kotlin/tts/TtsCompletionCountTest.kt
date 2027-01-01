package io.github.fpqc.doxa.tts

import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Chapter chaining is driven by this counter, so the rule that makes it one event per
 * naturally finished chapter is worth pinning: both completion detectors and the
 * direct-local utterance listener report the same chapter end.
 */
@UnstableApi
class TtsCompletionCountTest {
    @Test fun decoderFailureSurvivesTheStopWithoutFinishingAChapter() {
        val state = MutableStateFlow(TtsState(
            currentText = "line", isPlaying = true, completionCount = 6, speakerId = "voice",
        ))
        val program = SpeechProgram(state, TtsMode.CLOUD)
        assertEquals(false, program.generatedActive)
        program.chunks = listOf(TtsChunk("line", "start", 0))
        assertEquals(true, program.generatedActive)
        val stopped = program.stopped(userInitiated = true, errorMessage = "Decoder failed")
        assertSame(stopped, state.value)
        assertEquals(TtsState(
            sessionEndedByStop = true, errorMessage = "Decoder failed", speakerId = "voice", completionCount = 6,
        ), stopped)
        program.mode = TtsMode.BASE
        assertEquals(false, program.generatedActive)
        assertEquals(null, program.stopped(userInitiated = true, errorMessage = null).errorMessage)
    }

    @Test fun onlyContinuationCarriesThePreviousEventAndText() {
        val state = MutableStateFlow(TtsState(
            currentText = "last", sessionFinished = true, completionCount = 4, completionRequest = 8,
        ))
        val program = SpeechProgram(state, TtsMode.BASE)
        val metadata = TtsBookMetadata("book", "Title", "Chapter", chapterIndex = 1, totalChapters = 4, pageIndex = 2)
        val units = listOf(TtsChunk("line", "cfi", 0))
        program.begin(units, metadata, TtsMode.CLOUD, "voice", "AUDIOBOOK_TTS", continuation = true)
        assertSame(metadata, program.publication)
        assertEquals(TtsState(
            isLoading = true, bookId = "book", bookTitle = "Title", chapterTitle = "Chapter",
            chapterIndex = 1, totalChapters = 4, pageIndex = 2, totalChunks = 1, bookProgressPercent = 25,
            speakerId = "voice", playbackSource = "AUDIOBOOK_TTS", ttsMode = "CLOUD",
            currentText = "last", completionCount = 4, completionRequest = 8,
        ), state.value)
        program.begin(units, TtsBookMetadata(), TtsMode.BASE, "other", "READER", continuation = false)
        assertEquals(TtsState(
            isLoading = true, totalChunks = 1, speakerId = "other", playbackSource = "READER", ttsMode = "BASE",
        ), state.value)
    }

    @Test fun generatedAndDeviceCompletionShareOneCursorAndEvent() {
        for (mode in TtsMode.entries) {
            val state = MutableStateFlow(TtsState(
                isPlaying = true, currentChunkIndex = 1, currentWordStartOffset = 5,
                currentWordEndOffset = 7, currentWordSourceCfi = "end", completionCount = 4,
            ))
            val program = SpeechProgram(state, mode)
            program.publication = TtsBookMetadata(chapterIndex = 1, totalChapters = 2)
            program.chunks = listOf(TtsChunk("a", "start", 0), TtsChunk("b", "end", 5))
            program.finish(1)
            assertEquals(TtsState(
                currentChunkIndex = 1, totalChunks = 2, bookProgressPercent = 100,
                sessionFinished = true, completionCount = 5, completionRequest = ReaderSpeechRequests.current(),
            ), state.value)
            val complete = state.value.copy(completionRequest = -42L)
            state.value = complete
            program.finish(1)
            assertSame(complete, state.value)
        }
    }

    @Test fun lateEndCannotFinishLoadingContinuationOrClearedSession() {
        val loading = TtsState(isLoading = true, completionCount = 5)
        val program = SpeechProgram(MutableStateFlow(loading), TtsMode.CLOUD)
        program.chunks = listOf(TtsChunk("a", "start", 0))
        program.finish(0)
        assertSame(loading, program.state.value)
        val cleared = TtsState(completionCount = 5)
        program.state.value = cleared
        program.chunks = emptyList()
        program.finish(0)
        assertSame(cleared, program.state.value)
    }

    @Test
    fun `a natural completion advances the counter`() {
        assertEquals(1L, nextTtsCompletionCount(current = 0L, alreadyFinished = false))
        assertEquals(4L, nextTtsCompletionCount(current = 3L, alreadyFinished = false))
    }

    @Test
    fun `repeated reports of the same completion do not advance it`() {
        val afterFirst = nextTtsCompletionCount(current = 2L, alreadyFinished = false)
        assertEquals(afterFirst, nextTtsCompletionCount(current = afterFirst, alreadyFinished = true))
        assertEquals(afterFirst, nextTtsCompletionCount(current = afterFirst, alreadyFinished = true))
    }

    @Test
    fun `a continued session keeps counting from the carried value`() {
        val completedChapter = nextTtsCompletionCount(current = 7L, alreadyFinished = false)
        assertEquals(8L, completedChapter)
        // handleStartTts(continueSession = true) resets sessionFinished and carries the count,
        // so the next chapter's completion is still a new event for every watcher.
        assertEquals(9L, nextTtsCompletionCount(current = completedChapter, alreadyFinished = false))
    }
}
