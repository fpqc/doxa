package io.github.fpqc.doxa.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReaderTtsPlaylistTest {

    @Test
    fun `only forward skips can reuse an existing playlist item`() {
        assertEquals(3, resolveSharedTtsReusablePlaylistIndex(playlistIndex = 3, direction = 1))
        assertNull(resolveSharedTtsReusablePlaylistIndex(playlistIndex = 3, direction = -1))
        assertNull(resolveSharedTtsReusablePlaylistIndex(playlistIndex = null, direction = 1))
        // A negative index is not a real playlist slot.
        assertNull(resolveSharedTtsReusablePlaylistIndex(playlistIndex = -1, direction = 1))
        // Direction 0 is not a skip in either direction.
        assertNull(resolveSharedTtsReusablePlaylistIndex(playlistIndex = 3, direction = 0))
    }

    private fun insertAt(target: Int, ids: List<Int>): Int? =
        resolveSharedTtsContiguousPlaylistInsertPosition(target, ids.size) { ids[it] }

    @Test
    fun `one pass agrees with the original list rule even for gaps and duplicates`() {
        fun checkIds(ids: List<Int>) {
            for (target in -1..5) {
                val allowed = target >= 0 && target !in ids && (target == 0 || target - 1 in ids)
                val expected = if (allowed) ids.indexOfFirst { it > target }.let { if (it < 0) ids.size else it } else null
                assertEquals(expected, insertAt(target, ids))
            }
            if (ids.size < 5) for (id in -1..3) checkIds(ids + id)
        }
        checkIds(emptyList())
    }

    @Test
    fun `insert position keeps the playlist sorted and refuses gaps`() {
        assertEquals(2, insertAt(2, listOf(0, 1)))
        // Gap at 2 with 3 following: refused rather than leaving a hole.
        assertNull(insertAt(3, listOf(0, 1)))
        // Insert before a larger existing id.
        assertEquals(0, insertAt(0, listOf(1, 2)))
        // Insert at the end when the predecessor is already there.
        assertEquals(3, insertAt(3, listOf(0, 1, 2)))
        // Already present: nothing to do.
        assertNull(insertAt(1, listOf(0, 1)))
    }

    @Test
    fun `forward skip waits only while the target is prefetching without a playlist slot`() {
        assertTrue(
            shouldWaitForSharedInFlightTtsSkip(
                direction = 1,
                isTargetPrefetching = true,
                targetPlaylistIndex = null,
            ),
        )
        // Backward skips seek rather than reuse, so they never wait.
        assertFalse(
            shouldWaitForSharedInFlightTtsSkip(
                direction = -1,
                isTargetPrefetching = true,
                targetPlaylistIndex = null,
            ),
        )
        // Already has a playlist slot: no wait.
        assertFalse(
            shouldWaitForSharedInFlightTtsSkip(
                direction = 1,
                isTargetPrefetching = true,
                targetPlaylistIndex = 2,
            ),
        )
        // Not prefetching: nothing in flight to wait for.
        assertFalse(
            shouldWaitForSharedInFlightTtsSkip(
                direction = 1,
                isTargetPrefetching = false,
                targetPlaylistIndex = null,
            ),
        )
    }

    @Test
    fun `chunk generation gives up after bounded failures`() {
        assertFalse(shouldGiveUpSharedTtsChunkGeneration(0))
        assertFalse(shouldGiveUpSharedTtsChunkGeneration(1))
        assertTrue(shouldGiveUpSharedTtsChunkGeneration(MAX_TTS_CHUNK_GENERATION_FAILURES))
        assertTrue(shouldGiveUpSharedTtsChunkGeneration(99))
        // The limit is a parameter so a caller can be stricter or looser.
        assertTrue(shouldGiveUpSharedTtsChunkGeneration(1, maxFailures = 1))
        assertFalse(shouldGiveUpSharedTtsChunkGeneration(1, maxFailures = 5))
    }
}
