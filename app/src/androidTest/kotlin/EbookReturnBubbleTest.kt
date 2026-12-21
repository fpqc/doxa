package io.github.fpqc.doxa

import androidx.compose.foundation.background
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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

    @Test fun bookmarkAlignsWithOutlinedPipAndNavigates() {
        var selected = -1
        compose.setContent {
            SharedMobileEpubSlider(
                pageIndex = 2, pageCount = 11, isTwoPageSpread = false,
                activeColor = Color.Blue, inactiveColor = Color.Gray, contentColor = Color.Black,
                onPageSelected = { selected = it }, returnPage = 0, returnImage = ImageBitmap(65, 144),
                bookmarkPages = listOf(5), modifier = Modifier.testTag("slider").background(Color.Gray)
            )
        }
        val slider = compose.onNodeWithTag("slider")
        val ribbon = compose.onNodeWithContentDescription("Bookmark 6")
        val pixels = slider.captureToImage().toPixelMap()
        val origin = slider.fetchSemanticsNode().boundsInRoot.topLeft
        val bounds = ribbon.fetchSemanticsNode().boundsInRoot
        val x = (bounds.center.x - origin.x).toInt()
        val y = (bounds.bottom - origin.y).toInt() + with(compose.density) { 24.dp.roundToPx() }
        val ring = with(compose.density) { 2.5.dp.roundToPx() }
        assertTrue("Expected pip under ribbon at ($x,$y), got ${pixels[x, y]}", pixels[x, y].blue > .9f && pixels[x, y].red < .1f)
        assertTrue((x - ring - 1..x - ring + 1).any { pixels[it, y].red > .8f })
        val icon = ribbon.captureToImage().toPixelMap()
        assertTrue(icon[icon.width / 2, icon.height / 2].blue > .9f)
        val nearBottom = icon.height * 9 / 10
        assertTrue(icon[icon.width / 2, nearBottom].red > .3f)
        assertTrue(icon[icon.width / 4, nearBottom].red < .2f)
        ribbon.performTouchInput { click() }
        compose.runOnIdle { assertEquals(5, selected) }
    }
}
