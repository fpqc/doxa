package io.github.fpqc.doxa.pdf

import android.graphics.Rect
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdfPageInputStateTest {
    private fun selectedPage() = PdfPageWordSelection().apply {
        val bounds = Rect(3, 7, 15, 20)
        val range = 4 to 8
        selectionCharRange.value = range
        selectedWordScreenRects = listOf(bounds)
        customMenuState = CustomPdfMenuState("text", bounds, range)
        startHandleContentPosition.value = Offset(3f, 20f)
        endHandleContentPosition.value = Offset(15f, 20f)
    }

    @Test
    fun dismissAfterPageReplacementClearsOnlyTheRegisteredSelection() {
        val dismissal = PdfSelectionDismissal()
        val outgoing = selectedPage()
        val incoming = selectedPage()
        val clearOutgoing = outgoing::clear
        dismissal.register(clearOutgoing)
        dismissal.register(incoming::clear)
        dismissal.unregister(clearOutgoing)

        assertTrue(dismissal.dismiss())
        assertFalse(dismissal.dismiss())
        assertNull(incoming.customMenuState)
        assertNull(incoming.selectionCharRange.value)
        assertTrue(incoming.selectedWordScreenRects.isEmpty())
        assertNull(incoming.startHandleContentPosition.value)
        assertNull(incoming.endHandleContentPosition.value)
        assertEquals("text", outgoing.customMenuState?.selectedText)
        assertEquals(4 to 8, outgoing.selectionCharRange.value)
        assertEquals(1, outgoing.selectedWordScreenRects.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun unmeasuredPageDropsStaleGeometryWithoutLosingSelectedText() = runTest {
        val document = object : ReaderDocument {
            override suspend fun getPageCount() = 1
            override suspend fun getTableOfContents() = emptyList<Nothing>()
            override suspend fun openPage(pageIndex: Int): ReaderPage = throw AssertionError("No bitmap space yet")
            override fun close() = Unit
        }
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            for ((width, height) in listOf(0 to 800, 600 to 0)) {
                val page = selectedPage()
                page.updateSelectionVisuals(document, 0, page.selectionCharRange.value, width, height, 0)

                assertTrue(page.selectedWordScreenRects.isEmpty())
                assertNull(page.startHandleContentPosition.value)
                assertNull(page.endHandleContentPosition.value)
                assertEquals(4 to 8, page.selectionCharRange.value)
                assertEquals("text", page.customMenuState?.selectedText)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}
