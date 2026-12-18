package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.paginatedreader.Locator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubPositionWritesTest {
    private val start = Locator(1, 2, 3)
    private val moved = start.copy(charOffset = 4)
    private val next = start.copy(chapterIndex = 2)

    @Test
    fun pauseStopAndDisposalSkipOnlyAlreadyEmittedPositions() {
        val writes = EpubPositionWrites(start, "first")
        assertNull(writes.pendingFlush(null))
        assertNull(writes.pendingFlush(start))
        val pending = requireNotNull(writes.pendingFlush(moved))
        assertEquals(EpubPositionWrites.Flush(moved, "first"), pending)
        assertEquals(pending, writes.pendingFlush(moved))
        writes.record(pending.locator, pending.cfi)
        assertNull(writes.pendingFlush(moved))
    }

    @Test
    fun pageOnlyWritesRetainTheLastCfiForItsOwnChapter() {
        val writes = EpubPositionWrites(start, "first")
        assertEquals(EpubPositionWrites.Flush(next, null), writes.pendingFlush(next))
        writes.record(next, null)
        writes.record(next.copy(blockIndex = 4), " ")
        assertEquals(EpubPositionWrites.Flush(moved, "first"), writes.pendingFlush(moved))
        assertEquals(EpubPositionWrites.Flush(next, null), writes.pendingFlush(next))
    }

    @Test
    fun exactReplyCanRefineAnAlreadyFlushedLocator() {
        val writes = EpubPositionWrites(start, "first")
        writes.record(next, null)
        writes.record(next, "exact")
        assertNull(writes.pendingFlush(next))
        assertEquals("exact", writes.pendingFlush(next.copy(charOffset = 9))?.cfi)
        assertEquals(EpubPositionWrites.Flush(start, null), writes.pendingFlush(start))
    }

    @Test
    fun unanchoredCfiNeverSeedsTheFirstChapter() {
        val writes = EpubPositionWrites(null, "orphan")
        assertEquals(EpubPositionWrites.Flush(start, null), writes.pendingFlush(start))
    }
}
