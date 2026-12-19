package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.PageInfoMode
import io.github.fpqc.doxa.shared.ui.SharedReaderEpubTopBarHeight
import io.github.fpqc.doxa.shared.ui.SharedReaderTabStripHeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubReaderVisualOptionsStateTest {
    @Test fun topLabelClearsOnlyVisibleToolbarRows() {
        assertEquals(SharedReaderEpubTopBarHeight + SharedReaderTabStripHeight,
            epubPageInfoTopPadding(PageInfoPosition.TOP, toolbar = true, tabs = true))
        assertEquals(SharedReaderEpubTopBarHeight,
            epubPageInfoTopPadding(PageInfoPosition.TOP, toolbar = true, tabs = false))
        assertEquals(0.dp, epubPageInfoTopPadding(PageInfoPosition.TOP, toolbar = false, tabs = true))
        assertEquals(0.dp, epubPageInfoTopPadding(PageInfoPosition.BOTTOM, toolbar = true, tabs = true))
    }


    @Test
    fun `page info always show remains visible independent of reader chrome`() {
        assertTrue(
            shouldShowEpubPageInfoBar(
                pageInfoMode = PageInfoMode.DEFAULT,
                showReaderChrome = false
            )
        )
        assertTrue(
            shouldShowEpubPageInfoBar(
                pageInfoMode = PageInfoMode.DEFAULT,
                showReaderChrome = true
            )
        )
    }

    @Test
    fun `page info sync follows reader chrome and hidden never shows`() {
        assertFalse(
            shouldShowEpubPageInfoBar(
                pageInfoMode = PageInfoMode.SYNC,
                showReaderChrome = false
            )
        )
        assertTrue(
            shouldShowEpubPageInfoBar(
                pageInfoMode = PageInfoMode.SYNC,
                showReaderChrome = true
            )
        )
        assertFalse(
            shouldShowEpubPageInfoBar(
                pageInfoMode = PageInfoMode.HIDDEN,
                showReaderChrome = true
            )
        )
    }

    @Test
    fun `synced page info overlays reader content without changing its viewport`() {
        assertFalse(
            shouldReserveEpubPageInfoBarSpace(
                pageInfoMode = PageInfoMode.SYNC,
                showReaderChrome = true,
                isNativeVerticalMode = true
            )
        )
        assertFalse(
            shouldReserveEpubPageInfoBarSpace(
                pageInfoMode = PageInfoMode.SYNC,
                showReaderChrome = false,
                isNativeVerticalMode = true
            )
        )
        assertFalse(
            shouldReserveEpubPageInfoBarSpace(
                pageInfoMode = PageInfoMode.SYNC,
                showReaderChrome = true,
                isNativeVerticalMode = false
            )
        )
    }
}
