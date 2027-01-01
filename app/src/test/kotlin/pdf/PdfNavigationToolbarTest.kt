package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class PdfNavigationToolbarTest {
    private fun <T> value(initial: T): PdfViewerMutableValue<T> {
        var current = initial
        return PdfViewerMutableValue({ current }, { current = it })
    }

    private val pages = listOf(VirtualPage.BlankPage("front", 500, 700), VirtualPage.PdfPage(7))
    private val stroke = PdfAnnotation(type = AnnotationType.INK, inkType = InkType.PEN, pageIndex = 1,
        points = listOf(PdfPoint(.2f, .4f)), color = Color.Red, strokeWidth = .01f, id = "ink")

    private fun CoroutineScope.pane() = PdfViewerSurfaceState(this).also { pane ->
        pane.coroutineScope = this
        pane.documentSaves = mockk()
        pane.ownsPaneGlobals = true
        pane.virtualPages = value(pages)
        pane.initialScrollDone = value(true)
        pane.pendingRestorePage = value(null)
        pane.pendingPaginationSpreadRestorePage = mutableStateOf(null)
        pane.allAnnotations = value(emptyMap())
        pane.undoStack = mutableStateListOf()
        pane.redoStack = mutableStateListOf(HistoryAction.Add(1, stroke))
    }

    @Test fun delayedImportRequiresOriginalDocumentLayoutAndFocus() = runTest {
        val pane = pane()
        val saves = pane.documentSaves
        val ink by pane.allAnnotations
        assertFalse(pane.appendDemoInk(saves, pages.toMutableList(), 1, listOf(stroke)))
        pane.ownsPaneGlobals = false
        assertFalse(pane.appendDemoInk(saves, pages, 1, listOf(stroke)))
        pane.ownsPaneGlobals = true
        pane.documentSaves = mockk()
        assertFalse(pane.appendDemoInk(saves, pages, 1, listOf(stroke)))
        assertTrue(ink.isEmpty())
        assertTrue(pane.undoStack.isEmpty())
        assertEquals(1, pane.redoStack.size)
        assertTrue(pane.appendDemoInk(pane.documentSaves, pages, 1, listOf(stroke)))
        assertEquals(listOf(stroke), ink[1])
        assertEquals(1, pane.undoStack.size)
        assertTrue(pane.redoStack.isEmpty())
    }

    @Test fun restoreMapsThePendingPageBeforeReflow() = runTest {
        val pane = pane()
        pane.initialScrollDone = value(false)
        pane.pendingRestorePage = value(1)
        assertEquals(7, pane.reflowTargetPage())
    }

    @Test fun selectOrOpenDuringRestoreKeepsDisplayIndexEvenIfPagerShowsAnotherPage() = runTest {
        val pane = pane()
        pane.viewModel = mockk(relaxUnitFun = true)
        pane.activeTabBookId = "book"
        pane.currentBookId = value("book")
        pane.tabStateMap = mutableStateMapOf()
        pane.openTabs = listOf(mockk<RecentFileItem> { every { bookId } returns "other" })
        pane.saveAllData = { Job().apply { complete() } }
        pane.currentPage = 3
        pane.pendingRestorePage = value(1)
        pane.initialScrollDone = value(false)
        pane.changeTab("other", PdfTabAction.SELECT)
        yield()
        verify(exactly = 1) { pane.viewModel.switchTab("other") }
        assertEquals(1, pane.tabStateMap["book"])
        assertEquals(7, pane.reflowTargetPage())

        pane.initialScrollDone = value(true)
        pane.pendingPaginationSpreadRestorePage.value = 0
        pane.changeTab("new", PdfTabAction.OPEN)
        yield()
        verify(exactly = 1) { pane.viewModel.switchTab("new") }
        assertEquals(0, pane.tabStateMap["book"])
        pane.pendingPaginationSpreadRestorePage.value = null
        pane.changeTab("other", PdfTabAction.SELECT)
        yield()
        assertEquals(3, pane.tabStateMap["book"])
    }

    @Test fun closingLastTabChecksFocusAfterSave() = runTest {
        val pane = pane()
        pane.viewModel = mockk(relaxUnitFun = true)
        pane.activeTabBookId = "book"
        pane.openTabs = listOf(mockk<RecentFileItem> { every { bookId } returns "book" })
        val save = Job()
        pane.saveAllData = { save }
        var exits = 0
        pane.onNavigateBack = { exits++ }
        pane.changeTab("book", PdfTabAction.CLOSE)
        yield()
        pane.ownsPaneGlobals = false
        save.complete()
        yield()
        verify(exactly = 0) { pane.viewModel.closeTab(any()) }
        assertEquals(0, exits)
        pane.ownsPaneGlobals = true
        pane.changeTab("book", PdfTabAction.CLOSE)
        yield()
        verify(exactly = 1) { pane.viewModel.closeTab("book") }
        assertEquals(1, exits)
    }
}
