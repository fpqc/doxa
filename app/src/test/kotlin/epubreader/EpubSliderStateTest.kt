package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.shared.ReaderLocator
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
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
    fun onlyPredictConsistentTravelAndResetOnRelease() {
        val slider = EpubSliderState()
        fun hint(page: Int) = slider.nextPreviewHint(page, 100)
        assertEquals(null, hint(20))
        assertEquals(null, hint(40))
        assertEquals(80, hint(60))
        assertEquals(null, hint(80))
        assertEquals(null, hint(65))
        assertEquals(35, hint(50))
        assertEquals(null, hint(50))
        assertEquals(null, hint(40))
        slider.finishScrub()
        assertEquals(null, hint(30))
        assertEquals(null, hint(20))
        assertEquals(0, hint(10))
        assertEquals(null, hint(0))
    }

    @Test
    fun onlyHeldOverviewMovesSuspendOffscreenWorkUntilRelease() {
        val slider = EpubSliderState()
        slider.beginPreview()
        assertFalse(slider.followingPreview)
        slider.beginPreview(moved = true)
        assertTrue(slider.followingPreview)
        slider.beginPreview(moved = false) // still holding at the same rounded spread
        assertTrue(slider.followingPreview)
        slider.finishScrub()
        assertFalse(slider.followingPreview)
        slider.beginPreview()
        assertFalse(slider.followingPreview)
    }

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

    @Test
    fun longForwardAndBackwardJumpsHoldTheChosenStepUntilSettled() {
        val slider = EpubSliderState()
        for (route in listOf(OverviewRoute(1474, 310), OverviewRoute(310, 1474))) {
            for (frame in 0..route.steps) {
                slider.syncPage(route.page(frame) + 1, route.target)
                assertEquals(route.target + 1f, slider.currentPage, 0f)
            }
            slider.syncPage(route.target + 1, null)
            assertEquals(route.target + 1f, slider.currentPage, 0f)
        }
    }

    @Test
    fun interruptedJumpFollowsNewTargetThenYieldsToDraggingAndCancellation() {
        val slider = EpubSliderState()
        slider.syncPage(17, 1400)
        slider.syncPage(18, 505)
        assertEquals(506f, slider.currentPage, 0f)
        slider.beginPreview()
        slider.syncPage(20, 508)
        slider.syncPage(21, null)
        assertEquals(506f, slider.currentPage, 0f)
        slider.finishScrub()
        slider.syncPage(22, null)
        assertEquals(22f, slider.currentPage, 0f)
    }

    @Test
    fun earlierAnimationCleanupCannotReleaseTheLatestThumbEvenOnRepeatTaps() = runTest {
        val target = PendingSpread()
        fun jump(page: Int) = launch(start = CoroutineStart.UNDISPATCHED) {
            target.during(page) { awaitCancellation() }
        }
        val first = jump(1755)
        val reverse = jump(428)
        val third = jump(1755)
        assertEquals(1755, target.spread)
        first.cancelAndJoin()
        reverse.cancelAndJoin()
        assertEquals(1755, target.spread)
        third.cancelAndJoin()
        assertEquals(null, target.spread)
    }

    @Test fun rapidRelativeTurnsAccumulateAndReverseBeforeTheCursorCommits() = runTest {
        val pending = PendingSpread()
        val requested = mutableListOf<Int>()
        fun edge(action: EpubPageTap) = launch(start = CoroutineStart.UNDISPATCHED) {
            pending.step(action, current = 2, count = 7) {
                requested += it
                awaitCancellation()
            }
        }
        val jobs = List(5) { edge(EpubPageTap.Next) } + List(4) { edge(EpubPageTap.Previous) }
        assertEquals(listOf(3, 4, 5, 6, 5, 4, 3, 2), requested)
        for (job in jobs.dropLast(1)) job.cancelAndJoin()
        assertEquals(2, pending.spread)
        jobs.last().cancelAndJoin()
        assertEquals(null, pending.spread)
        pending.step(EpubPageTap.Previous, current = 1, count = 7) { assertEquals(0, it) }
        assertEquals(null, pending.spread)
    }

    @Test fun leavingLayoutCancelsOnlyTheOldPendingJumpAndDropsItsStep() = runTest {
        val slider = EpubSliderState()
        slider.scrub(this, 5, { start }) { _, _ -> error("old layout") }
        advanceTimeBy(100)
        slider.leaveLayout()
        assertEquals(null, slider.scrubStep)
        assertFalse(slider.isScrubbing)
        val next = ReaderLocator(pageIndex = 24)
        var origin: ReaderLocator? = null
        slider.scrub(this, 17, { next }) { _, at -> origin = at }
        advanceUntilIdle()
        assertEquals(next, origin)
    }

    @Test fun onlyDistinctStepsWithinTheSameDragRedirectTheOverview() {
        val slider = EpubSliderState()
        assertFalse(slider.preview(5))
        assertFalse(slider.preview(5))
        assertTrue(slider.preview(6))
        assertTrue(slider.followingPreview)
        assertFalse(slider.preview(6))
        slider.leaveLayout()
        assertFalse(slider.followingPreview)
        assertFalse(slider.preview(1))
    }
}
