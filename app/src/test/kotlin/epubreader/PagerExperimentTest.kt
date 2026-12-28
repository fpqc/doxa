package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.ui.PageTurnStyle
import org.junit.Assert.*
import org.junit.Test

class PagerExperimentTest {
    @Test fun fastAndLibreReleaseStartRetainedWithTheReaderStyle() {
        for ((type, flavor) in listOf("fastRelease" to "oss", "release" to "libre")) {
            val options = PagerExperiment(type, flavor)
            assertTrue(options.enabled)
            assertEquals(PageTurnStyle.PLAY_BOOKS, options.style(null))
            for (style in PageTurnStyle.entries) assertEquals(style, options.style(style))
        }
    }

    @Test fun otherVariantsKeepTheStandardPager() {
        for (flavor in listOf("oss", "libre")) {
            for (type in listOf("debug", "release", "releaseOffline")) {
                if (flavor == "libre" && type == "release") continue
                val options = PagerExperiment(type, flavor)
                assertFalse(options.enabled)
                assertNull(options.style(PageTurnStyle.PLAY_BOOKS))
            }
        }
    }

    @Test fun checkboxAndSlideRemainSessionChoices() {
        val options = PagerExperiment("release", "libre")
        options.select(null)
        options.enabled = false
        assertFalse(options.enabled)
        options.enabled = true
        assertNull(options.style(PageTurnStyle.PLAY_BOOKS))
        options.select(PageTurnStyle.IBOOKS)
        assertEquals(PageTurnStyle.IBOOKS, options.style(PageTurnStyle.PLAY_BOOKS))
        assertEquals(PageTurnStyle.PLAY_BOOKS, PagerExperiment("release", "libre").style(PageTurnStyle.PLAY_BOOKS))
    }
}
