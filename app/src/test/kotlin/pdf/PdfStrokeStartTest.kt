package io.github.fpqc.doxa.pdf

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import io.github.fpqc.doxa.shared.pdf.SharedPdfInkSample
import org.junit.Assert.*
import org.junit.Test

class PdfStrokeStartTest {
    private fun sample(x: Int) = SharedPdfInkSample(Offset(x.toFloat(), 0f), x.toLong())

    @Test fun penAndEraserStartAtTheFirstAcceptedMovement() {
        for (tool in listOf(PointerType.Stylus, PointerType.Eraser)) {
            assertTrue(PdfStrokeStart(Offset.Zero, 24f, tool).ready(listOf(sample(1)), false))
        }
    }

    @Test fun shortMarkReplaysBufferedAndUpSamplesExactlyOnce() {
        val stroke = PdfStrokeStart(Offset.Zero, 24f, PointerType.Touch)
        assertFalse(stroke.ready(listOf(sample(1), sample(2)), false))
        assertTrue(stroke.ready(listOf(sample(3)), true))
        val drawn = mutableListOf<SharedPdfInkSample>()
        repeat(2) { stroke.drain { drawn.add(it) } }
        assertEquals((1..3).map(::sample), drawn)
    }

    @Test fun tapStillCommitsAndCoalescedCurveCanCrossSlopAndReturn() {
        assertTrue(PdfStrokeStart(Offset.Zero, 24f, PointerType.Touch).ready(emptyList(), true))
        assertTrue(PdfStrokeStart(Offset.Zero, 24f, PointerType.Touch)
            .ready(listOf(sample(26), sample(2)), false))
    }
}
