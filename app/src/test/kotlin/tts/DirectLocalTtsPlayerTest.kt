package io.github.fpqc.doxa.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import android.speech.tts.TextToSpeech
import io.github.fpqc.doxa.R

class DirectLocalTtsPlayerTest {
    @Test fun localVoiceErrorsExplainTheRecoveryAction() {
        assertEquals(R.string.tts_engine_network_error, localSpeechErrorMessage(TextToSpeech.ERROR_NETWORK_TIMEOUT))
        assertEquals(R.string.tts_engine_missing_voice, localSpeechErrorMessage(TextToSpeech.ERROR_NOT_INSTALLED_YET))
        assertEquals(R.string.tts_engine_invalid_request, localSpeechErrorMessage(TextToSpeech.ERROR_INVALID_REQUEST))
        assertEquals(R.string.tts_engine_failed, localSpeechErrorMessage(-500))
    }

    @Test fun resumedRangeCannotPointPastTheLastSpeakableCharacter() {
        val resumed = LocalTtsUtterance(2, 4, 50)
        assertEquals(55, localSpeechRangeStart(resumed, 5, 56))
        assertNull(localSpeechRangeStart(resumed, 6, 56))
        assertNull(localSpeechRangeStart(resumed, Int.MAX_VALUE, 56))
        assertNull(localSpeechRangeStart(resumed, -1, 56))
        assertEquals(0, localSpeechRangeStart(LocalTtsUtterance(2, 5, 0), 0, 4))
    }


    @Test
    fun wordEndRequiresExactResumedRange() {
        assertEquals(109, localWordEnd(100, 4, 1, 5, "zero word", ""))
        assertEquals(-1, localWordEnd(100, 4, 1, 6, "zero word", ""))
        assertEquals(-1, localWordEnd(100, 4, 1, 1, "zero word", ""))
        assertEquals(-1, localWordEnd(100, 4, 1, 5, "zero word", "zero edit"))
        assertEquals(-1, localWordEnd(100, 0, 0, 9, "zero word", "zero word"))
        assertEquals(-1, localWordEnd(-1, 0, 0, 4, "word", "word"))
    }


    @Test
    fun `utterance id round trips generation chunk and resume offset`() {
        val id = localTtsUtteranceId(generation = 12, chunkIndex = 34, spokenStartOffset = 56)

        assertEquals(LocalTtsUtterance(12, 34, 56), parseLocalTtsUtteranceId(id))
    }

    @Test
    fun `malformed or foreign utterance ids are ignored`() {
        assertNull(parseLocalTtsUtteranceId(null))
        assertNull(parseLocalTtsUtteranceId("other:1:2:3"))
        assertNull(parseLocalTtsUtteranceId("episteme-local:x:2:3"))
    }

    @Test
    fun `range callback maps resumed spoken range to source offset`() {
        assertEquals(
            142,
            resolveLocalTtsSourceOffset(
                sourceStartOffset = 100,
                spokenStartOffset = 30,
                rangeStart = 12,
                visibleTextMatchesSpokenText = true
            )
        )
    }

    @Test
    fun `replacement text keeps highlight anchored to visible chunk`() {
        assertEquals(
            100,
            resolveLocalTtsSourceOffset(
                sourceStartOffset = 100,
                spokenStartOffset = 30,
                rangeStart = 12,
                visibleTextMatchesSpokenText = false
            )
        )
    }
}
