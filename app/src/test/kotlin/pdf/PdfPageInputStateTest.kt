package io.github.fpqc.doxa.pdf

import android.graphics.Rect
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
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
        setGeometry(listOf(bounds))
        customMenuState = CustomPdfMenuState("text", bounds, range)
    }

    @Test
    fun laterDragOwnsSameRangeAndClearingCancelsOutstandingUpdates() {
        val words = selectedPage()
        val range = checkNotNull(words.selectionCharRange.value)
        val first = words.beginDrag(Handle.END)
        val second = words.beginDrag(Handle.START)
        val stale = PdfDragSelectionUpdate(Handle.END, 5 to 10, listOf(Rect(20, 8, 38, 24)))
        words.applyDrag(first, range, stale)
        words.finishDrag(first, PdfDragMenu(range, "stale"))
        assertEquals(range, words.selectionCharRange.value)
        assertEquals(Handle.START, words.activeDraggingHandle)
        assertNull(words.customMenuState)
        words.clear()
        words.applyDrag(second, range, stale)
        words.finishDrag(second, PdfDragMenu(range, "obsolete"))
        assertNull(words.selectionCharRange.value)
        assertNull(words.activeDraggingHandle)
        assertNull(words.customMenuState)
    }

    @Test
    fun cancelledDragLeavesSelectionAvailableWithoutAMagnifierOrMenu() {
        val words = selectedPage()
        val request = words.beginDrag(Handle.END)
        words.finishDrag(request, null)
        words.finishDrag(request, PdfDragMenu(checkNotNull(words.selectionCharRange.value), "late"))
        assertEquals(4 to 8, words.selectionCharRange.value)
        assertNull(words.activeDraggingHandle)
        assertNull(words.customMenuState)
    }

    @Test
    fun oldFlingCompletionCannotDropItsSuccessor() = runTest {
        val motion = PdfPageMotion(mutableStateOf(null))
        val first = launch { awaitCancellation() }
        motion.trackFling(first)
        motion.cancelFling()
        val next = launch { awaitCancellation() }
        motion.trackFling(next)
        first.join()
        assertTrue(motion.paginationPanFlingJob === next)
        next.cancelAndJoin()
        assertNull(motion.paginationPanFlingJob)
        motion.trackFling(next)
        assertNull(motion.paginationPanFlingJob)
    }

    @Test
    fun pinchPreservesPivotAndClampsWhenReturningToBaseScale() {
        val camera = PdfPageCamera(1f to Offset.Zero)
        val raster = PdfPageRaster("pinch").apply {
            actualBitmapWidthPx = 400
            actualBitmapHeightPx = 300
        }
        val viewport = androidx.compose.ui.unit.IntSize(400, 300)
        camera.pinch(raster, viewport, Offset(210f, 130f), 2f, Offset(2f, 1f))
        assertEquals(Offset(-8f, 21f), camera.offset)
        camera.pinch(raster, viewport, Offset.Zero, .25f, Offset(200f, 100f))
        assertEquals(1f, camera.scale)
        assertEquals(Offset.Zero, camera.offset)
    }

    @Test
    fun holdDoesNotClaimMotionAndOnlyEligibleContactsTurn() {
        val horizontal = Offset(20f, 0f)
        assertEquals(PdfPanMode.Pending, pdfPanMode(1, true, false, 1f, Offset.Zero, 8f))
        assertEquals(PdfPanMode.Pending, pdfPanMode(3, false, false, 1f, horizontal, 8f))
        assertEquals(PdfPanMode.Pending, pdfPanMode(2, false, false, 1f, horizontal, 8f))
        assertEquals(PdfPanMode.Turn, pdfPanMode(2, false, true, 1f, horizontal, 8f))
        assertEquals(PdfPanMode.Pan, pdfPanMode(2, true, true, 1f, horizontal, 8f))
        assertEquals(PdfPanMode.Pinch, pdfPanMode(2, true, true, 1.2f, horizontal, 8f))
    }

    @Test
    fun invalidOrAbortedPressLeavesNoLiveHandle() {
        for (result in listOf(
            null,
            PdfLongPressSelection(1 to 4, emptyList(), "abc"),
            PdfLongPressSelection(1 to 4, listOf(Rect(8, 9, 15, 18)), " "),
        )) {
            val words = selectedPage()
            val request = words.beginLongPress()
            assertNull(words.startHandleContentPosition.value)
            assertNull(words.endHandleContentPosition.value)
            words.finishLongPress(request, result)
            assertTrue(words.selectedWordScreenRects.isEmpty())
            assertNull(words.selectionCharRange.value)
            assertNull(words.customMenuState)
            assertNull(words.magnifierTarget(Handle.END))
        }
    }

    @Test
    fun currentPressOwnsBothHandlesAndMenuAcrossLines() {
        val words = selectedPage()
        val old = words.beginLongPress()
        val active = words.beginLongPress()
        val lines = listOf(Rect(17, 5, 49, 15), Rect(6, 18, 22, 24))
        val result = PdfLongPressSelection(3 to 8, lines, "lines")
        words.finishLongPress(old, result)
        assertNull(words.selectionCharRange.value)
        words.finishLongPress(active, result)
        assertEquals(Offset(17f, 15f), words.startHandleContentPosition.value)
        assertEquals(Offset(22f, 24f), words.endHandleContentPosition.value)
        assertEquals(Offset(17f, 10f), words.magnifierTarget(Handle.START))
        assertEquals(Offset(22f, 21f), words.magnifierTarget(Handle.END))
        assertEquals(Rect(6, 5, 49, 24), words.customMenuState?.anchorRect)
        assertEquals(Rect(17, 5, 49, 15), lines.first())
    }

    @Test
    fun delayedMenuCannotReplaceReselectedRangeOrSurviveDismissal() {
        val words = selectedPage()
        val initial = checkNotNull(words.selectionCharRange.value)
        words.clear()
        words.showMenu(initial, "late")
        assertNull(words.customMenuState)
        val result = PdfLongPressSelection(4 to 8, listOf(Rect(6, 8, 16, 24)), "new")
        words.finishLongPress(words.beginLongPress(), result)
        words.showMenu(initial, "stale")
        assertEquals("new", words.customMenuState?.selectedText)
        val pending = words.beginLongPress()
        words.clear()
        words.finishLongPress(pending, result)
        assertNull(words.selectionCharRange.value)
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

    @Test
    fun delayedTapUsesCurrentHostCallbacksOnTheSameRaster() = runTest {
        val raster = PdfPageRaster("a:PDF_0")
        val words = PdfPageWordSelection()
        val host = mutableStateOf("old")
        val events = mutableListOf<String>()
        lateinit var dispatch: (PdfTapHit, Offset) -> Unit
        mount({
            val current = host.value
            dispatch = rememberPdfTapDispatch(
                raster, words, { events += "$current page $it" }, { events += "$current url $it" },
                { events += "$current note $it" }, { events += "$current background" }
            )
        }) { frame ->
            val pending = dispatch
            host.value = "new"
            frame()
            pending(PdfTapHit.Destination(4), Offset.Zero)
            pending(PdfTapHit.Url("a"), Offset.Zero)
            pending(PdfTapHit.Note("b"), Offset.Zero)
            pending(PdfTapHit.Background, Offset.Zero)
            pending(PdfTapHit.Consumed, Offset.Zero)
            assertEquals(listOf("new page 4", "new url a", "new note b", "new background"), events)
            raster.isLoadingPage = false
            pending(PdfTapHit.Refresh, Offset.Zero)
            assertTrue(raster.isLoadingPage)
        }
    }

    @Test
    fun replacementCancelsPendingInputButBitmapResizeDoesNot() = runTest {
        val page = mutableStateOf(PdfPageRaster("a:PDF_0"))
        lateinit var scope: CoroutineScope
        lateinit var last: kotlinx.coroutines.Job
        mount({
            scope = page.value.rememberInputScope()
        }) { frame ->
            val original = scope.launch { awaitCancellation() }
            page.value.actualBitmapWidthPx = 800
            frame()
            assertTrue(original.isActive)

            page.value = PdfPageRaster("b:PDF_0")
            frame()
            assertTrue(original.isCancelled)
            last = scope.launch { awaitCancellation() }
            assertTrue(last.isActive)
        }
        assertTrue(last.isCancelled)
    }

    @Test
    fun pausedSpeechReevaluatesOnlyOnCrossingZoomThreshold() = runTest {
        val document = object : ReaderDocument {
            override suspend fun getPageCount() = 1
            override suspend fun getTableOfContents() = emptyList<Nothing>()
            override suspend fun openPage(pageIndex: Int): ReaderPage = throw AssertionError("No speech")
            override fun close() = Unit
        }
        val page = PdfPageRaster("a:PDF_0")
        val camera = PdfPageCamera(1f to Offset.Zero)
        val sentinel = listOf(Rect(2, 7, 9, 12))
        mount({
            PdfPageSpeechEffect(0, null, null, null, false, null, document, camera, true, 0, page)
        }) { frame ->
            // Seed stale geometry so a restarted no-speech effect is observable without native I/O.
            page.highlightedTextScreenRects = sentinel
            camera.scale = 1.01f
            frame()
            assertTrue(page.highlightedTextScreenRects.isEmpty())
            page.highlightedTextScreenRects = sentinel
            camera.scale = 2f
            frame()
            assertEquals(sentinel, page.highlightedTextScreenRects)
            camera.scale = 1f
            frame()
            assertTrue(page.highlightedTextScreenRects.isEmpty())
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun TestScope.mount(content: @Composable () -> Unit, check: (() -> Unit) -> Unit) {
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val composition = Composition(object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) {}
            override fun insertBottomUp(index: Int, instance: Unit) {}
            override fun move(from: Int, to: Int, count: Int) {}
            override fun remove(index: Int, count: Int) {}
            override fun onClear() {}
        }, recomposer)
        val running = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        try {
            composition.setContent(content)
            runCurrent()
            var time = 0L
            check {
                Snapshot.sendApplyNotifications()
                runCurrent()
                time += 16_000_000
                clock.sendFrame(time)
                runCurrent()
            }
        } finally {
            composition.dispose()
            recomposer.cancel()
            running.cancelAndJoin()
        }
    }
}
