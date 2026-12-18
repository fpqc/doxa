package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.TtsChunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class EpubSpeechStartTest {
    private val first = TtsChunk("before", "/4/2", 0)
    private val middle = TtsChunk("one two", "/4/4", 10, spokenText = "replacement")
    private val last = TtsChunk("after", "/4/4", 18)
    private val chapter = listOf(first, middle, last)

    @Test
    fun selectionChangesOnlyTheStartingChunkAndPreservesAbsoluteOffset() {
        val start = selectionSpeechStart(chapter, "/4/4", 14, wholeChunk = false)!!
        assertEquals(1, start.index)
        assertEquals(TtsChunk("two", "/4/4", 14), start.chunks[1])
        assertSame(first, start.chunks.first())
        assertSame(last, start.chunks.last())
        assertEquals("one two", chapter[1].text)
    }

    @Test
    fun selectionOnWholeChunkKeepsTheChapterQueue() {
        val start = selectionSpeechStart(chapter, "/4/4", 14, wholeChunk = true)!!
        assertSame(chapter, start.chunks)
        assertEquals(1, start.index)
        assertNull(selectionSpeechStart(emptyList(), "/4/4", 14, false))
    }

    @Test
    fun nativeVerticalCanLocateByOffsetAndSyncKeepsTheWholeChunk() {
        assertSame(middle, nativeSpeechChunk(chapter, null, 14, wholeChunk = true))
        assertEquals(TtsChunk("two", "/4/4", 14), nativeSpeechChunk(chapter, "/4/4:14", 14, false))
        assertNull(nativeSpeechChunk(chapter, null, 99, false))
    }

    @Test
    fun manualPageStartKeepsTheFollowingBoundary() {
        val tail = TtsChunk("two", "/4/4", 14)
        val start = pageSpeechStart(chapter, tail)!!
        assertEquals(1, start.index)
        assertEquals(listOf(first, tail, last), start.chunks)
        assertNull(pageSpeechStart(chapter, null))
        assertNull(pageSpeechStart(emptyList(), tail))
    }

    @Test
    fun pageStartOverridesIndexZeroWhenSourceIsUnknown() {
        val other = TtsChunk("unindexed", "/4/8", 0)
        assertEquals(listOf(other, middle, last), pageSpeechStart(chapter, other)!!.chunks)
    }
}
