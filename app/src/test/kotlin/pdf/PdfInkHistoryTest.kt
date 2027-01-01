package io.github.fpqc.doxa.pdf

import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class PdfInkHistoryTest {
    private val a = PdfAnnotation(type = AnnotationType.INK, inkType = InkType.PEN, pageIndex = 0,
        points = listOf(PdfPoint(.2f, .4f)), color = Color.Red, strokeWidth = .01f, id = "a")
    private val b = a.copy(id = "b")

    @Test fun addAndBatchUndoOnlyRemoveMatchingIds() {
        val other = listOf(b.copy(pageIndex = 1))
        val original = mapOf(0 to listOf(a, b), 1 to other)
        for (action in listOf(HistoryAction.Add(0, b), HistoryAction.AddMany(0, listOf(b)))) {
            val undone = replayPdfInk(original, action, true)
            assertEquals(listOf(a), undone[0])
            assertSame(other, undone[1])
            assertEquals(listOf("a", "b"), replayPdfInk(undone, action, false)[0]!!.map { it.id })
        }
    }

    @Test fun removalAndStyleReplayKeepUnrelatedStrokes() {
        val removed = HistoryAction.Remove(mapOf(0 to listOf(b)))
        val restored = replayPdfInk(mapOf(0 to listOf(a)), removed, true)
        val style = HistoryAction.StyleChange(0, listOf(b), listOf(b.copy(color = Color.Blue)))
        val changed = replayPdfInk(restored, style, false)
        assertEquals(Color.Blue, changed[0]!!.last().color)
        assertEquals(Color.Red, replayPdfInk(changed, style, true)[0]!!.last().color)
        assertEquals(listOf(a), replayPdfInk(changed, removed, false)[0])
    }

    @Test fun leavingEditModeRestoresTransientTransformAndStyle() {
        val surface = PdfViewerSurfaceState(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
        var pages = mapOf(0 to listOf(a, b))
        surface.allAnnotations = PdfViewerMutableValue({ pages }, { pages = it })
        surface.displayPageRatios = PdfDisplayRatios({ listOf(1f) }, { emptyList() })
        val editor = surface.inkEditor
        editor.onSelectionTapResult(0, a.id)
        editor.onSelectionTransformStart(0)
        editor.onSelectionTransformUpdate(0, PdfSelectionTransform.Move(.1f, .1f))
        check(pages.getValue(0).first().points != a.points)
        editor.clear()
        assertEquals(listOf(a, b), pages.getValue(0))
        editor.onSelectionTapResult(0, b.id)
        editor.onSelectionColorLive(Color.Blue)
        editor.clear()
        assertEquals(listOf(a, b), pages.getValue(0))
        check(editor.inkSelection.isEmpty && !editor.transforming)
    }
}
