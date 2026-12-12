package com.aryan.reader.paginatedreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class OverviewFlightTest {
    @Test fun matchedSwipesCoverComparablePhysicalDistancesAcrossPageSizes() {
        // Pixel 8 Pro: 750 px / 56 ms, with a 739.5 px reference unit at 360 dpi.
        val reference = 739.5
        val speed = 750.0 / .056 / reference
        val coastPx = mutableListOf<Double>()
        for ((stride, observed) in listOf(755.0 to 11, 934.0 to 9)) {
            val release = 50 + 750.0 / stride
            val flight = OverviewFlight(release, speed, 100, referenceStridesPerPage = stride / reference)
            // Input injection and the release frame can change the rounded landing by one.
            assertEquals(observed.toDouble(), flight.target - 50, 1.0)
            coastPx += (flight.position(.25) - release) * stride
        }
        assertTrue(coastPx.max() - coastPx.min() < 120.0)
    }

    @Test fun hardFlingsGlideContinuouslyIntoTheLandingPage() {
        for (page in listOf(1, 50, 99)) {
            for (offset in 0..20) {
                val release = page + offset / 20.0
                for (quarterSpeed in 48..112) {
                    for (direction in listOf(-1, 1)) {
                        val speed = direction * quarterSpeed / 4.0
                        val flight = OverviewFlight(release, speed, 100)
                        var previous = flight.position(flight.duration - .12)
                        var previousStep = .035
                        for (frame in 1..8) {
                            val current = flight.position(flight.duration - .12 + frame / 60.0)
                            val step = (current - previous) * direction
                            assertTrue("release=$release speed=$speed frame=$frame step=$step",
                                step in -1e-9..(previousStep + 1e-9))
                            previous = current
                            previousStep = step
                        }
                        assertEquals(flight.target, previous, 1e-9)
                        assertEquals(flight.target, flight.position(flight.duration - 1e-8), 1e-6)
                    }
                }
            }
        }
    }

    @Test fun followsRecordedPixelTracesInBothDirections() {
        val traces = checkNotNull(javaClass.getResourceAsStream("/overview-fling-pixel.csv"))
        traces.bufferedReader().useLines { lines ->
            lines.drop(1).forEach { row ->
                val (name, speed, release, seconds, observed) = row.split(',')
                val flight = OverviewFlight(50 + release.toDouble(), speed.toDouble(), 100)
                val tolerance = if (name.startsWith("max_")) .18 else .07
                assertEquals(row, observed.toDouble(), flight.position(seconds.toDouble()) - 50, tolerance)
            }
        }
    }

    @Test fun runsIntoBookBoundaryAtCoastingSpeed() {
        val clipped = OverviewFlight(98.95, 7.3, 99)
        val interior = OverviewFlight(98.95, 7.3, 199)
        assertEquals(interior.position(.004), clipped.position(.004), .00001)
        assertEquals(99.0, clipped.position(.03), .00001)
        assertEquals(99.0, clipped.target, .00001)
    }

    @Test fun equalReleaseSpeedsHaveDifferentCoastTimesAfterShortAndLongDrags() {
        for ((release, measuredSeconds) in listOf(.27 to .46, .945 to .11)) {
            val flight = OverviewFlight(release, 2.028, 100)
            val firstStillFrame = (0..1000).first { ms ->
                abs(flight.position(ms / 1000.0) - flight.target) <= .005
            }
            assertEquals(measuredSeconds, firstStillFrame / 1000.0, .025)
            assertEquals(1.0, flight.target, .00001)
        }
    }

    @Test fun maximumRecordedFlingPassesEightPagesAndSettlesInBothDirections() {
        for (sign in listOf(-1, 1)) {
            val flight = OverviewFlight(50 + sign * 1.14, sign * 19.915, 100)
            assertTrue((flight.position(1.0) - 50) * sign > 11)
            assertEquals(50.0 + sign * 13, flight.position(2.0), .00001)
        }
    }

    @Test fun tapDuringCoastReturnsToTheCaughtPage() {
        val flight = OverviewFlight(.98, 7.302, 100)
        val caught = OverviewTapStop(flight, .20, 2.17, 100)
        // Forward stop trial, measured from the tap at about 200 ms after release.
        for ((seconds, page) in listOf(.10 to 2.50, .30 to 2.86, .40 to 2.51, .60 to 2.11, .85 to 2.0)) {
            assertEquals(page, caught.position(seconds), .07)
        }
        assertEquals(2.0, caught.target, .00001)
    }
}
