package io.github.fpqc.doxa.epubreader

import org.junit.Assert.assertEquals
import org.junit.Test

class OverviewRouteTest {
    @Test fun timingFollowsVisibleTravelInBothDirections() {
        for ((distance, millis) in listOf(0 to 0, 1 to 590, 2 to 792, 4 to 1062, 15 to 1860, 416 to 1860)) {
            assertEquals(millis, OverviewRoute(0, distance).durationMillis())
            assertEquals(millis, OverviewRoute(distance, 0).durationMillis())
        }
    }

    @Test fun keepsExactlyEightAtEachEnd() {
        for (end in listOf(1, 2, 15, 16, 17, 18, 417, 1000000)) {
            val pages = if (end <= 16) (1..end).toList() else (1..8).toList() + (end - 7..end).toList()
            for (expected in listOf(pages, pages.reversed())) {
                val route = OverviewRoute(expected.first(), expected.last())
                assertEquals(expected, (0..route.steps).map(route::page))
                for ((i, page) in expected.withIndex()) {
                    assertEquals(page, route.visiblePage(page, page))
                    if (i > 0) assertEquals(expected[i-1], route.visiblePage(page - route.direction, page))
                    if (i < route.steps) assertEquals(expected[i+1], route.visiblePage(page + route.direction, page))
                }
            }
        }
    }

    @Test fun fractionalTravelKeepsTheCorrectNeighbourAcrossTheJoin() {
        for (route in listOf(OverviewRoute(4, 1580), OverviewRoute(1580, 4))) {
            val sign = route.direction
            for (tick in 0..1500) {
                val progress = tick / 100f
                route.frame(progress) { page, offset ->
                    val i = progress.toInt()
                    val before = route.page(i)
                    val after = route.page(minOf(i + 1, route.steps))
                    assertEquals(true, page == before || page == after)
                    assertEquals(progress, (if (page == before) i else i + 1) + sign * offset, .0001f)
                    if (before != after) {
                        val slot = if (page == before) page + sign else page - sign
                        assertEquals(if (page == before) after else before, route.visiblePage(slot, page))
                    }
                }
            }
        }
    }

    @Test fun reversalStartsAtTheSameFractionAndSettlesExactly() {
        val first = OverviewRoute(24, 1500)
        for (progress in listOf(.2f, 5.9f, 7.25f, 7.75f, 14.8f)) {
            first.frame(progress) { page, fraction ->
                val reverse = OverviewRoute(page, 0)
                reverse.frame(fraction * reverse.direction) { start, offset ->
                    assertEquals(page, start)
                    assertEquals(fraction, offset, 0f)
                }
                reverse.frame(reverse.steps.toFloat()) { end, offset ->
                    assertEquals(0, end)
                    assertEquals(0f, offset, 0f)
                }
            }
        }
    }
}
