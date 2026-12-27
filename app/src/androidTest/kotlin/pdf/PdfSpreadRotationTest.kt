package io.github.fpqc.doxa.pdf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.fpqc.doxa.shared.pdf.PdfSpreadLayout
import io.github.fpqc.doxa.shared.reader.ReaderPageSpreadMode
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PdfSpreadRotationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun autoLayoutTracksPageInsteadOfPagerSlot() {
        val landscape = mutableStateOf(false)
        lateinit var pager: PagerState
        compose.setContent {
            val mode = if (landscape.value) ReaderPageSpreadMode.AUTO.resolved(1200, 800)
                else ReaderPageSpreadMode.AUTO.resolved(800, 1200)
            val settings = ReaderSettings(pageSpreadMode = mode, pdfFirstPageStandaloneInSpread = false)
            val starts = PdfSpreadLayout.spreadStartPageIndices(1001, settings)
            pager = rememberPdfSpreadPager("fixture", settings, starts, starts.size, true)
            HorizontalPager(state = pager) { Box(Modifier.fillMaxSize()) }
        }
        fun jump(slot: Int) {
            compose.runOnIdle { pager.requestScrollToPage(slot) }
            compose.runOnIdle { assertEquals(slot, pager.currentPage) }
        }
        fun rotate(wide: Boolean, expected: Int) {
            compose.runOnIdle { landscape.value = wide }
            compose.runOnIdle { assertEquals(expected, pager.currentPage) }
        }
        jump(873)
        rotate(true, 436)
        rotate(false, 873)
        rotate(true, 436)
        jump(437)
        rotate(false, 874)
        jump(1000)
        rotate(true, 500)
        rotate(false, 1000)
    }
}
