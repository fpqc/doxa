package io.github.fpqc.doxa.epub

import io.github.fpqc.doxa.epub.stream.SourceText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SourceIndexTest {
    @Test
    fun partitionsPreserveEverySentenceAndBlock() = runBlocking {
        val text = buildString {
            append("\n\n")
            repeat(24000) {
                append("Chapter $it. A line with \uD83D\uDE80 and more words.\n")
                if (it % 31 == 0) append('\n')
            }
            append("x".repeat(75000))
            append("\n\n")
        }
        val reference = SourceText.build(7, "en", text.splitToSequence('\n'))
        for (budget in listOf(Int.MAX_VALUE, 4096, 65536)) {
            for (workers in listOf(1, 2, 4)) {
                val indexed = indexSource(7, "en", text, budget, workers)
                assertSame(text, indexed.text)
                assertEquals(reference.blocks, indexed.blocks)
                assertEquals(reference.sentences, indexed.sentences)
                assertEquals(reference.sentences.map { it.id }, indexed.sentences.map { it.id })
            }
        }
    }

    @Test
    fun tinyAndRepeatedFilesHaveDistinctOrderedPoints() = runBlocking {
        val all = (0 until 500).flatMap { i ->
            val indexed = indexSource(i, "en", if (i % 3 == 0) "" else "A.\nB.", 1, 2)
            indexed.sentences.map { it.id }
        }
        assertEquals(666, all.size)
        assertEquals(all.distinct().sorted(), all)
    }
}
