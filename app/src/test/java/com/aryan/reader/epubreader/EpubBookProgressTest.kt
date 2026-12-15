package com.aryan.reader.epubreader

import com.aryan.reader.epub.EpubChapter
import org.junit.Assert.assertEquals
import org.junit.Test

class EpubBookProgressTest {
    private fun chapter(size: Int, text: String = "") =
        EpubChapter("id", "path", "title", "", text, "", plainTextLength = size)

    private val book = EpubBookProgress(listOf(chapter(100), chapter(300)))

    @Test
    fun cachedMetadataAndLongerLiveTextBothContribute() {
        val mixed = EpubBookProgress(listOf(chapter(2, "abcd"), chapter(6)))
        assertEquals(10L, mixed.total)
        assertEquals(40f, mixed.locator(1, -5))
        assertEquals(40f, mixed.locator(0, 100))
        assertEquals(100f, mixed.locator(1, 10))
        assertEquals(0f, EpubBookProgress(emptyList()).locator(0, 0))
    }

    @Test
    fun chapterTotalsDoNotOverflowInt() {
        val huge = EpubBookProgress(List(3) { chapter(Int.MAX_VALUE) })
        assertEquals(3L * Int.MAX_VALUE, huge.total)
        assertEquals(50f, huge.locator(1, Int.MAX_VALUE / 2), 0.001f)
    }

    @Test
    fun lastSpreadCompletesTheBookButOnlyDisplayRoundsDown() {
        val thirds = EpubBookProgress(listOf(chapter(3)))
        assertEquals(33.33333f, thirds.page(0, 1, false), 0.00001f)
        assertEquals(33.3, thirds.display(0, 1, false), 0.0)
        assertEquals(100f, thirds.page(0, 1, true))
        assertEquals(100.0, thirds.display(0, 1, true), 0.0)
    }

    @Test
    fun nativeExitCannotMoveBehindTheRenderedPage() {
        assertEquals(50f, book.nativePage(1, 100, 20, false))
        assertEquals(75f, book.nativePage(1, 100, 200, false))
        assertEquals(25f, book.nativePage(0, 0, 300, false))
        assertEquals(100f, book.nativePage(1, 0, 0, true))
    }

    @Test
    fun webProgressUsesChapterWeightAndTwoPixelEndToleranceOnlyAtBookEnd() {
        assertEquals(12.5f, book.web(0, 50, 200, 100))
        assertEquals(24.5f, book.web(0, 98, 200, 100))
        assertEquals(100f, book.web(1, 98, 200, 100))
        assertEquals(25f, book.web(0, 0, 50, 100))
        assertEquals(0f, EpubBookProgress(listOf(chapter(0))).web(0, 0, 50, 100))
    }
}
