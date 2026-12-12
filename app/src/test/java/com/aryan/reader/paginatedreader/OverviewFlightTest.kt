package com.aryan.reader.paginatedreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class OverviewFlightTest {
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
