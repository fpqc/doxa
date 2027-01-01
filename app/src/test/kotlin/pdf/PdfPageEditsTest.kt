package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.MainViewModel
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.IOException

class PdfPageEditsTest {
    private fun <T> value(initial: T): PdfViewerMutableValue<T> {
        var current = initial
        return PdfViewerMutableValue({ current }, { current = it })
    }

    private val before = listOf(VirtualPage.BlankPage("ref", 500, 700), VirtualPage.PdfPage(0))
    private val stroke = PdfAnnotation(type = AnnotationType.INK, inkType = InkType.PEN, pageIndex = 1,
        points = listOf(PdfPoint(.2f, .4f)), color = Color.Red, strokeWidth = .01f, id = "ink")
    private val ink = mapOf(1 to listOf(stroke))
    private val history = HistoryAction.Add(1, stroke)
    private val box = PdfTextBox("box", 1, Rect.Zero, "test", Color.Red, Color.Black, 14f)
    private var message: String? = null

    private fun CoroutineScope.pane() = PdfViewerSurfaceState(this).apply {
        documentSaves = mockk()
        currentBookId = value("a")
        loadedPageLayoutBookId = value("a")
        isDocumentReady = value(true)
        virtualPages = value(before)
        pageLayoutMutationVersion = value(0L)
        pdfDocument = value(null)
        displayMode = value(DisplayMode.PAGINATION)
        pendingPaginationSpreadRestorePage = mutableStateOf(null)
        effectivePdfUri = mockk()
        bookmarks = value(emptySet())
        allAnnotations = value(ink)
        textBoxes = mutableStateListOf(box)
        userHighlights = mutableStateListOf()
        undoStack = mutableStateListOf(history)
        redoStack = mutableStateListOf(history)
        viewModel = mockk(relaxUnitFun = true)
        context = mockk()
        every { context.getString(any(), "full") } returns "Save failed"
        showBanner = PdfViewerBanner { text, _, _ -> message = text }
    }

    private fun assertUnchanged(pane: PdfViewerSurfaceState) {
        val pages by pane.virtualPages
        val strokes by pane.allAnnotations
        val version by pane.pageLayoutMutationVersion
        assertSame(before, pages)
        assertSame(ink, strokes)
        assertEquals(0L, version)
        assertEquals(listOf(box), pane.textBoxes)
        assertEquals(listOf(history), pane.undoStack)
        assertEquals(listOf(history), pane.redoStack)
        assertEquals(emptySet<String>(), pane.bookmarkDirtyBookIds)
        verify(exactly = 0) { pane.viewModel.saveBookmarksUserEdit(any(), any(), any()) }
    }

    @Test fun failedInsertLeavesLayoutAndSidecarsAtTheLastSavedRevision() = runTest {
        val pane = pane()
        coEvery { pane.viewModel.addPage("a", before, 1, ink, "[]", 500, 700, null, true) } coAnswers {
            assertUnchanged(pane)
            throw IOException("full")
        }
        pane.editPage(pane.documentSaves, "a", true)
        assertEquals("Save failed", message)
        assertUnchanged(pane)
    }

    @Test fun replacingTheMountDuringSaveNeverPublishesToTheReplacement() = runTest {
        val pane = pane()
        coEvery { pane.viewModel.removePage("a", before, 0, ink, "[]") } coAnswers {
            pane.documentSaves = mockk()
            MainViewModel.PageModificationResult(before.drop(1), emptyMap(), "[]")
        }
        pane.editPage(pane.documentSaves, "a", false)
        assertUnchanged(pane)
        assertEquals(null, message)
    }

    @Test fun committedInsertionShiftsTheInkBoxesAndHistoryExactlyOnce() = runTest {
        val pane = pane()
        val after = listOf(before.first(), VirtualPage.BlankPage("new", 500, 700, true), before.last())
        val shifted = stroke.copy(pageIndex = 2)
        coEvery { pane.viewModel.addPage("a", before, 1, ink, "[]", 500, 700, null, true) } returns
            MainViewModel.PageModificationResult(after, mapOf(2 to listOf(shifted)), "[]")
        pane.editPage(pane.documentSaves, "a", true)
        val pages by pane.virtualPages
        val strokes by pane.allAnnotations
        assertSame(after, pages)
        assertEquals(shifted, strokes.getValue(2).single())
        assertEquals(2, pane.textBoxes.single().pageIndex)
        assertEquals(HistoryAction.Add(2, shifted), pane.undoStack.single())
        assertEquals(pane.undoStack.single(), pane.redoStack.single())
        assertEquals(1, pane.pendingPaginationSpreadRestorePage.value)
    }
}
