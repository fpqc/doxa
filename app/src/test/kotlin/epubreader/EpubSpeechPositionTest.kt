package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubSpeechPositionTest {
    private val speech = TtsState(
        playbackSource = "READER", bookId = "a", bookTitle = "Same",
        chapterIndex = 3, sourceCfi = "sentence", startOffsetInSource = 8
    )
    private val base = Locator(3, 2, 5)

    @Test fun bookIdBeatsTitleAndOnlyReaderSessionsQualify() {
        assertFalse(speech.isReaderSpeechFor("b", "Same"))
        assertTrue(speech.isReaderSpeechFor("a", "Edited"))
        assertFalse(speech.copy(playbackSource = "AUDIOBOOK_TTS").isReaderSpeechFor("a", "Same"))
        val unidentified = speech.copy(bookId = null)
        assertTrue(unidentified.isReaderSpeechFor("a", "Same"))
        assertFalse(unidentified.isReaderSpeechFor("a", "Other"))
        assertTrue(unidentified.copy(bookTitle = null).isReaderSpeechFor("a", "Other"))
        assertFalse(TtsState(playbackSource = "READER").isReaderSpeechFor("a", "Same"))
    }

    @Test fun liveWordAndSourceStayPairedAcrossSuspendedLookup() = runTest {
        val live = mutableStateOf(speech.copy(currentWordSourceCfi = "word", currentWordStartOffset = 0))
        val position = live.value.resolveEpubSpeechPosition(7) { chapter, cfi ->
            assertEquals(3, chapter)
            assertEquals("word", cfi)
            live.value = speech.copy(chapterIndex = 4, currentWordStartOffset = 30)
            yield()
            base
        }!!
        assertEquals(base.copy(charOffset = 0), position.locator)
        assertEquals("word", position.cfi)
        assertEquals(3, position.chapter)
    }

    @Test fun fallsBackToPendingChapterThenUsesSentenceOrResolvedOffset() = runTest {
        val pending = speech.copy(chapterIndex = null)
        val position = pending.resolveEpubSpeechPosition(3) { chapter, cfi ->
            assertEquals(3, chapter)
            assertEquals("sentence", cfi)
            base
        }!!
        assertEquals(base.copy(charOffset = 8), position.locator)
        val resolved = pending.copy(startOffsetInSource = -1).resolveEpubSpeechPosition(3) { _, _ -> base }!!
        assertSame(base, resolved.locator)
        assertNull(resolved.offset)
    }

    @Test fun missingPositionDoesNotInventAnAnchor() = runTest {
        assertNull(speech.copy(chapterIndex = null).resolveEpubSpeechPosition(null) { _, _ -> error("no chapter") })
        assertNull(speech.copy(currentWordSourceCfi = " ").resolveEpubSpeechPosition(4) { _, _ -> error("blank word CFI") })
        assertNull(speech.resolveEpubSpeechPosition(4) { _, _ -> null })
    }
}
