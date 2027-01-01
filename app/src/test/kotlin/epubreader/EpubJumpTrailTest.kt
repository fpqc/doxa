package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.ReaderLocator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class EpubJumpTrailTest {
    private val trail = EpubJumpTrail()
    private val visit = EpubReturnVisit()
    private fun page(index: Int) = ReaderLocator(pageIndex = index, chapterIndex = index / 10)
    private fun preview(index: Int) = EpubOverviewReturn(OverviewPagePosition(index / 10, index % 10))

    @Test fun backAndForwardCaptureTheLiveDeparturePage() {
        trail.record(page(1), page(12), 3, visit, ::preview)
        assertEquals(page(1), visit.marker(trail.history, 30))
        val departure = preview(14)
        assertEquals(page(1), trail.follow(page(1), page(14), 3, visit) {
            assertEquals(14, it)
            departure
        })
        assertSame(departure, visit.preview(page(14)))
        assertEquals(page(14), visit.marker(trail.history, 30))
        assertEquals(page(14), trail.follow(page(14), page(2), 3, visit, ::preview))
        assertEquals(listOf(page(2), page(14)), trail.history.locators)
        assertEquals(page(2), visit.marker(trail.history, 30))
    }

    @Test fun newBranchDiscardsForwardAndAnOldMarkerCannotRedirectIt() {
        trail.record(page(1), page(10), 3, visit, ::preview)
        trail.follow(page(1), page(10), 3, visit, ::preview)
        trail.record(page(1), page(22), 3, visit, ::preview)
        assertNull(visit.preview(page(10)))
        assertNull(trail.history.forwardLocator)
        trail.follow(page(1), page(22), 3, visit, ::preview)
        assertNull(trail.follow(page(10), page(1), 3, visit) { error("stale return") })
        assertEquals(page(22), trail.history.forwardLocator)
    }

    @Test fun pruningTheSelectedMarkerDoesNotJumpToItsNewNeighbor() {
        trail.record(page(1), page(20), 3, visit, ::preview)
        trail.record(page(20), page(12), 3, visit, ::preview)
        assertEquals(page(20), visit.marker(trail.history, 30))
        assertNull(trail.follow(page(20), page(12), 2, visit, ::preview))
        assertEquals(page(12), trail.history.locators[trail.history.cursor])
        assertNull(visit.preview(page(12)))
        trail.prune(2)
        assertEquals(page(1), trail.follow(page(1), page(12), 2, visit, ::preview))
    }

    @Test fun changingLayoutLeavesHistoryButDoesNotReviveThePreview() {
        trail.record(page(1), page(12), 2, visit, ::preview)
        val next = EpubReturnVisit()
        assertNull(next.marker(trail.history, 20))
        assertNull(next.preview(page(1)))
        trail.record(page(12), page(12), 2, next) { error("no-op return") }
        assertEquals(page(1), trail.history.backLocator)
        trail.prune(1)
        assertEquals(listOf(page(1)), trail.history.locators)
        assertNull(next.marker(trail.history, 10))
    }
}
