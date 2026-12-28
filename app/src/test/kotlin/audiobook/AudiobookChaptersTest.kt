package io.github.fpqc.doxa.audiobook

import io.github.fpqc.doxa.shared.SharedAudiobookChapter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class AudiobookChaptersTest {
    @Test fun validChapterStartsAreUniqueAndOrderedWithinTheBook() {
        val book = AudiobookPlaybackRequest(
            "a", "a.m4b", "A", durationMs = 300L,
            chapters = listOf(150L, -1L, 0L, 300L, 150L, 400L, 200L).map {
                SharedAudiobookChapter("id-$it", "Chapter", it)
            },
        )
        assertArrayEquals(longArrayOf(0, 150, 200), book.chapterStarts())
        assertArrayEquals(longArrayOf(0, 150, 200, 300, 400), book.copy(durationMs = 0).chapterStarts())
        assertArrayEquals(longArrayOf(), book.copy(chapters = emptyList()).chapterStarts())
    }

    @Test fun chapterTransitionsIncludeTheExactBoundaryAndAllowAnIntro() {
        val starts = longArrayOf(200, 500, 900)
        assertEquals(-1, starts.chapterIndex(199))
        assertEquals(0, starts.chapterIndex(200))
        assertEquals(0, starts.chapterIndex(499))
        assertEquals(1, starts.chapterIndex(500))
        assertEquals(2, starts.chapterIndex(901))
    }
}
