package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.zIndex
import io.github.fpqc.doxa.shared.ui.*
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RollingViewportTest {
    @get:Rule val ui = createComposeRule()

    @Test fun backward() = drag(backward = true)
    @Test fun forward() = drag(backward = false)
    @Test fun mirroredBackward() = drag(backward = true, rtl = true)
    @Test fun spread() = drag(backward = true, spread = true)

    private fun drag(backward: Boolean, rtl: Boolean = false, spread: Boolean = false) {
        lateinit var state: PagerState
        ui.setContent {
            state = rememberPagerState(initialPage = if (backward) 1 else 0) { 2 }
            MaterialTheme(colorScheme = lightColorScheme(surfaceContainer = Color.Magenta)) {
                CompositionLocalProvider(LocalPageTurnStyle provides PageTurnStylePreference(PageTurnStyle.PLAY_BOOKS) {}) {
                    EpubOverviewPager(
                        state, Modifier.fillMaxSize().testTag("viewport"), rtl,
                        readingPageModifier = { index ->
                            Modifier.zIndex(-index.toFloat()).realisticBookPage(
                                state, index, Color.Black, true, null,
                                spineCreaseEnabled = spread, pagerRightToLeft = rtl
                            )
                        },
                        bookmarkCorner = {}, onSelect = null, animationMillis = 0
                    ) { index, _ ->
                        Box(Modifier.fillMaxSize().background(if (index == 0) Color.Black else Color.Green))
                    }
                }
            }
        }
        val viewport = ui.onNodeWithTag("viewport")
        val direction = if (backward != rtl) 1f else -1f
        viewport.performTouchInput { down(center.copy(x = width * (0.5f - direction * .4f))) }
        try {
            for (amount in listOf(.18f, .18f, .2f, .16f)) {
                viewport.performTouchInput { moveBy(Offset(width * direction * amount, 0f), 100) }
                ui.waitForIdle()
                val image = viewport.captureToImage().toPixelMap()
                val row = image.height / 2
                // Neither page contains red. A white shadow or exposed pager adds red.
                val exposed = (1 until image.width - 1).count { image[it, row].red > 2f / 255f }
                assertTrue("Unexpected red in $exposed of ${image.width} columns at offset ${state.currentPageOffsetFraction}", exposed <= 1)
            }
            assertTrue(state.currentPage != state.settledPage)
        } finally {
            viewport.performTouchInput { cancel() }
        }
    }
}
