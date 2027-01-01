package io.github.fpqc.doxa.tts

import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.paginatedreader.TimedWord
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.shared.spendGuardSentinel
import io.github.fpqc.doxa.tts.GeneratedSpeechPlan.Result
import io.github.fpqc.doxa.tts.GeneratedSpeechPlan.Use
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class GeneratedSpeechPlanTest {
    private val source = TtsChunk("one two one", "cfi", 10)
    private val metadata = TtsBookMetadata(bookTitle = "Title", chapterTitle = "Chapter")
    private val file = File("cached_chunk_voice.wav")
    private val valid = TtsAudioData(file, "", null)

    private fun plan(chunk: TtsChunk = source) =
        GeneratedSpeechPlan(3, chunk, 7, metadata, "speaker", TtsMode.CLOUD)

    @Test
    fun providerReceivesCapturedInputsAndSpokenTextWithBlankFallback() = runTest {
        for (speech in listOf("   ", "replacement")) {
            val request = plan(source.copy(spokenText = speech))
            val data = request.generate("Title") { title, chapter, index, count, text, speaker, mode ->
                assertEquals("Title", title)
                assertEquals("Chapter", chapter)
                assertEquals(3, index)
                assertEquals(7, count)
                assertEquals(speech.ifBlank { source.text }, text)
                assertEquals("speaker", speaker)
                assertEquals(TtsMode.CLOUD, mode)
                valid
            }
            assertSame(valid, data)
        }
    }

    @Test
    fun onlyFirstRequestCanRetryAndDelayStaysBounded() {
        fun blocked(error: String, use: Use): Long? {
            val result = plan().resolve(valid.copy(error = error), use) as Result.Blocked
            assertEquals(error, result.message)
            return result.retryMs
        }
        assertEquals(1000L, blocked("RATE_LIMITED:0", Use.FIRST))
        assertEquals(13000L, blocked("RATE_LIMITED:13", Use.FIRST))
        assertEquals(120000L, blocked("RATE_LIMITED:321", Use.FIRST))
        assertNull(blocked("RATE_LIMITED:13", Use.RETRY))
        assertNull(blocked("RATE_LIMITED:13", Use.PREFETCH))
        for (use in Use.entries) assertNull(blocked("DAILY_SPEND_LIMIT", use))
    }

    @Test
    fun providerGuardWithNoAudioTakesPriorityOverMissingChunkRecovery() {
        // TtsService returns neither a file nor text on a provider error.
        val failure = TtsAudioData(null, null, null, "Empty audio response")
        val limited = failure.copy(error = spendGuardSentinel("RATE_LIMITED", 9))
        val capped = failure.copy(error = spendGuardSentinel("DAILY_SPEND_LIMIT", 0))
        val request = plan()
        for (use in Use.entries) {
            assertTrue(request.resolve(failure, use) is Result.Missing)
            val rate = request.resolve(limited, use) as Result.Blocked
            assertEquals(if (use == Use.FIRST) 9000L else null, rate.retryMs)
            assertNull((request.resolve(capped, use) as Result.Blocked).retryMs)
        }
    }

    @Test
    fun firstAndPrefetchedChunksRequireBothFileAndServerText() {
        for (use in Use.entries) {
            assertTrue(plan().resolve(valid.copy(serverText = null), use) is Result.Missing)
            assertTrue(plan().resolve(valid.copy(audioFile = null), use) is Result.Missing)
            val ready = plan().resolve(valid, use) as Result.Ready
            assertSame(file, ready.file)
            assertSame(source, ready.unit)
        }
    }

    @Test fun untimedReplacementDropsPriorAlignmentWithoutMutatingSource() {
        val previous = source.copy(timedWords = listOf(TimedWord("one", 1.0, 10)))
        for (use in Use.entries) {
            val untimed = plan(previous).resolve(valid.copy(wordTimings = null), use) as Result.Ready
            assertTrue(untimed.unit.timedWords.isEmpty())
        }
        assertEquals(1, previous.timedWords.size)
    }

    @Test
    fun repeatedWordsUseAbsoluteOffsetsAndSkipUnmatchedProviderWords() {
        val reply = valid.copy(wordTimings = listOf(
            WordTimingInfo("one", 1.0), WordTimingInfo("absent", 2.0), WordTimingInfo("one", 3.0),
        ))
        for (use in Use.entries) {
            val aligned = (plan().resolve(reply, use) as Result.Ready).unit
            assertEquals(listOf(TimedWord("one", 1.0, 10), TimedWord("one", 3.0, 18)), aligned.timedWords)
            val changed = aligned.copy(spokenText = "replacement")
            assertTrue((plan(changed).resolve(reply, use) as Result.Ready).unit.timedWords.isEmpty())
        }
    }

    @Test
    fun prefetchRechecksInflightAndReadyStateAfterEachWait() {
        val pending = mutableSetOf(1)
        val ready = mutableSetOf(0)
        fun eligible(index: Int) = shouldGenerateAhead(index, 3, pending, ready)
        assertFalse(eligible(0))
        assertFalse(eligible(1))
        assertTrue(eligible(2))
        assertFalse(eligible(3))
        pending.clear()
        ready.add(2)
        assertTrue(eligible(1))
        assertFalse(eligible(2))
    }
}
