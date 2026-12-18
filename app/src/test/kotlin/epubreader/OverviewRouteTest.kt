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
}
