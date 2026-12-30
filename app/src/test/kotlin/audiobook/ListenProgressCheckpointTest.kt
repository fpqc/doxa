package io.github.fpqc.doxa.audiobook

import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenProgressCheckpointTest {
    private val saved = BookTtsListeningProgressEntity("one", chapterIndex = 2, chunkIndex = 9)
    private val callback = TtsState(
        bookId = "one", chapterIndex = 2, currentChunkIndex = 10, playbackSource = "AUDIOBOOK_TTS",
    )

    @Test fun delayedChunkCannotReopenFinishedBook() {
        assertTrue(saved.acceptsCheckpoint(callback.copy(sessionFinished = true)))
        assertFalse(saved.copy(completed = true).acceptsCheckpoint(callback))
    }

    @Test fun outstandingCallbackCannotMoveAnotherBookOrSelectedPage() {
        assertFalse(saved.copy(bookId = "two").acceptsCheckpoint(callback))
        assertFalse(saved.copy(chapterIndex = 3).acceptsCheckpoint(callback))
        assertFalse(saved.acceptsCheckpoint(callback.copy(playbackSource = "READER")))
        assertFalse(saved.acceptsCheckpoint(callback.copy(bookId = null)))
        assertTrue(saved.acceptsCheckpoint(callback.copy(currentChunkIndex = 0)))
    }
}
