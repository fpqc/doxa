package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ui.SharedEpubSliderMarkerHeight
import io.github.fpqc.doxa.shared.ui.SharedReaderEpubBottomBarHeight
import org.junit.Assert.assertEquals
import org.junit.Test

class EpubReaderInsetsTest {
    @Test fun toolbarReservationMatchesFitAcrossWidths() {
        val empty = ControlLayout.recommended()
        val filled = empty.move(ReaderTool.SEARCH.control, Place.BOTTOM, 0, BarSpace(4, 7))
        for (layout in listOf(empty, filled)) for (width in 0..960 step 8) for (speech in listOf(true, false)) {
            val space = BarSpace.measured(width, speech)
            assertEquals(layout.fit(space)[Place.BOTTOM].isNotEmpty(), layout.hasBottomTools(space))
        }
    }

    @Test fun searchAndOverviewReserveEachRowOnce() {
        val bare = ReaderBottomInsets(0.dp, 16.dp, false)
        val tools = ReaderBottomInsets(0.dp, 16.dp, true)
        assertEquals(16.dp, bare.controls)
        assertEquals(bare.overview + SharedReaderEpubBottomBarHeight, tools.overview)
        assertEquals(0.dp, tools.search(0.dp, tools.markerInset(false)))
        assertEquals(64.dp, tools.search(64.dp, tools.markerInset(true)))
        assertEquals(64.dp - SharedEpubSliderMarkerHeight, tools.search(64.dp, tools.markerInset(false)))
    }
}
