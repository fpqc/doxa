package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.unit.dp
import io.github.fpqc.composecontent.StripProjection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpubOverviewGeometryTest {
    @Test fun zoomMovesTextAndPaperTogetherFromTheFirstFrame() {
        for (inset in listOf(0, 100)) {
            for (step in 0..10) {
                val progress = step / 10f
                val top = overviewPaperTop(inset, 180, progress)
                val scale = 1f - .3f * progress
                val bodyTop = top + scale * inset
                assertEquals((180f + .7f * inset) * progress, bodyTop, .51f)
                assertEquals(2200f + (180f + .7f * (2200f + inset) - 2200f) * progress,
                    bodyTop + 2200f * scale, .51f)
            }
        }
    }

    @Test fun cardRoundingFollowsZoomAndPreservesSquareReadingCorners() {
        assertEquals(0.dp, overviewCornerRadius(0f))
        assertEquals(4.5.dp, overviewCornerRadius(.5f))
        val screenPixels = overviewCornerRadius(1f).value * 2.25f * (706f / 1008)
        assertEquals(14f, screenPixels, .5f)
    }

    @Test fun gapMatchesPhoneReferenceAndStopsGrowingOnWideScreens() {
        assertEquals(24.dp, overviewPreviewGap(448.dp))
        assertEquals(24.dp, overviewPreviewGap(960.dp))
        assertEquals(12.dp, overviewPreviewGap(224.dp))
    }

    @Test fun residentHitRegionsLeaveDeadSpaceBetweenVisibleNeighbours() {
        for (width in listOf(224, 448, 960)) {
            val gap = overviewPreviewGap(width.dp).value
            val strip = StripProjection(width, 800, .70f, gap)
            for (side in listOf(-1, 1)) {
                val edge = width * (.5f + side * .35f)
                assertEquals(0, strip.hit(edge - side, 400f, 0f))
                assertNull(strip.hit(edge + side * gap / 2, 400f, 0f))
                assertEquals(side, strip.hit(edge + side * (gap + 1), 400f, 0f))
            }
        }
    }
}
