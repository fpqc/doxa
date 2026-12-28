package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.ui.PageTurnStyle
import org.junit.Assert.*
import org.junit.Test

class PagerExperimentTest {
    @Test fun onlyFastStartsRetained() {
        for (type in listOf("debug", "release", "releaseOffline")) {
            val options = PagerExperiment(type)
            assertFalse(options.enabled)
            assertNull(options.style(PageTurnStyle.PLAY_BOOKS))
        }
        val fast = PagerExperiment("fastRelease")
        assertTrue(fast.enabled)
        assertEquals(PageTurnStyle.PLAY_BOOKS, fast.style(null))
        for (style in PageTurnStyle.entries) assertEquals(style, fast.style(style))
    }

    @Test fun checkboxAndSlideRemainSessionChoices() {
        val options = PagerExperiment("fastRelease")
        options.select(null)
        options.enabled = false
        assertFalse(options.enabled)
        options.enabled = true
        assertNull(options.style(PageTurnStyle.PLAY_BOOKS))
        options.select(PageTurnStyle.IBOOKS)
        assertEquals(PageTurnStyle.IBOOKS, options.style(PageTurnStyle.PLAY_BOOKS))
        assertEquals(PageTurnStyle.PLAY_BOOKS, PagerExperiment("fastRelease").style(PageTurnStyle.PLAY_BOOKS))
    }
}
