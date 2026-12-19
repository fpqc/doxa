package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.PaginationProgress
import org.junit.Assert.*
import org.junit.Test

class PaginationProgressTest {
    @Test fun percentageNeverAnnouncesCompletionEarly() {
        val progress = PaginationProgress(listOf(10000))
        assertEquals(0, progress.percent)
        progress.consumed(0, 4, 5)
        assertEquals(80, progress.percent)
        progress.consumed(0, 9999, 10000)
        assertEquals(99, progress.percent)
        progress.finalized(0)
        assertEquals(100, progress.percent)
    }

    @Test fun cachedAndOutOfOrderSourcesCountOnceAndSilentFilesCountToo() {
        val progress = PaginationProgress(listOf(1, 1, 1))
        assertFalse(progress.started)
        progress.useSentenceCounts(intArrayOf(6, 3, 0))
        assertTrue(progress.hasStableStart(0))
        progress.finalized(1)
        progress.finalized(1)
        assertFalse(progress.hasStableStart(2))
        progress.consumed(0, 2, 4)
        progress.consumed(0, 1, 4)
        assertEquals(.6f, progress.fraction, .0001f)
        progress.finalized(0)
        assertTrue(progress.hasStableStart(2))
        assertEquals(.9f, progress.fraction, .0001f)
        progress.finalized(2)
        assertEquals(1f, progress.fraction, 0f)
    }

    @Test fun lastDrainedBatchIsNotACommittedCount() {
        val progress = PaginationProgress(listOf(80))
        progress.begin()
        progress.consumed(0, 4, 8)
        progress.consumed(0, 8, 8)
        assertEquals(.5f, progress.fraction, 0f)
        progress.finalized(0)
        assertEquals(1f, progress.fraction, 0f)
    }
}
