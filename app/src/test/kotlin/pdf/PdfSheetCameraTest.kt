package io.github.fpqc.doxa.pdf

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfSheetCameraTest {
    @Test fun spreadCameraReadsPanAndZoomOnlyWhenTilesAsk() {
        val pane = PdfViewerSurfaceState(CoroutineScope(Dispatchers.Unconfined))
        var scale = 1f
        var offset = Offset.Zero
        var reads = 0
        pane.currentActiveScale = PdfViewerMutableValue({ reads++; scale }, { scale = it })
        pane.currentActiveOffset = PdfViewerMutableValue({ reads++; offset }, { offset = it })
        val camera = pane.spreadCamera(518f, 1000f, 600f)
        assertEquals(0, reads)
        scale = 2f
        offset = Offset(-12f, 60f)
        val frame = camera()
        assertEquals(2, reads)
        assertEquals(scale, frame.scale, 0f)
        assertEquals(offset, frame.offset)
        assertEquals(518f, frame.pageLeftInRow, 0f)
        scale = 1.5f
        assertEquals(scale, camera().scale, 0f)
    }
}
