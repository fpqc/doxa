package com.aryan.reader.epubreader

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class EpubChapterStateTest {
    private val chapter = ChapterLoadingResult(
        "head", listOf("one", "two", "three"), 1, true,
        chunkElementStartIndices = listOf(0, 2, 6), chunkElementCounts = listOf(2, 4, 1)
    )

    @Test
    fun paginationNeverInvokesTheHtmlLoader() = runTest {
        val state = EpubChapterState(EpubChapterConsumer.PAGED)
        state.prepare(false) { error("Unexpected read") }
        assertFalse(state.parsing)
        assertEquals(0, state.count)
    }

    @Test
    fun nativeRetainsSpeechCountsWithoutMarkup() = runTest {
        val state = EpubChapterState(EpubChapterConsumer.NATIVE)
        state.prepare(false) { chapter }
        assertEquals(3, state.count)
        assertEquals(initialReaderLoadedChunkCount(3, 1), state.loaded)
        assertEquals(1, state.target)
        assertEquals("", state.head)
        assertTrue(state.chunks.isEmpty() && state.counts.isEmpty() && state.starts.isEmpty())
    }

    @Test
    fun webPublishesTogetherAndClearsOnDisposal() = runTest {
        val state = EpubChapterState(EpubChapterConsumer.WEB)
        state.prepare(false) { assertTrue(state.parsing); chapter }
        assertFalse(state.parsing)
        assertEquals(0, state.top)
        assertEquals(1, state.target)
        assertSame(chapter.chunks, state.chunks)
        assertEquals(chapter.head, state.head)
        assertEquals(chapter.chunkElementCounts, state.counts)
        assertEquals(chapter.chunkElementStartIndices, state.starts)
        state.clear()
        assertTrue(state.parsing)
        assertTrue(state.chunks.isEmpty())
        assertEquals(0, state.count)
    }

    @Test
    fun endAndEmptyChaptersHaveBoundedTargets() = runTest {
        val state = EpubChapterState(EpubChapterConsumer.WEB)
        state.prepare(true) { chapter }
        assertEquals(2, state.top)
        assertEquals(2, state.target)
        state.prepare(true) { ChapterLoadingResult("", emptyList(), 0, false) }
        assertFalse(state.parsing)
        assertEquals(0, state.target)
        assertEquals(0, state.loaded)
    }
}
