package io.github.fpqc.doxa.epub

import io.github.fpqc.doxa.epub.stream.SourceText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class HeurisplitSourceTest {
    @Test fun referencesStayAttachedAcrossPartitionsAndWarmRestore() = runBlocking {
        val blocks = listOf("  😊 Cf. Brown on this point. Next.", "", "See pl. IV and col. III. Continue.")
        val expected = listOf("😊 Cf. Brown on this point.", "Next.", "See pl. IV and col. III.", "Continue.")
        val serial = SourceText.build(4, "en", blocks.asSequence())
        val parallel = indexSource(4, "en", blocks.joinToString("\n"), 5, 3)
        assertEquals(expected, parallel.sentences.map { parallel.read(it.range) })
        assertEquals(serial.sentences, parallel.sentences)
        val restored = SourceText.restore(4, parallel.text, parallel.blocks.map { it.endExclusive }.toIntArray(),
            parallel.sentences.flatMap { listOf(it.block, it.range.start.offset, it.range.endExclusive) }.toIntArray())
        assertEquals(parallel.sentences, restored.sentences)
        assertEquals(expected.map { parallel.text.indexOf(it) }, restored.sentences.map { it.range.start.offset })
    }

    @Test fun punctuationCompactionPreservesBlockAndSourceOffsets() = runBlocking {
        val blocks = listOf("  ...Hello. Next.", "Stop! ――! Why?", "", "Wait. ↩", "??? & ???: “――”", "😊 Done.")
        val expected = listOf("...Hello.", "Next.", "Stop! ――!", "Why?", "Wait. ↩", "??? & ???: “――”", "😊 Done.")
        val full = blocks.joinToString("\n")
        val serial = SourceText.build(2, "en", blocks.asSequence())
        val parallel = indexSource(2, "en", full, 5, 3)
        assertEquals(full, parallel.text)
        assertEquals(serial.sentences, parallel.sentences)
        assertEquals(expected, parallel.sentences.map { parallel.read(it.range) })
        assertEquals(expected.map { full.indexOf(it) }, parallel.sentences.map { it.range.start.offset })
        assertEquals(listOf(0, 0, 1, 1, 3, 4, 5), parallel.sentences.map { it.block })
    }

    @Test fun namesSurviveParallelIndexAndWarmRestore() = runBlocking {
        val blocks = listOf("   Wade v. Jacobs.  Next. ", "", "😊 St. John spoke. Then he left.")
        val expected = listOf("Wade v. Jacobs.", "Next.", "😊 St. John spoke.", "Then he left.")
        val serial = SourceText.build(7, "en-US", blocks.asSequence())
        val parallel = indexSource(7, "en-US", blocks.joinToString("\n"), 5, 3)
        assertEquals(serial.sentences, parallel.sentences)
        assertEquals(expected, parallel.sentences.map { parallel.read(it.range) })
        val restored = SourceText.restore(7, parallel.text, parallel.blocks.map { it.endExclusive }.toIntArray(),
            parallel.sentences.flatMap { listOf(it.block, it.range.start.offset, it.range.endExclusive) }.toIntArray())
        assertEquals(parallel.sentences, restored.sentences)
        assertEquals(expected.map { parallel.text.indexOf(it) }, restored.sentences.map { it.range.start.offset })
    }

    @Test fun addedBreaksAndUnrecognizedLanguages() {
        val korean = SourceText.build(2, "ko-KR", sequenceOf("오늘은 맑아요 내일은 비가 와요"))
        assertEquals(listOf("오늘은 맑아요", "내일은 비가 와요"), korean.sentences.map { korean.read(it.range) })
        val fallback = SourceText.build(1, "und", sequenceOf("One. Two."))
        assertEquals(listOf("One.", "Two."), fallback.sentences.map { fallback.read(it.range) })
    }
}
