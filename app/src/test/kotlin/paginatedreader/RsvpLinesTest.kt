package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.*
import org.junit.Test

class RsvpLinesTest {
    private val block = ParagraphBlock(AnnotatedString("word ".repeat(40)), blockIndex = 3,
        startCharOffsetInSource = 100)
    private fun line(i: Int) = NativeSpeechLine(1, block, i * 5, i * 5 + 4, i * 20f, i * 20f + 20f)

    @Test fun clippedEdgesAreExcludedAndSourceOffsetsSurvive() {
        val lines = (0..5).map(::line).fullyVisible(Rect(0f, 1f, 100f, 119f))
        assertEquals(4, lines.size)
        assertEquals(Locator(1, 3, 105), lines.first().lineStart())
        assertEquals(Locator(1, 3, 120), lines.last().lineStart())
    }

    @Test fun screenStepsCountFromActiveLineAcrossOverlappingWindowsInBothDirections() {
        val initial = (5..9).map(::line)
        val forward = RsvpLineStep(initial, Locator(1, 3, 137), 1)
        assertNull(forward.visit(initial))
        assertNull(forward.visit((8..11).map(::line)))
        assertEquals(line(12).lineStart(), forward.visit((10..14).map(::line)))
        val reverse = RsvpLineStep(initial, Locator(1, 3, 137), -1)
        assertNull(reverse.visit(initial))
        assertEquals(line(2).lineStart(), reverse.visit((1..6).map(::line)))
    }

    @Test fun followingAimsAtTwoThirdsInsideThePlayerGap() {
        val viewport = Rect(0f, 0f, 300f, 600f)
        assertEquals(10f, line(20).followDelta(viewport, 300f, 500f), 0.01f)
        assertEquals(40f, line(20).followDelta(viewport, 300f, 380f), 0.01f)
        assertEquals(-30f, line(20).followDelta(viewport, 430f, 500f), 0.01f)
    }
}
