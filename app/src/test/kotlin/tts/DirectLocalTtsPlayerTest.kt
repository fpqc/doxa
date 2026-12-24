package io.github.fpqc.doxa.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectLocalTtsPlayerTest {

    @Test
    fun `resumed range maps both source boundaries`() {
        assertEquals(142 to 147, resolveLocalTtsSourceRange(100, 30, 12, 17, true))
    }

    @Test
    fun `replacement text has no exact word end`() {
        assertEquals(100 to -1, resolveLocalTtsSourceRange(100, 30, 12, 17, false))
    }

    @Test
    fun `empty or reversed range retains only the start`() {
        assertEquals(142 to -1, resolveLocalTtsSourceRange(100, 30, 12, 12, true))
        assertEquals(142 to -1, resolveLocalTtsSourceRange(100, 30, 12, 10, true))
    }

    @Test
    fun `unknown source has no range`() {
        assertEquals(-1 to -1, resolveLocalTtsSourceRange(-1, 30, 12, 17, true))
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
