package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.ReaderPageInfoCornerClearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubReadoutTest {
    private fun readout(mode: PageInfoMode) = EpubReadout(
        mode, 32.dp, ReaderPageInfoCornerClearance(0.dp, 4.dp),
        mutableStateOf(false), mutableStateOf(SpreadDisplay.CHAPTER),
    )

    @Test fun hidingPaperKeepsItsTapTargetAndVerticalChoice() {
        val readout = readout(PageInfoMode.DEFAULT)
        readout.toggleVertical()
        readout.advance()
        readout.advance()
        assertTrue(readout.visible(false))
        assertEquals(24.dp, readout.captionCenter(false, false))
        readout.advance()
        assertEquals(0.dp, readout.captionCenter(false, false))
        assertTrue(readout.showingBookPages)
        assertEquals(4.dp, readout.end - readout.start)
    }

    @Test fun searchResultsAndPreviewTakePrecedenceOverHiddenFooter() {
        val readout = readout(PageInfoMode.HIDDEN)
        assertFalse(readout.visible(true))
        assertEquals(24.dp, readout.captionCenter(false, false))
        assertEquals(0.dp, readout.captionCenter(false, true))
        assertEquals(44.dp, readout.captionCenter(true, true))
    }

    @Test fun menuOnlyShowsOnOverviewPaperWithoutCopyingTheLabelToTheCaption() {
        val readout = readout(PageInfoMode.SYNC)
        assertFalse(readout.visible(false))
        assertTrue(readout.visible(true))
        assertEquals(0.dp, readout.captionCenter(false, false))
    }

    @Test fun verticalFallbackCannotUseAnOffsetFromAnotherChapter() {
        val visible = Locator(1, 2, 30)
        val previous = Locator(0, 3, 26)
        assertEquals(30, chapterOffset(1, visible, previous))
        assertEquals(26, chapterOffset(0, visible, previous))
        assertNull(chapterOffset(2, visible, previous))
    }
}
