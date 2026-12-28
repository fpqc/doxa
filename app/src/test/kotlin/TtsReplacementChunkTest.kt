package io.github.fpqc.doxa

import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderTtsReplacementRule
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferencesJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TtsReplacementChunkTest {
    @Test
    fun `default settings reuse the book stream and disabling rules clears stale speech`() {
        val defaults = ReaderTtsReplacementPreferencesJson.loadSavedRules(null)
        val chunks = List(1000) { TtsChunk("Chapter.12", "chapter", it, sentenceId = it.toLong()) }
        assertSame(chunks, chunks.withTtsReplacements(defaults, "book"))

        val previous = chunks.toMutableList()
        previous[500] = chunks[500].copy(spokenText = "Chapter.")
        val reset = previous.withTtsReplacements(defaults.copy(isEnabled = false), "book")
        assertEquals(chunks, reset)
        assertSame(previous[499], reset[499])
        assertSame(previous[501], reset[501])
        assertEquals("Chapter.", previous[500].spokenText)
    }

    @Test
    fun `only changed speech is copied and matches individual replacement including blank fallback`() {
        val preferences = ReaderTtsReplacementPreferences(
            globalRules = listOf(
                ReaderTtsReplacementRule("title", "Dr.", "Doctor", wholeWord = false),
                ReaderTtsReplacementRule("invalid", "(", "ignored", isRegex = true),
                ReaderTtsReplacementRule("erase", "erase", ""),
            ),
            bookRules = mapOf("book" to listOf(
                ReaderTtsReplacementRule("local", "Doctor", "Professor")
            ))
        )
        val chunks = listOf("", "Dr. Smith", "erase", "Unchanged").mapIndexed { i, text ->
            TtsChunk(text, "paragraph", i, sentenceId = i.toLong())
        }
        val prepared = chunks.withTtsReplacements(preferences, "book")
        assertEquals(chunks.map { it.withTtsReplacements(preferences, "book") }, prepared)
        assertEquals(listOf("", "Professor Smith", "erase", "Unchanged"), prepared.map { it.spokenText })
        assertEquals("Dr. Smith", chunks[1].spokenText)
        for (i in listOf(0, 2, 3)) assertSame(chunks[i], prepared[i])
        assertSame(prepared, prepared.withTtsReplacements(preferences, "book"))
    }

    @Test
    fun `tts chunk spoken text falls back to original text`() {
        val chunk = TtsChunk(
            text = "Dr. Smith",
            sourceCfi = "epubcfi(/6/2)",
            startOffsetInSource = 12
        )

        assertEquals("Dr. Smith", chunk.spokenText)
    }

    @Test
    fun `chunk preparation keeps original text and writes spoken text`() {
        val preferences = ReaderTtsReplacementPreferences(
            globalRules = listOf(
                ReaderTtsReplacementRule(
                    id = "dr",
                    from = "Dr.",
                    to = "Doctor",
                    wholeWord = false
                )
            )
        )
        val chunk = TtsChunk(
            text = "Dr. Smith",
            sourceCfi = "epubcfi(/6/2)",
            startOffsetInSource = 12
        )

        val prepared = listOf(chunk).withTtsReplacements(preferences, "book").single()

        assertEquals("Dr. Smith", prepared.text)
        assertEquals("Doctor Smith", prepared.spokenText)
        assertEquals("epubcfi(/6/2)", prepared.sourceCfi)
        assertEquals(12, prepared.startOffsetInSource)
    }
}
