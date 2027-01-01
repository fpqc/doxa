package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateListOf
import io.github.fpqc.doxa.shared.ReaderLocator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubSurfaceHighlightsTest {
    private val marks = mutableStateListOf<UserHighlight>()
    private val navigation = EpubReaderNavigationState()
    private val editor = EpubSurfaceHighlights(marks, navigation)

    private fun create(chapter: Int?, fallback: Int) {
        editor.create("same", "line", "#FFEEDD", ReaderLocator(chapterIndex = chapter), HighlightStyle.BACKGROUND, fallback)
    }

    @Test fun noteAndStyleStayWithTheNewMarkWhenTwoRangesShareACfi() {
        create(1, 0)
        val first = marks.first()
        navigation.requestHighlightNote(null)
        create(null, 4)
        val latest = requireNotNull(navigation.noteTarget(marks))
        assertSame(marks.last(), latest)
        assertEquals(4, latest.chapterIndex)
        assertEquals(4, latest.locator.chapterIndex)
        assertEquals("same", latest.locator.cfi)
        assertEquals("line", latest.locator.textQuote)
        val noted = latest.copy(note = "retain")
        marks[1] = noted
        editor.recolor(latest.id, 0xffeeddcc.toInt(), HighlightStyle.UNDERLINE)
        assertEquals(noted.recoloredTo(0xffeeddcc.toInt()).copy(style = HighlightStyle.UNDERLINE), marks.last())
        assertSame(first, marks.first())
        assertSame(marks.last(), navigation.noteTarget(marks))
        marks.removeAt(1)
        editor.recolor(latest.id, 0, HighlightStyle.BACKGROUND)
        editor.repair(listOf(noted))
        assertEquals(listOf(first), marks.toList())
    }

    @Test fun eachModeReadsTheCurrentChapterOnceAndOnlyForNonemptyBooks() {
        assertTrue(editor.nearby { error("empty") }.isEmpty())
        for (chapter in 0..4) create(chapter, 42)
        var reads = 0
        assertEquals(listOf(1, 2, 3), editor.nearby { reads++; 2 }.map { it.chapterIndex })
        assertEquals(1, reads)
        assertTrue(editor.nearby { null }.isEmpty())
    }
}
