package io.github.fpqc.doxa.paginatedreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageCountCacheCodecTest {

    @Test
    fun `versioned cache round trips only finalized measured counts`() {
        val encoded = PageCountCacheCodec.encode(
            counts = mapOf(0 to 10, 1 to 20, 2 to 30),
            finalizedChapters = setOf(0, 2)
        )

        val decoded = PageCountCacheCodec.decode(encoded)

        assertTrue(decoded.isVersioned)
        assertEquals(setOf(0, 2), decoded.finalizedChapters)
        assertEquals(mapOf(0 to 10, 2 to 30), decoded.counts)
    }

    @Test
    fun `legacy cache is decoded as ambiguous unfinalized counts`() {
        val decoded = PageCountCacheCodec.decode("0:10,1:20")

        assertFalse(decoded.isVersioned)
        assertEquals(mapOf(0 to 10, 1 to 20), decoded.counts)
        assertTrue(decoded.finalizedChapters.isEmpty())
    }

    @Test
    fun `checkpoint first and last counts and bound partial snapshot writes`() {
        for (size in listOf(1, 2, 3, 256, 300, 10000)) {
            val writes = (0..size).filter { shouldSavePageCounts(it, size) }
            assertEquals(1, writes.first())
            assertEquals(size, writes.last())
            assertTrue(writes.sum() < 3 * size)
        }
        assertEquals(10, (1..300).count { shouldSavePageCounts(it, 300) })
        assertFalse(shouldSavePageCounts(0, 0))
    }
}
