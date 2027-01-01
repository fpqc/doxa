package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.getValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfDockMotionTest {
    @Test fun canceledGestureRestoresTheSettledSlotAndOffset() {
        val origin = Offset(300f, 320f)
        val dock = PdfDockMotion(DockLocation.FLOATING, origin)
        dock.begin(Offset(300f, 250f))
        dock.dragBy(Offset(0f, -240f), 700f, 800f, IntSize(240, 60))
        dock.cancelDrag()
        assertEquals(origin, dock.offset.value)
        assertEquals(DockLocation.FLOATING, dock.location.value)
        assertEquals(false, dock.dragging.value)
        assertEquals(null, dock.preview.value)
    }

    @Test fun resizeBelowBarSizeDoesNotInvertDropBounds() {
        val drop = PdfDockDrop(80f, 40f, 64f, 0f, 80f, 160f, 0f, 40f, 8f)
        assertEquals(Offset.Zero, drop.place(
            DockLocation.FLOATING, Offset(5f, 7f), IntSize(120, 64), null, false,
        ))
    }

    @Test fun redirectStartsAtTheVisiblePositionAndOnlyTheLastTargetWins() = runTest {
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(coroutineContext + clock)
        val dock = PdfDockMotion(DockLocation.LEFT, Offset.Zero)
        val offset by dock.offset
        val glide = dock.glide
        fun settle(target: Offset) {
            dock.settle(scope, DockLocation.LEFT, target)
            testScheduler.runCurrent()
        }
        fun frame(ms: Long) {
            clock.sendFrame(ms * 1_000_000)
            testScheduler.runCurrent()
        }

        settle(Offset(0f, 500f))
        frame(1)
        frame(151)
        val moving = offset + glide.value
        assertTrue(moving.y > 0f && moving.y < 500f)
        settle(Offset(0f, 100f))
        assertEquals(moving.y, (offset + glide.value).y, .01f)
        frame(170)
        frame(490)
        assertEquals(Offset(0f, 100f), offset)
        assertEquals(Offset.Zero, glide.value)
    }

    @Test fun interruptedDragClearsPreviewWithoutMovingAnotherPane() = runTest {
        val dock = PdfDockMotion(DockLocation.BOTTOM, Offset.Zero)
        val peer = PdfDockMotion(DockLocation.BOTTOM, Offset.Zero)
        dock.begin(Offset(400f, 500f))
        dock.dragBy(Offset(0f, -450f), 1000f, 1000f, IntSize(200, 60))
        assertEquals(DockLocation.TOP, dock.dropTarget())
        assertEquals(DockLocation.BOTTOM, dock.location.value)
        dock.settle(CoroutineScope(backgroundScope.coroutineContext + BroadcastFrameClock()), dock.location.value, Offset(0f, 920f))
        dock.begin(Offset(300f, 500f))
        assertEquals(null, dock.preview.value)
        assertEquals(DockLocation.FLOATING, dock.dropTarget())
        assertEquals(Offset.Zero, peer.offset.value)
        assertEquals(false, peer.dragging.value)
        testScheduler.runCurrent()
        assertEquals(Offset(300f, 500f), dock.offset.value)
    }

    @Test fun textBottomGuardAndRestoredFloatingSentinel() {
        val dock = PdfDockMotion(DockLocation.FLOATING, Offset.Zero)
        assertEquals(DockLocation.BOTTOM, dock.location.value)
        dock.begin(Offset(400f, 730f))
        dock.dragBy(Offset.Zero, 1000f, 1000f, IntSize(200, 60))
        assertEquals(DockLocation.BOTTOM, dock.dropTarget())
        assertEquals(DockLocation.FLOATING, dock.dropTarget(760f))
        assertEquals(DockLocation.BOTTOM, dock.dropTarget(720f))
    }

    @Test fun wheelDropSamplesTheLastMeasurementOfItsOwnNeighbor() {
        val neighbor = PdfDockMotion(DockLocation.TOP, Offset.Zero)
        val otherPane = PdfDockMotion(DockLocation.TOP, Offset.Zero)
        val drop = PdfDockDrop(500f, 960f, 64f, 880f, 80f, 160f, 20f, 944f, 8f)
        fun place(dock: PdfDockMotion) = drop.place(
            DockLocation.RIGHT, Offset(450f, 20f), IntSize(80, 160), dock.measuredRect, false,
        )

        neighbor.measuredRect = Rect(0f, 0f, 500f, 100f)
        assertEquals(Offset(420f, 108f), place(neighbor))
        assertEquals(Offset(420f, 20f), place(otherPane))
        neighbor.measuredRect = Rect(0f, 0f, 500f, 120f)
        assertEquals(Offset(420f, 128f), place(neighbor))
        assertEquals(Offset(420f, 20f), place(PdfDockMotion(neighbor.location.value, neighbor.offset.value)))
    }

    @Test fun wheelUsesCurrentPaneWidthAndAvoidsItsNeighbor() {
        fun place(width: Float) = PdfDockDrop(width, 960f, 64f, 880f, 80f, 160f, 20f, 944f, 8f)
            .place(DockLocation.RIGHT, Offset(450f, 20f), IntSize(80, 160),
                Rect(0f, 0f, width, 100f), false)
        assertEquals(Offset(920f, 108f), place(1000f))
        assertEquals(Offset(420f, 108f), place(500f))
    }
}
