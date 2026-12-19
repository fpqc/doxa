package io.github.fpqc.doxa.paginatedreader

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class PageCountWritesTest {
    @Test fun firstPeriodicAndLastCountsAreSavedWithoutOverlapping() = runBlocking {
        var calls = 0
        var active = 0
        coroutineScope {
            val writes = PageCountWrites(this) {
                assertEquals(1, ++active)
                yield()
                calls++
                active--
            }
            repeat(300) { writes.changed(it == 299) }
            writes.flush()
        }
        assertEquals(20, calls)
    }

    @Test fun disposeSavesTheTailOnlyOnce() = runBlocking {
        var calls = 0
        val writes = PageCountWrites(this) { calls++ }
        repeat(3) { writes.changed(false) }
        writes.flush()
        writes.flush()
        yield()
        assertEquals(2, calls)
    }
}
