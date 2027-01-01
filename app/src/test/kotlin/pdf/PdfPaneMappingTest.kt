package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.pdf.data.VirtualPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfPaneMappingTest {
    @Test fun callbacksUseCurrentLayoutAndRejectUnpublishedPages() {
        val pane = PdfViewerSurfaceState(CoroutineScope(Dispatchers.Unconfined))
        val toSource = pane::displayPageToPdfPage
        val toDisplay = pane::pdfPageToDisplayPage
        var layout = emptyList<VirtualPage>()
        pane.totalPages = PdfViewerMutableValue({ 2 }, { error("read only") })
        pane.virtualPages = PdfViewerMutableValue({ layout }, { layout = it })
        pane.totalDisplayPages = 2
        assertEquals(1, toSource(1))
        layout = listOf(VirtualPage.PdfPage(0), VirtualPage.BlankPage("note", 100, 200), VirtualPage.PdfPage(1))
        assertNull(toDisplay(1))
        pane.totalDisplayPages = 3
        assertEquals(2, toDisplay(1))
        assertEquals(1, toSource(2))
        assertNull(toDisplay(2))
    }
}
