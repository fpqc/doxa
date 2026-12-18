package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderLocator
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubSavedJumpTest {
    private val location = Locator(2, 4, 9)
    private val stored = ReaderLocator(chapterIndex = 2, blockIndex = 4, charOffset = 9, pageIndex = 88)
    private val legacy = "android-locator:2:3:7"

    private fun pin(locator: ReaderLocator, cfi: String = legacy) =
        EpubSavedJump(Bookmark(cfi, "Chapter", null, "words", 89, 100, 2, locator))

    private fun mark(locator: ReaderLocator, cfi: String = legacy) =
        EpubSavedJump(UserHighlight("id", cfi, "words", HighlightColor.YELLOW, 2, locator = locator))

    @Test fun storedTextWinsOverLegacyAndOldPageForBothKinds() = runTest {
        val pages = mockk<BookPaginator>()
        coEvery { pages.findStablePageForLocator(location) } returns 6
        for (jump in listOf(pin(stored), mark(stored))) {
            for (mode in RenderMode.entries) {
                assertEquals(EpubSavedJump.Landing(6, location), jump.resolve(mode, pages) { _, _ -> error("unexpected conversion") })
                assertEquals(stored, jump.history)
            }
        }
    }

    @Test fun onlyBookmarkDecodesItsSeparateLegacyField() = runTest {
        val old = ReaderLocator(chapterIndex = 2)
        val mode = RenderMode.VERTICAL_SCROLL
        val result = pin(old).resolve(mode, null) { _, _ -> error("native fallback expected") }
        assertEquals(EpubSavedJump.Landing(null, Locator(2, 3, 7)), result)
        assertEquals(EpubSavedJump.Landing(null, location), mark(old).resolve(mode, null) { chapter, cfi ->
            assertEquals(2, chapter)
            assertEquals(legacy, cfi)
            location
        })
    }

    @Test fun unavailablePageKeepsTextOnlyForVertical() = runTest {
        val pages = mockk<BookPaginator>()
        coEvery { pages.findStablePageForLocator(location) } returns null
        coEvery { pages.findStableChapterStartPage(2) } returns 4
        for (jump in listOf(pin(stored), mark(stored))) {
            assertEquals(EpubSavedJump.Landing(4, location), jump.resolve(RenderMode.VERTICAL_SCROLL, pages) { _, _ -> null })
            assertEquals(EpubSavedJump.Landing(4, Locator(2, 0, 0), true), jump.resolve(RenderMode.PAGINATED, pages) { _, _ -> null })
        }
    }

    @Test fun unresolvedCfiStillAllowsVerticalDocumentFallback() = runTest {
        val old = ReaderLocator(chapterIndex = 2)
        for (jump in listOf(pin(old, "bad"), mark(old, "bad"))) {
            assertNull(jump.resolve(RenderMode.PAGINATED, null) { _, _ -> null })
            assertEquals(EpubSavedJump.Landing(null, null), jump.resolve(RenderMode.VERTICAL_SCROLL, null) { _, _ -> null })
        }
    }
}
