package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.mutableStateOf
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import io.github.fpqc.doxa.shared.pdf.PdfNavigationReason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfPageScrubTest {
    private class Pane(val coroutineScope: CoroutineScope) {
        val jumps = mutableListOf<Pair<Int, PdfNavigationReason>>()
        private val pdfSliderMaxPage = 9
        private fun navigateToPdfPage(page: Int, reason: PdfNavigationReason) {
            jumps.add(page to reason)
        }

        var sliderCurrentPage = 0f
        var isFastScrubbing = false
        val scrubDebounceJob = mutableStateOf<Job?>(null)

        fun jumpPdfSliderToPage(pageIndex: Int) {
            val targetPage = pageIndex.coerceIn(0, pdfSliderMaxPage)
            scrubDebounceJob.value?.cancel()
            sliderCurrentPage = targetPage.toFloat()
            isFastScrubbing = false
            navigateToPdfPage(targetPage, PdfNavigationReason.PAGE_SLIDER)
        }

        fun scrubPdfSliderToPage(newValue: Float) {
            sliderCurrentPage = newValue.coerceIn(0f, pdfSliderMaxPage.toFloat())
            isFastScrubbing = true
            scrubDebounceJob.value?.cancel()
            scrubDebounceJob.value = coroutineScope.launch {
                delay(200)
                if (isActive) {
                    val targetPage = newValue.roundToInt().coerceIn(0, pdfSliderMaxPage)
                    navigateToPdfPage(targetPage, PdfNavigationReason.PAGE_SLIDER)
                    sliderCurrentPage = targetPage.toFloat()
                    isFastScrubbing = false
                }
            }
        }
    }

    @Test fun previewMovesImmediatelyAndOnlyTheLastTargetCommitsAfter200ms() = runTest {
        val pane = Pane(this)
        pane.scrubPdfSliderToPage(15f)
        assertEquals(9f, pane.sliderCurrentPage)
        testScheduler.advanceTimeBy(150)
        pane.scrubPdfSliderToPage(3.5f)
        testScheduler.advanceTimeBy(199)
        testScheduler.runCurrent()
        assertEquals(3.5f, pane.sliderCurrentPage)
        assertEquals(true, pane.isFastScrubbing)
        assertEquals(0, pane.jumps.size)
        testScheduler.advanceTimeBy(1)
        testScheduler.runCurrent()
        assertEquals(listOf(4 to PdfNavigationReason.PAGE_SLIDER), pane.jumps)
        assertEquals(4f, pane.sliderCurrentPage)
        assertEquals(false, pane.isFastScrubbing)
    }

    @Test fun directJumpCancelsScrubInOnlyItsOwnPane() = runTest {
        val pane = Pane(this)
        val peer = Pane(this)
        pane.scrubPdfSliderToPage(4f)
        peer.scrubPdfSliderToPage(-1f)
        testScheduler.runCurrent()
        pane.jumpPdfSliderToPage(12)
        assertEquals(false, pane.isFastScrubbing)
        assertEquals(9f, pane.sliderCurrentPage)
        assertEquals(listOf(9 to PdfNavigationReason.PAGE_SLIDER), pane.jumps)
        testScheduler.advanceUntilIdle()
        assertEquals(1, pane.jumps.size)
        assertEquals(listOf(0 to PdfNavigationReason.PAGE_SLIDER), peer.jumps)
    }
}
