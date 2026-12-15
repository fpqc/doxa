package com.aryan.reader.epubreader

import com.aryan.reader.shared.ReaderLocator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EpubSliderStateTest {
    private val start = ReaderLocator(pageIndex = 3)

    @Test
    fun replacementKeepsFirstOriginAndOnlyLastTargetCommits() = runTest {
        val slider = EpubSliderState()
        val events = mutableListOf<Pair<Int, ReaderLocator?>>()
        slider.scrub(this, 4, { start }) { page, origin -> events.add(page to origin) }
        advanceTimeBy(150)
        slider.scrub(this, 9, { error("recaptured") }) { page, origin -> events.add(page to origin) }
        advanceTimeBy(199)
        assertTrue(events.isEmpty())
        assertTrue(slider.isScrubbing)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(9 to start), events)
        assertFalse(slider.isScrubbing)
    }

    @Test
    fun finishingTheGestureDoesNotCancelThePendingDestination() = runTest {
        val slider = EpubSliderState()
        var recorded: ReaderLocator? = null
        slider.scrub(this, 4, { null }) { _, _ -> error("obsolete") }
        slider.scrub(this, 5, { start }) { _, origin -> recorded = origin }
        slider.finishScrub()
        assertFalse(slider.isScrubbing)
        advanceUntilIdle()
        assertEquals(start, recorded)
    }

    @Test
    fun explicitJumpInvalidatesTheDelayWithoutLosingTheNextOrigin() = runTest {
        val slider = EpubSliderState()
        slider.scrub(this, 4, { start }) { _, _ -> error("obsolete") }
        advanceTimeBy(100)
        slider.cancelPendingJump()
        val next = ReaderLocator(pageIndex = 12)
        var recorded: ReaderLocator? = null
        slider.scrub(this, 13, { next }) { _, origin -> recorded = origin }
        runCurrent()
        slider.scrub(this, 14, { error("recaptured") }) { _, origin -> recorded = origin }
        advanceUntilIdle()
        assertEquals(next, recorded)
    }

    @Test
    fun overviewKeepsCommittedStepAndReaderDisposalCancelsPendingWork() = runTest {
        val slider = EpubSliderState()
        slider.currentPage = 3f
        slider.beginPreview()
        assertTrue(slider.isScrubbing)
        assertEquals(3f, slider.currentPage, 0f)
        slider.finishScrub()
        slider.scrub(backgroundScope, 6, { start }) { _, _ -> error("disposed") }
        runCurrent()
        backgroundScope.cancel()
        advanceTimeBy(500)
        assertEquals(3f, slider.currentPage, 0f)
    }
}
