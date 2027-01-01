package io.github.fpqc.doxa.pdf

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

        val owner = PdfPageScrub()
        val sliderCurrentPage get() = owner.page
        val isFastScrubbing get() = owner.previewing
        fun jumpPdfSliderToPage(page: Int) = owner.jump(page, pdfSliderMaxPage, ::navigateToPdfPage)
        fun scrubPdfSliderToPage(page: Float) =
            owner.scrub(page, pdfSliderMaxPage, coroutineScope, ::navigateToPdfPage)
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

    @Test fun documentReplacementAtDeadlineExpiresOldNavigationAndAcceptsNextScrub() = runTest {
        val pane = Pane(this)
        pane.scrubPdfSliderToPage(5f)
        testScheduler.advanceTimeBy(200)
        pane.owner.cancel()
        assertEquals(false, pane.isFastScrubbing)
        pane.scrubPdfSliderToPage(2f)
        testScheduler.runCurrent()
        assertEquals(true, pane.isFastScrubbing)
        assertEquals(0, pane.jumps.size)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(2 to PdfNavigationReason.PAGE_SLIDER), pane.jumps)
    }
}
