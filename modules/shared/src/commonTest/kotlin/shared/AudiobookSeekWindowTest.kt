package io.github.fpqc.doxa.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class AudiobookSeekWindowTest {
    private val chapters = listOf(
        SharedAudiobookChapter("a", "One", 1_000, 12_000),
        SharedAudiobookChapter("b", "Two", 10_000),
        SharedAudiobookChapter("c", "Three", 23_000),
    )

    @Test
    fun boundariesUseTheNewChapterAndClampOverlaps() {
        val first = chapters.seekWindow(9_999, 25_000)
        assertEquals(10_000L, first.endMs)
        val window = chapters.seekWindow(10_000, 25_000)
        assertEquals(AudiobookSeekWindow(10_000, 23_000, 1), window)
        assertEquals(0L, window.elapsedMs(10_000))
        assertEquals(10_500L, window.positionMs(500f))
        assertEquals(23_000L, window.positionMs(50_000f))
        assertEquals(10_000L, window.positionMs(-1f))
        assertEquals(AudiobookSeekWindow(23_000, 25_000, 2), chapters.seekWindow(25_000, 25_000))
    }

    @Test
    fun noChaptersIntroGapAndUnknownDurationFallBackToBook() {
        val book = AudiobookSeekWindow(0, 25_000, null)
        assertEquals(book, emptyList<SharedAudiobookChapter>().seekWindow(8_000, 25_000))
        assertEquals(book, chapters.seekWindow(500, 25_000))
        assertEquals(book, chapters.take(1).seekWindow(13_000, 25_000))
        assertEquals(0L, chapters.seekWindow(0, 0).durationMs)
    }
}
