package io.github.fpqc.doxa.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsUtilsTest {
    @Test
    fun `ordinary comma rich sentences stay intact between neighboring sentences`() {
        val sentence = "Alice was beginning to get very tired of sitting by her sister on the bank, " +
            "and of having nothing to do: once or twice she had peeped into the book her sister was reading, " +
            "but it had no pictures or conversations in it, “and what is the use of a book,” " +
            "thought Alice “without pictures or conversations?”"
        val source = "She waited. $sentence"
        assertEquals(
            listOf(TtsChunkSourceSpan("She waited.", 0), TtsChunkSourceSpan(sentence, 12)),
            splitTextIntoChunksWithSourceOffsets(source)
        )
    }

    @Test
    fun `default hard limit splits exceptionally long sentences with exact offsets`() {
        val source = "Alice followed the rabbit, ".repeat(110) + "until it stopped."
        val spans = splitTextIntoChunksWithSourceOffsets(source)
        assertTrue(spans.size > 1)
        assertTrue(spans.first().text.endsWith(","))
        assertEquals(source, spans.joinToString(" ") { it.text })
        spans.forEach {
            assertTrue(it.text.length <= TTS_CHUNK_MAX_LENGTH)
            assertEquals(it.text, source.substring(it.startOffsetInSource, it.startOffsetInSource + it.text.length))
        }
    }

    @Test
    fun `split text enforces hard cap inside long sentence`() {
        val text = "This is a long sentence with many clauses, " +
            "and it should be divided without waiting for a sentence boundary ".repeat(8) +
            "before it finally ends."

        val chunks = splitTextIntoChunks(text, maxLengthPerChunk = 250)

        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 250 })
    }

    @Test
    fun `long sentence split prefers punctuation before hard cut`() {
        val text = "Alpha beta gamma, " + "word ".repeat(20) + "tail"

        val parts = splitLongTtsSentence(text, maxLength = 30)

        assertEquals("Alpha beta gamma,", parts.first())
        assertTrue(parts.all { it.length <= 30 })
    }
}
