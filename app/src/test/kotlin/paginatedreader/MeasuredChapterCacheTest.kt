package io.github.fpqc.doxa.paginatedreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class MeasuredChapterCacheTest {
    private val page = Page(emptyList())
    private fun cache(mib: Int) = MeasuredChapterCache(mib * 1024L * 1024)

    @Test fun smallFilesDoNotImmediatelyDisplaceAnEntireJumpRoute() {
        val cache = cache(512)
        val chapter = List(80) { page }
        cache.put(0, chapter)
        repeat(81) { cache.put(it + 1, List(20) { page }) }
        assertSame(chapter, cache[0])
        assertNotNull(cache[81])
    }

    @Test fun tinyAndEmptyFilesAreBoundedAndRespectRecency() {
        val cache = cache(512)
        repeat(288) { cache.put(it, emptyList()) }
        assertNotNull(cache[0])
        cache.put(288, listOf(page))
        assertNull(cache[1])
        assertNotNull(cache[0])
        assertEquals(288, cache.snapshot().size)
    }

    @Test fun largeChaptersKeepThePreviousWindowEvenOnSmallHeaps() {
        val cache = cache(64)
        val huge = List(5000) { page }
        repeat(13) { cache.put(it, huge) }
        assertNull(cache[0])
        for (index in 1..12) assertSame(huge, cache[index])
    }

    @Test fun smallerHeapsRetainFewerChaptersAndReplacementReleasesWeight() {
        val small = cache(128)
        val large = cache(512)
        for (cache in listOf(small, large)) {
            repeat(25) { cache.put(it, List(32) { page }) }
        }
        assertNull(small[0])
        assertNotNull(large[0])
        small.put(1, emptyList())
        small.put(25, List(24) { page })
        assertNotNull(small[2])
    }
}
