package io.github.fpqc.doxa

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubSlider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EbookReturnBubbleTest {
    @get:Rule val compose = createComposeRule()

    @Test fun returnAtBothEndsKeepsItsPointAndTouchTarget() {
        val page = mutableIntStateOf(0)
        val image = ImageBitmap(65, 144)
        var selected = -1
        compose.setContent {
            SharedMobileEpubSlider(
                pageIndex = 5, pageCount = 11, isTwoPageSpread = false,
                activeColor = Color.Red, inactiveColor = Color.Gray, contentColor = Color.Black,
                onPageSelected = { selected = it }, returnPage = page.intValue, returnImage = image,
                bookmarkPages = listOf(1, 9)
            )
        }
        for (origin in listOf(0, 10)) {
            compose.runOnIdle { page.intValue = origin }
            val bubble = compose.onNodeWithContentDescription("Return to page ${origin + 1}")
            bubble.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            val pixels = bubble.captureToImage().toPixelMap()
            val x = if (origin == 0) pixels.width * 11 / 48 else pixels.width * 37 / 48
            fun redCount(y: Int) = (0 until pixels.width).count {
                pixels[it, y].red > .9f && pixels[it, y].green < .2f
            }
            assertTrue(redCount(1) > pixels.width * .4f)
            assertTrue(redCount(pixels.height * 45 / 48) > redCount(pixels.height * 47 / 48))
            bubble.performTouchInput { click(androidx.compose.ui.geometry.Offset(x.toFloat(), center.y)) }
            compose.runOnIdle { assertEquals(origin, selected) }
        }
    }
}
