package com.aryan.reader.epubreader

import com.aryan.reader.paginatedreader.Locator
import com.aryan.reader.shared.ReaderLocator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubJumpHistoryCaptureTest {

    @Test
    fun `settled page is the current jump origin after a completed scroll`() {
        assertEquals(
            21,
            authoritativePaginatedPageIndex(
                currentPageIndex = 21,
                settledPageIndex = 21,
                isScrollInProgress = false
            )
        )
    }

    @Test
    fun `current page is used while pager scroll is still in progress`() {
        assertEquals(
            21,
            authoritativePaginatedPageIndex(
                currentPageIndex = 21,
                settledPageIndex = 19,
                isScrollInProgress = true
            )
        )
    }

    @Test
    fun `paginated jump locator resolves the authoritative page before fallback`() {
        val page22 = Locator(chapterIndex = 0, blockIndex = 22, charOffset = 0)
        val pages = EpubJumpPages(25, { index -> page22.takeIf { index == 21 } }, { 0 })
        val locator = pages.origin(
            currentPageIndex = 21,
            settledPageIndex = 21,
            isScrollInProgress = false,
            fallbackLocator = Locator(chapterIndex = 0, blockIndex = 20, charOffset = 0)
        )

        assertEquals(21, locator?.pageIndex)
        assertEquals(22, locator?.blockIndex)
        assertNull(
            pages.origin(
                currentPageIndex = -1,
                settledPageIndex = -1,
                isScrollInProgress = false,
                fallbackLocator = Locator(chapterIndex = 0, blockIndex = 0, charOffset = 0)
            )
        )
    }

    @Test
    fun originUsesOnlyTheChosenPagesChapterForFallback() {
        val fallback = Locator(3, 4, 5)
        val pages = EpubJumpPages(12, { null }, { if (it == 7) 3 else 4 })
        assertEquals(fallback.toEpubJumpLocator(7), pages.origin(7, 8, true, fallback))
        assertNull(pages.origin(7, 8, false, fallback))
        assertEquals(fallback.toEpubJumpLocator(7), EpubJumpPages(0, { null }, { null }).origin(7, 8, true, fallback))
    }

    @Test
    fun explicitLocatorWinsAndPageOnlyFallbackIsOptIn() {
        val pages = EpubJumpPages(5, { null }, { 3 })
        val exact = Locator(2, 19, 8)
        assertEquals(exact.toEpubJumpLocator(4), pages.target(20, exact))
        assertNull(pages.target(-1, exact))
        assertNull(pages.target(2))
        assertEquals(ReaderLocator(chapterIndex = 1, pageIndex = 2, cfi = "android-page:2"),
            pages.target(2, fallbackChapterIndex = 1, allowPageFallback = true))
    }

    @Test
    fun sliderConvertsSpreadsOnceAndKeepsNativeVerticalPagesUnclamped() {
        val requests = mutableListOf<Int>()
        val pages = EpubJumpPages(5, { requests.add(it); null }, { 7 })
        assertNull(pages.spreadStep(0, true))
        assertEquals("android-page:4", pages.spreadStep(3, true)?.cfi)
        assertEquals(2, pages.spreadStep(3, false)?.pageIndex)
        assertEquals(8, pages.nativeStep(9)?.pageIndex)
        assertNull(pages.nativeStep(0))
        assertEquals(listOf(4, 2, 8), requests)
        assertEquals(7, pages.spreadStep(1, false)?.chapterIndex)
    }

    @Test
    fun webViewStepIsChapterRelativeAndDoesNotNeedPagination() {
        assertNull(webViewSliderJump(0, 3, 720))
        assertEquals(ReaderLocator(chapterIndex = 3, cfi = "android-scroll:1440"), webViewSliderJump(3, 3, 720))
    }

    @Test
    fun bookmarkAndHistoryUseTheSameLocatorEncoding() {
        val locator = Locator(4, 2, 17)
        val jump = locator.toEpubJumpLocator(9)
        assertEquals(locator, androidLocatorCfiToLocator(jump.cfi!!))
        assertEquals(locator, jump.copy(cfi = "android-locator:1:1:1").toAndroidLocatorOrNull())
        assertEquals(locator, jump.copy(blockIndex = null).toAndroidLocatorOrNull())
        assertNull(androidLocatorCfiToLocator("android-locator:4:x:17"))
        assertNull(androidLocatorCfiToLocator("android-locator:4:2"))
        assertNull(androidLocatorCfiToLocator("android-page:4"))
    }
}
