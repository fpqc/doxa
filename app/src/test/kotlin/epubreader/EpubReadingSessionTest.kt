package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.Locator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubReadingSessionTest {
    private val saved = mutableListOf<Pair<Locator, String?>>()

    private fun session(initial: Locator?, seed: SourcePoint? = null, page: Int? = null) =
        EpubReadingSession(QuoteOpening(initial, AnnotationRecords()), seed, "cfi", page, emptyList()) {
            point, tag, _, _ -> saved.add(point to tag)
        }

    @Test
    fun restoredLocatorBlocksWritesUntilLandingAndKeepsItsLegacyCfi() = runTest {
        val initial = Locator(0, 1, 2)
        val reading = session(initial)
        val next = Locator(0, 1, 4)
        assertEquals(initial, reading.position.locator.value)
        assertFalse(reading.layout.initialized)
        reading.position.flush(reading.layout, next, "pending")
        assertTrue(saved.isEmpty())
        val destination = requireNotNull(reading.layout.landing.destination(null, initial))
        assertTrue(reading.layout.finishRestore(destination, initial, reading.position))
        reading.position.flush(reading.layout, next, "landed")
        assertEquals(listOf(next to "cfi"), saved)
    }

    @Test
    fun freshPagerOnlyBypassesLandingWithoutASourceOrExplicitPdfPage() {
        fun accepting(reading: EpubReadingSession): Boolean {
            reading.layout.landing.attach(null, null, freshPager = true)
            return reading.layout.landing.accepting
        }
        assertTrue(accepting(session(null)))
        assertFalse(accepting(session(null, page = 0)))
        assertFalse(accepting(session(Locator(0, 0, 0), SourcePoint(0, 92))))
    }
}
