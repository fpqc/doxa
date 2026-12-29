package io.github.fpqc.doxa.paginatedreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaginatedReconfigurationTest {

    @Test
    fun correctionsWaitForBothTheFingerAndTheReleaseAnimation() {
        val spreads = ReadingSpreads()
        spreads.attach(47)
        spreads.correct(3, 200)
        for (page in listOf(1, 765)) {
            for (counting in listOf(false, true)) {
                assertEquals(false, canRenumberSpreads(true, false, 0f, counting, page))
                assertEquals(false, canRenumberSpreads(false, true, 0f, counting, page))
                assertEquals(false, canRenumberSpreads(false, false, -.2f, counting, page))
            }
        }
        assertEquals(false, canRenumberSpreads(false, false, 0f, true, 765))
        assertEquals(true, canRenumberSpreads(false, false, 0f, true, 1))
        assertEquals(true, canRenumberSpreads(false, false, 0f, false, 766))
        assertEquals(966, spreads.settle(766, paired = false))
    }

    @Test
    fun `visible page locator is preferred for reconfiguration restore`() {
        val visiblePageLocator = Locator(chapterIndex = 2, blockIndex = 40, charOffset = 12)
        val fallbackLocator = Locator(chapterIndex = 1, blockIndex = 10, charOffset = 3)

        val anchor = resolvePaginatedReconfigurationAnchor(
            currentPageLocator = visiblePageLocator,
            fallbackLocator = fallbackLocator
        )

        assertEquals(visiblePageLocator, anchor)
    }

    @Test
    fun `last known locator is used when current page is temporarily unavailable`() {
        val fallbackLocator = Locator(chapterIndex = 3, blockIndex = 90, charOffset = 24)

        val anchor = resolvePaginatedReconfigurationAnchor(
            currentPageLocator = null,
            fallbackLocator = fallbackLocator
        )

        assertEquals(fallbackLocator, anchor)
    }

    @Test
    fun `missing page and fallback locators leave restore unset`() {
        val anchor = resolvePaginatedReconfigurationAnchor(
            currentPageLocator = null,
            fallbackLocator = null
        )

        assertNull(anchor)
    }
}
