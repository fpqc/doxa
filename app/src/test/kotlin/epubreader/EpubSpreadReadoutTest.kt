package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.paginatedreader.ReadingSpreads
import io.github.fpqc.doxa.paginatedreader.SpreadReadout
import org.junit.Assert.assertEquals
import org.junit.Test

class EpubSpreadReadoutTest {
    @Test fun labelsFollowLogicalPagesAndStopAtChapterBoundaries() {
        val spreads = ReadingSpreads()
        val visible = spreads.visibleBookPages(1, 5, true)
        assertEquals(1, remainingPages(visible.first(), null, start = 0, count = 3))
        assertEquals(6, remainingPages(54, 30..59, start = 0, count = 420))
        assertEquals(1, remainingPages(59, 30..59, start = 0, count = 420))
        assertEquals(60, remainingPages(60, 30..59, start = 60, count = 60))
        assertEquals(null, remainingPages(60, null, start = 0, count = 60))
    }

    @Test fun hiddenReadoutCyclesBackToChapter() {
        val chapter = SpreadDisplay.CHAPTER
        assertEquals(SpreadDisplay.BOOK, chapter.next())
        assertEquals(SpreadDisplay.HIDDEN, chapter.next().next())
        assertEquals(chapter, chapter.next().next().next())
    }

    @Test fun permanentReadoutReservesExactlyOneBandAndChromeOnlyNeverRepaginates() {
        val page = Constraints.fixed(1008, 2244)
        val density = Density(2.625f)
        for (top in listOf(false, true)) {
            assertEquals(Constraints.fixed(1008, 2160), SpreadReadout(32.dp, top).bodyConstraints(page, density))
            assertEquals(page, SpreadReadout(0.dp, top).bodyConstraints(page, density))
        }
    }
}
