package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubPaginatedOpenStateTest {
    @Test fun turnsWaitForTheAnchorAndResumeDuringBackgroundCounting() {
        assertFalse(canTurnPaginatedPage(initialized = false, restoring = false))
        assertFalse(canTurnPaginatedPage(initialized = false, restoring = true))
        assertFalse(canTurnPaginatedPage(initialized = true, restoring = true))
        assertTrue(canTurnPaginatedPage(initialized = true, restoring = false))
        org.junit.Assert.assertEquals(PageWait.COUNTING, pageWait(true, false, counting = true))
    }

    @Test fun footerRequiresBothRestoredPositionAndFinalCounts() {
        for (wait in PageWait.entries) assertFalse(wait.showFooter(finalCounts = false))
        assertFalse(PageWait.RESTORING.showFooter(finalCounts = true))
        assertFalse(PageWait.COUNTING.showFooter(finalCounts = true))
        assertTrue(PageWait.NONE.showFooter(finalCounts = true))
    }

    @Test
    fun `anchor restoration takes precedence over counting and seeking waits for both`() {
        for (counting in listOf(false, true)) {
            org.junit.Assert.assertEquals(PageWait.RESTORING, pageWait(false, false, counting))
            org.junit.Assert.assertEquals(PageWait.RESTORING, pageWait(true, true, counting))
        }
        org.junit.Assert.assertEquals(PageWait.COUNTING, pageWait(true, false, true))
        org.junit.Assert.assertEquals(PageWait.NONE, pageWait(true, false, false))
    }


    @Test
    fun `paginated position save waits for initialized stable pager`() {
        assertFalse(
            shouldSavePaginatedOpenPosition(
                isPaginatedMode = true,
                hasPaginator = true,
                isPagerInitialized = false,
                isReconfigurationRestoring = false,
                pageCount = 10,
                pageToSave = 4
            )
        )

        assertFalse(
            shouldSavePaginatedOpenPosition(
                isPaginatedMode = true,
                hasPaginator = true,
                isPagerInitialized = true,
                isReconfigurationRestoring = true,
                pageCount = 10,
                pageToSave = 4
            )
        )

        assertTrue(
            shouldSavePaginatedOpenPosition(
                isPaginatedMode = true,
                hasPaginator = true,
                isPagerInitialized = true,
                isReconfigurationRestoring = false,
                pageCount = 10,
                pageToSave = 4
            )
        )
    }

    @Test
    fun `paginated position save rejects invalid pages and inactive mode`() {
        assertFalse(
            shouldSavePaginatedOpenPosition(
                isPaginatedMode = false,
                hasPaginator = true,
                isPagerInitialized = true,
                isReconfigurationRestoring = false,
                pageCount = 10,
                pageToSave = 4
            )
        )

        assertFalse(
            shouldSavePaginatedOpenPosition(
                isPaginatedMode = true,
                hasPaginator = true,
                isPagerInitialized = true,
                isReconfigurationRestoring = false,
                pageCount = 0,
                pageToSave = 0
            )
        )

        assertFalse(
            shouldSavePaginatedOpenPosition(
                isPaginatedMode = true,
                hasPaginator = true,
                isPagerInitialized = true,
                isReconfigurationRestoring = false,
                pageCount = 10,
                pageToSave = 10
            )
        )
    }
}
