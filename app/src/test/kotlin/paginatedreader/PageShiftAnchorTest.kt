package io.github.fpqc.doxa.paginatedreader

import org.junit.Assert.assertEquals
import org.junit.Test

class PageShiftAnchorTest {
    private val external = Locator(1, 0, 4)
    private val link = Locator(2, 1, 3)
    private val current = Locator(3, 1, 0)

    @Test fun reflowThenActiveNavigationThenFallback() {
        fun pick(reflow: Locator?, active: Boolean, resolving: Boolean) = pageShiftAnchor(
            reflow, external, active, 1L, link, resolving, 0L, current, null,
        )
        assertEquals(PageShiftAnchor(current, "reconfiguration"), pick(current, true, true))
        assertEquals(PageShiftAnchor(external, "explicit_external_active"), pick(null, true, true))
        assertEquals(PageShiftAnchor(link, "explicit_link"), pick(null, false, true))
        assertEquals(PageShiftAnchor(current, "last_known"), pick(null, false, false))
    }

    @Test fun recentWindowIsInclusiveAndAFutureTimestampDoesNotWin() {
        fun pick(age: Long) = pageShiftAnchor(null, external, false, age, link, false, 0, null, current)
        assertEquals(external, pick(EXPLICIT_NAVIGATION_SHIFT_ANCHOR_WINDOW_MS).locator)
        assertEquals(link, pick(EXPLICIT_NAVIGATION_SHIFT_ANCHOR_WINDOW_MS + 1).locator)
        assertEquals(link, pick(-1).locator)
    }

    @Test fun pendingExternalJumpDoesNotStealAnUnrelatedLinkTarget() {
        assertEquals(PageShiftAnchor(current, "current_page"),
            pageShiftAnchor(null, null, true, 0, link, true, 0, null, current))
        assertEquals(PageShiftAnchor(null, "none"),
            pageShiftAnchor(null, null, false, -1, null, false, -1, null, null))
    }
}
