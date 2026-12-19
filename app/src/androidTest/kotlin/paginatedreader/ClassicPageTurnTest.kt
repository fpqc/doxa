package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ClassicPageTurnTest {
    @get:Rule val ui = createComposeRule()

    @Test fun forward() = leaf(false, false)
    @Test fun backward() = leaf(false, true)
    @Test fun rightToLeft() = leaf(true, false)

    private fun leaf(rtl: Boolean, backward: Boolean) {
        ui.setContent {
            val faces = remember { SpreadFaces() }
            val pager = rememberPagerState(
                initialPage = if (backward) 1 else 0,
                initialPageOffsetFraction = if (backward) -0.5f else 0.5f
            ) { 2 }
            Box(Modifier.size(220.dp, 144.dp).testTag("spread")) {
                // The pager's adjacent slot, without the turn transform.
                Row(Modifier.fillMaxSize().then(faces.record(1))) {
                    for (left in listOf(true, false)) {
                        Box(Modifier.weight(1f).fillMaxHeight().background(
                            if (left != rtl) Color.Green else Color.Blue
                        ))
                    }
                }
                // Cancel the slot compensation because this fixture has no pager translation.
                val dx = if (rtl) 110.dp else (-110).dp
                Box(Modifier.fillMaxSize().absoluteOffset(x = dx).realisticBookPage(
                    pager, 0, Color.White, false, null, spineCreaseEnabled = true,
                    faces = faces, pagerRightToLeft = rtl
                ).background(Color.Red))
            }
        }
        val image = ui.onNodeWithTag("spread").captureToImage().toPixelMap()
        fun color(x: Float) = image[((if (rtl) 1f - x else x) * image.width).toInt(), image.height / 2]
        assertTrue("front", color(.28f).red > .7f)
        // Sample just inside the red front, avoiding the moving edge itself.
        assertTrue("fixed seam at midpoint: ${color(.49f)}", color(.49f).red > .95f)
        val leaf = color(.62f)
        assertTrue("reverse face was $leaf", leaf.green > leaf.red + .3f && leaf.green > leaf.blue + .3f)
        assertTrue("underneath", color(.94f).blue > .7f)
    }
}
