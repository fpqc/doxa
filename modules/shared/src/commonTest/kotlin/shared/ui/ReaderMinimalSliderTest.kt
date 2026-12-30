package io.github.fpqc.doxa.shared.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReaderMinimalSliderTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun slowMovesKeepOnlyLatestPreviewAndReleaseFlushesImmediately() = runTest {
        val seen = mutableListOf<Float>()
        val gesture = OverviewScrubPreview(this) { seen += it }
        gesture.move(0f, 0, 0f)
        gesture.move(1f, 50, 1f)
        gesture.move(2f, 100, 2f)
        advanceTimeBy(999)
        assertEquals(listOf(0f), seen)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(0f, 2f), seen)
        gesture.move(3f, 1050, 3f)
        gesture.finish()
        assertEquals(listOf(0f, 2f, 3f), seen)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun fastMovementSupersedesQueuedSlowPreview() = runTest {
        val seen = mutableListOf<Float>()
        val gesture = OverviewScrubPreview(this) { seen += it }
        gesture.move(0f, 0, 0f)
        gesture.move(1f, 100, 1f)
        gesture.move(4f, 200, 4f)
        advanceTimeBy(1200)
        gesture.finish()
        assertEquals(listOf(0f, 4f), seen)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun fastDragSamplesLatestWithoutStarvingAndFlushesOnRelease() = runTest {
        val seen = mutableListOf<Float>()
        val gesture = OverviewScrubPreview(this) { seen += it }
        gesture.move(0f, 0, 0f)
        gesture.move(5f, 10, 5f)
        repeat(7) {
            advanceTimeBy(10)
            gesture.move(6f + it, 20L + 10 * it, 6f + it)
        }
        assertEquals(listOf(0f, 5f), seen)
        advanceTimeBy(129)
        runCurrent()
        assertEquals(listOf(0f, 5f), seen)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(0f, 5f, 12f), seen)
        gesture.move(9f, 220, 9f)
        gesture.move(7f, 230, 7f)
        gesture.finish()
        advanceTimeBy(1200)
        assertEquals(listOf(0f, 5f, 12f, 7f), seen)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun reversingToDisplayedPageCancelsQueuedPreview() = runTest {
        val seen = mutableListOf<Float>()
        val gesture = OverviewScrubPreview(this) { seen += it }
        gesture.move(0f, 0, 0f)
        gesture.move(5f, 10, 5f)
        gesture.move(20f, 20, 20f)
        gesture.move(5f, 30, 5f)
        advanceTimeBy(100)
        gesture.finish()
        assertEquals(listOf(0f, 5f), seen)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun configuredIntervalAppliesToEveryRedirect() = runTest {
        for (interval in listOf(10, 20, 30, 60, 80, 100, 200, 300, 500)) {
            val seen = mutableListOf<Float>()
            val drag = OverviewScrubPreview(this, interval) { seen += it }
            drag.move(0f, 0, 0f)
            drag.move(10f, 10, 10f)
            drag.move(20f, 20, 20f)
            advanceTimeBy(interval.toLong())
            assertEquals(listOf(0f, 10f), seen)
            runCurrent()
            drag.move(5f, 30, 5f)
            advanceTimeBy(interval.toLong())
            runCurrent()
            drag.finish()
            assertEquals(listOf(0f, 10f, 20f, 5f), seen)
        }
    }

    @Test fun crowdedMarkersShareDisplacementWithoutChangingDestinations() {
        val fractions = listOf(0f, .01f, .5f, .51f, .99f, 1f)
        val pips = SliderPips(fractions, 100f, 5f)
        assertEquals(listOf(0f, 5f, 48f, 53f, 95f, 100f), pips.centers)
        fractions.forEach { assertEquals(it, pips.fractionAt(pips.centerFor(it), 15f)) }
        assertEquals(.51f, pips.fractionAt(68f, 15f))
        assertEquals(.69f, pips.fractionAt(69f, 15f))
        assertEquals(.5f, pips.fractionAt(50.5f, 15f))
    }

    @Test fun edgeClampedGroupUsesItsNewCentersWhenAnotherMarkJoins() {
        // The first pair clamps to [0,48]. Including the third anchor at 90
        // keeps all three together at the left edge.
        assertEquals(listOf(0f, 48f, 96f), spacedSliderCenters(listOf(0f, .05f, .45f), 200f, 48f))
        assertEquals(listOf(0f, 48f, 100f), spacedSliderCenters(listOf(0f, .05f, .5f), 200f, 48f))
    }

    @Test fun clusteredRibbonsDoNotMoveDistantBookmarks() {
        // 3px per dp, two ribbons near the left edge and a distant third.
        val markers = spacedMarkerCenters(listOf(0f, .02f, .484f), 742, listOf(48, 48, 48))
        assertEquals(listOf(0f, 48f, 359f), markers)
        assertEquals(listOf(10f, 30f), spacedMarkerCenters(listOf(.1f, .3f), 100, listOf(16, 16)))
    }

    @Test fun previewUsesItsOwnWidthAndOnlyDisplacesCollidingRibbons() {
        assertEquals(listOf(40f, 60f, 90f),
            spacedMarkerCenters(listOf(.49f, .51f, .9f), 100, listOf(16, 24, 16)))
        val pins = linkedSetOf(20, 5, 80)
        assertEquals(listOf(5, 20, 80), visibleMarkerSteps(pins, null, 32, 16, 24))
        assertEquals(listOf(5, 20, 80), visibleMarkerSteps(pins, 20, 40, 16, 24))
        assertEquals(listOf(20, 30), visibleMarkerSteps(pins, 30, 32, 16, 24))
        assertEquals(listOf(30), visibleMarkerSteps(pins, 30, 0, 16, 24))
    }

    @Test fun uniformSpacingClampsToTrack() {
        assertEquals(listOf(26f, 74f), spacedSliderCenters(listOf(.49f, .51f), 100f, 48f))
        assertEquals(listOf(0f, 15f, 30f), spacedSliderCenters(listOf(0f, .1f, 1f), 30f, 48f))
        assertEquals(listOf(0f), spacedSliderCenters(listOf(1f), 0f, 48f))
    }

    @Test
    fun markerFractionMapsValueIntoRange() {
        assertEquals(
            0.5f,
            readerMinimalSliderMarkerFraction(
                markerValue = 5f,
                valueRange = 0f..10f
            )
        )
    }

    @Test
    fun markerFractionClampsOutsideRange() {
        assertEquals(
            0f,
            readerMinimalSliderMarkerFraction(
                markerValue = -4f,
                valueRange = 1f..9f
            )
        )
        assertEquals(
            1f,
            readerMinimalSliderMarkerFraction(
                markerValue = 12f,
                valueRange = 1f..9f
            )
        )
    }

    @Test
    fun markerFractionIsAbsentForMissingOrEmptyRange() {
        assertNull(readerMinimalSliderMarkerFraction(null, 0f..10f))
        assertNull(readerMinimalSliderMarkerFraction(4f, 5f..5f))
    }
}
