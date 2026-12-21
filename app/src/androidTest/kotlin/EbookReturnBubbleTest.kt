package io.github.fpqc.doxa

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import io.github.fpqc.doxa.epubreader.EpubOverviewReturn
import io.github.fpqc.doxa.epubreader.OverviewPagePosition
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import io.github.fpqc.doxa.shared.ui.ReaderMinimalSlider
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
            val x = pixels.width / 2
            fun redCount(y: Int) = (0 until pixels.width).count {
                pixels[it, y].red > .9f && pixels[it, y].green < .2f
            }
            assertTrue(redCount(1) > pixels.width * .4f)
            assertTrue(redCount(pixels.height * 45 / 48) > redCount(pixels.height * 47 / 48))
            bubble.performTouchInput { click(androidx.compose.ui.geometry.Offset(x.toFloat(), center.y)) }
            compose.runOnIdle { assertEquals(origin, selected) }
        }
    }

    @Test fun widePageKeepsMarginsAndFitsAShortBottomAlignedBubble() {
        val origin = EpubOverviewReturn(OverviewPagePosition(0, 0))
        compose.setContent {
            Box(Modifier.size(200.dp, 100.dp).then(origin.capture()).background(Color.White)) {
                Box(Modifier.size(40.dp, 40.dp).background(Color.Blue))
            }
            SharedMobileEpubSlider(
                pageIndex = 1, pageCount = 3, isTwoPageSpread = false,
                activeColor = Color.Red, inactiveColor = Color.Gray, contentColor = Color.Black,
                onPageSelected = {}, returnPage = 0, returnImage = origin.thumbnail,
                modifier = Modifier.background(Color.Gray)
            )
        }
        compose.waitUntil(5000) { origin.thumbnail != null }
        val image = requireNotNull(origin.thumbnail)
        with(compose.density) {
            assertEquals(44.dp.roundToPx(), image.width)
            assertEquals(22.dp.roundToPx().toFloat(), image.height.toFloat(), 1f)
        }
        val bubble = compose.onNodeWithContentDescription("Return to page 1")
        bubble.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        val pixels = bubble.captureToImage().toPixelMap()
        fun at(x: Int, y: Int) = pixels[pixels.width * x / 48, pixels.height * y / 48]
        assertTrue(at(24, 8).green > .3f && at(24, 8).green < .8f)
        assertTrue(at(24, 19).red > .9f && at(24, 19).green < .2f)
        assertTrue(at(6, 24).blue > .9f && at(6, 24).red < .2f)
        assertTrue(at(38, 24).green > .9f)
    }

    @Test fun bookmarkedOriginExchangesRibbonAndPreviewWithoutMovingNeighbors() {
        val page = mutableIntStateOf(50)
        val image = ImageBitmap(65, 144)
        var selected = -1
        compose.setContent {
            SharedMobileEpubSlider(
                pageIndex = page.intValue, pageCount = 101, isTwoPageSpread = false,
                activeColor = Color.Red, inactiveColor = Color.Gray, contentColor = Color.Black,
                onPageSelected = { selected = it }, returnPage = 50, returnImage = image,
                bookmarkPages = listOf(49, 50, 51)
            )
        }
        val ribbon = compose.onNodeWithContentDescription("Bookmark 51")
        val bubble = compose.onNodeWithContentDescription("Return to page 51")
        val neighbor = compose.onNodeWithContentDescription("Bookmark 52")
        val original = ribbon.fetchSemanticsNode().boundsInRoot
        val right = neighbor.fetchSemanticsNode().boundsInRoot
        assertEquals(with(compose.density) { 48.dp.roundToPx().toFloat() }, right.left - original.left, 1f)
        bubble.assertDoesNotExist()
        compose.runOnIdle { page.intValue = 51 }
        ribbon.assertDoesNotExist()
        assertEquals(original, bubble.fetchSemanticsNode().boundsInRoot)
        assertEquals(right, neighbor.fetchSemanticsNode().boundsInRoot)
        bubble.performClick()
        compose.runOnIdle { assertEquals(50, selected); page.intValue = selected }
        bubble.assertDoesNotExist()
        assertEquals(original, ribbon.fetchSemanticsNode().boundsInRoot)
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
        ribbon.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        val icon = ribbon.captureToImage().toPixelMap()
        assertTrue("Expected a solid ribbon", icon[icon.width / 2, icon.height * 3 / 4].blue > .9f)
        val nearBottom = icon.height - with(compose.density) { 4.5.dp.roundToPx() }
        assertTrue(icon[icon.width / 2, nearBottom].red > .3f)
        assertTrue(icon[icon.width * 19 / 48, nearBottom].red < .2f)
        ribbon.performTouchInput { click() }
        compose.runOnIdle { assertEquals(5, selected) }
    }

    @Test fun thumbResistsJitterAndNearbyTrackTapsSnapToTheClosestPage() {
        val changes = mutableListOf<Float>()
        var releases = 0
        compose.setContent {
            ReaderMinimalSlider(
                value = 25f, valueRange = 0f..100f, onValueChange = { changes += it },
                onValueChangeFinished = { releases++ }, dotFractions = listOf(.5f, .51f),
                useTouchSlop = true, modifier = Modifier.testTag("track")
            )
        }
        val track = compose.onNodeWithTag("track")
        track.performTouchInput {
            down(center.copy(x = width * .25f))
            moveBy(Offset(12.dp.toPx(), 0f))
            up()
        }
        compose.runOnIdle { assertEquals(0, releases) }
        track.performTouchInput {
            down(center.copy(x = width * .25f))
            moveBy(Offset(14.dp.toPx(), 0f))
            up()
        }
        compose.runOnIdle { assertEquals(1, releases) }
        track.performTouchInput { click(center + Offset(10.dp.toPx(), 0f)) }
        compose.runOnIdle {
            assertEquals(2, releases)
            assertEquals(51f, changes.last(), .01f)
        }
    }
}
