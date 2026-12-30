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
        assertEquals("3–4", readoutRange(visible))
        assertEquals("3", readoutRange(visible, start = 0, count = 3))
        assertEquals("1", readoutRange(visible, start = 3, count = 2))
        assertEquals("5", readoutRange(spreads.visibleBookPages(2, 5, true)))
        assertEquals("2", readoutRange(spreads.visibleBookPages(1, 5, false)))
        assertEquals("", readoutRange(emptyList()))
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
