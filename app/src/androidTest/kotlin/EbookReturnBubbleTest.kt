package io.github.fpqc.doxa

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.Alignment
import io.github.fpqc.doxa.epubreader.EpubReaderPageSlider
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

    @Test fun markerChangesKeepTrackBoundsAndEmptySpacePassesTapsToBook() {
        val overview = mutableStateOf(false)
        var taps = 0
        compose.setContent {
            Box(Modifier.size(300.dp, 150.dp).background(Color.White).clickable { taps++ }.testTag("book")) {
                SharedMobileEpubSlider(
                    pageIndex = 5, pageCount = 11, isTwoPageSpread = false,
                    activeColor = Color.Red, inactiveColor = Color.Red, contentColor = Color.Black,
                    showBookPageCount = true, onPageSelected = {}, useTouchSlop = overview.value,
                    returnPage = if (overview.value) 3 else null,
                    modifier = Modifier.align(Alignment.BottomCenter).testTag("slider")
                )
            }
        }
        val slider = compose.onNodeWithTag("slider", useUnmergedTree = true)
        fun trackBounds(): List<Int> {
            val image = slider.captureToImage().toPixelMap()
            val y = image.height - with(compose.density) { 30.dp.roundToPx() }
            val red = (0 until image.width).filter { image[it, y].red > .85f && image[it, y].green < .2f }
            assertTrue(red.size > image.width / 3)
            val center = (red.first() + red.last()) / 2
            val thumb = (0 until image.height).count { image[center, it].green < .2f }
            return listOf(image.height, red.first(), red.last(), thumb)
        }
        val original = trackBounds()
        slider.performTouchInput { click(Offset(center.x, 16.dp.toPx())) }
        compose.runOnIdle { assertEquals(1, taps); overview.value = true }
        assertEquals(original, trackBounds())
        compose.runOnIdle { overview.value = false }
        assertEquals(original, trackBounds())
    }

    @Test fun overviewThumbKeepsItsCenterAndShapeWhileExiting() {
        val visible = mutableStateOf(true)
        val page = mutableIntStateOf(1)
        compose.setContent {
            Box(Modifier.size(320.dp, 180.dp).background(Color.White).testTag("frame")) {
                EpubReaderPageSlider(
                    showBookPageCount = true, onOpenChapters = {}, isVisible = visible.value,
                    overviewOpen = visible.value, totalPages = 2000, sliderCurrentPage = page.intValue.toFloat(),
                    returnPage = if (visible.value) page.intValue - 1 else null,
                    bookmarkPages = listOf(999, 1000, 1001),
                    totalBookPageCount = 2000, isTwoPageSpread = false, onScrub = {},
                    onJumpToPage = {}, onScrubFinished = {}, activeColor = Color.Red,
                    inactiveColor = Color.Red, contentColor = Color.Black,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)
                )
            }
        }
        // The row with the most red pixels is the track. Look above and below it
        // to isolate the circular thumb from the track and bookmark dots.
        fun thumb(): Pair<Int, Int> {
            val pixels = compose.onNodeWithTag("frame").captureToImage().toPixelMap()
            val offset = with(compose.density) { 5.dp.roundToPx() }
            fun red(x: Int, y: Int) = pixels[x, y].let { it.red - it.green > .15f }
            val bottom = pixels.height - with(compose.density) { 32.dp.roundToPx() }
            val track = (bottom - with(compose.density) { 50.dp.roundToPx() } until bottom).maxBy { y ->
                (0 until pixels.width step 4).count { x -> red(x, y) }
            }
            val xs = (0 until pixels.width).filter { red(it, track - offset) }
            assertTrue("No thumb on page ${page.intValue}", xs.isNotEmpty())
            val x = (xs.first() + xs.last()) / 2
            val height = (track - 2 * offset until minOf(bottom, track + 2 * offset)).count { red(x, it) }
            return x to height
        }
        for (at in listOf(1, 2000, 1000)) {
            compose.runOnIdle { page.intValue = at; visible.value = true }
            compose.waitForIdle()
            val initial = thumb()
            compose.mainClock.autoAdvance = false
            try {
                compose.runOnIdle { visible.value = false }
                repeat(8) { frame ->
                    compose.mainClock.advanceTimeByFrame()
                    val current = thumb()
                    assertEquals("Page $at exit frame $frame x", initial.first.toFloat(), current.first.toFloat(), 1f)
                    assertEquals("Page $at exit frame $frame height", initial.second.toFloat(), current.second.toFloat(), 2f)
                }
            } finally {
                compose.mainClock.autoAdvance = true
                compose.waitForIdle()
            }
        }
    }

    @Test fun animatedPageCounterStaysOutOfFooter() {
        val visible = mutableStateOf(true)
        compose.setContent {
            Box(Modifier.size(320.dp, 180.dp).background(Color.White).testTag("frame")) {
                EpubReaderPageSlider(
                    showBookPageCount = true, onOpenChapters = {}, isVisible = visible.value,
                    overviewOpen = visible.value, totalPages = 2000, sliderCurrentPage = 1200f,
                    isTwoPageSpread = false, totalBookPageCount = 2000, onScrub = {},
                    onJumpToPage = {}, onScrubFinished = {}, contentColor = Color.Black,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)
                )
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            for (show in listOf(false, true)) {
                compose.runOnIdle { visible.value = show }
                repeat(8) { frame ->
                    compose.mainClock.advanceTimeBy(32)
                    val image = compose.onNodeWithTag("frame").captureToImage().toPixelMap()
                    val footer = image.height - with(compose.density) { 32.dp.roundToPx() }
                    for (y in footer until image.height step 2) {
                        assertTrue("Counter crossed footer, entering=$show frame=$frame",
                            (image.width * 3 / 4 until image.width step 2).all { image[it, y].red > .98f })
                    }
                }
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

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
            // The 48 dp hit boxes share their overlap. The preview and ribbon each keep
            // the same fraction of that overlap even when the preview sits at an endpoint.
            val adjacent = if (origin == 0) 1 else 9
            val bookmark = compose.onNodeWithContentDescription("Bookmark ${adjacent + 1}")
            bubble.assertHeightIsAtLeast(48.dp)
            assertEquals(bubble.fetchSemanticsNode().boundsInRoot.width,
                bookmark.fetchSemanticsNode().boundsInRoot.width, 2f)
            val pixels = bubble.captureToImage().toPixelMap()
            val x = pixels.width / 2
            fun redCount(y: Int) = (0 until pixels.width).count {
                pixels[it, y].red > .9f && pixels[it, y].green < .2f
            }
            assertTrue(redCount(1) > pixels.width * .4f)
            assertTrue(redCount(pixels.height * 45 / 48) > redCount(pixels.height * 47 / 48))
            bubble.performTouchInput { click(androidx.compose.ui.geometry.Offset(x.toFloat(), center.y)) }
            compose.runOnIdle { assertEquals(origin, selected) }
            bookmark.performTouchInput { click() }
            compose.runOnIdle { assertEquals(adjacent, selected) }
        }
    }

    @Test fun rtlTrackAndTapsUseTheSamePhysicalPageCoordinates() {
        var selected = -1
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                ReaderMinimalSlider(
                    pageSlider = true, value = 1f, valueRange = 0f..4f,
                    activeColor = Color.Red, inactiveColor = Color.Blue, thumbColor = Color.Green,
                    onValueChange = { selected = it.toInt() }, modifier = Modifier.size(240.dp, 48.dp).background(Color.White).testTag("rtl")
                )
            }
        }
        val slider = compose.onNodeWithTag("rtl")
        val pixels = slider.captureToImage().toPixelMap()
        val fill = pixels[pixels.width / 8, pixels.height / 2]
        val handle = pixels[pixels.width / 4, pixels.height / 2]
        val trackHeight = (0 until pixels.height).count { pixels[pixels.width / 8, it].green < .5f }
        val diameter = (0 until pixels.height).count { pixels[pixels.width / 4, it].red < .5f }
        assertEquals(with(compose.density) { 2.dp.toPx() }, trackHeight.toFloat(), 1.5f)
        assertEquals(with(compose.density) { 16.dp.toPx() }, diameter.toFloat(), 1.5f)
        val empty = pixels[pixels.width / 2, pixels.height / 2]
        assertTrue("Expected red fill, saw $fill", fill.red - fill.blue > .8f)
        assertTrue("Expected green handle, saw $handle", handle.green - handle.red > .8f)
        assertTrue("Expected blue inactive track, saw $empty", empty.blue - empty.red > .8f)
        slider.performTouchInput { click(Offset(width * .75f, center.y)) }
        compose.runOnIdle { assertEquals(3, selected) }
    }

    @Test fun accessibilityStepsSelectWholePagesEvenInShortBooks() {
        var selected = -1
        val pages = mutableIntStateOf(6)
        compose.setContent {
            SharedMobileEpubSlider(
                pageIndex = 0, pageCount = pages.intValue, isTwoPageSpread = false,
                activeColor = Color.Red, inactiveColor = Color.Gray, contentColor = Color.Black,
                onPageSelected = { selected = it }
            )
        }
        val slider = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
        assertEquals(4, slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].steps)
        slider.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(2f)) }
        compose.runOnIdle { assertEquals(2, selected); pages.intValue = 2 }
        slider.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(.05f)) }
        compose.runOnIdle { assertEquals(1, selected) }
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

    @Test fun bookmarkedOriginExchangesRibbonAndPreviewWithSeparateTapRegions() {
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
        assertEquals(with(compose.density) { 16.dp.roundToPx().toFloat() }, original.width, 1f)
        assertEquals(original.right, right.left, 1f)
        neighbor.performTouchInput { click(Offset(2f, center.y)) }
        compose.runOnIdle { assertEquals(51, selected) }
        bubble.assertDoesNotExist()
        compose.runOnIdle { page.intValue = 51 }
        ribbon.assertDoesNotExist()
        val preview = bubble.fetchSemanticsNode().boundsInRoot
        assertTrue(preview.width > original.width)
        assertEquals(preview.right, neighbor.fetchSemanticsNode().boundsInRoot.left, 1f)
        bubble.performTouchInput { click(Offset(width - 2f, center.y)) }
        compose.runOnIdle { assertEquals(50, selected); page.intValue = selected }
        bubble.assertDoesNotExist()
        assertEquals(original, ribbon.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun hiddenReturnDoesNotDisplaceNearbyBookmark() {
        val origin = mutableStateOf<Int?>(null)
        compose.setContent {
            SharedMobileEpubSlider(
                pageIndex = 500, pageCount = 1001, isTwoPageSpread = false,
                activeColor = Color.Red, inactiveColor = Color.Gray, contentColor = Color.Black,
                onPageSelected = {}, returnPage = origin.value, bookmarkPages = listOf(501)
            )
        }
        val ribbon = compose.onNodeWithContentDescription("Bookmark 502")
        val before = ribbon.fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { origin.value = 500 }
        compose.onNodeWithContentDescription("Return to page 501").assertDoesNotExist()
        assertEquals(before, ribbon.fetchSemanticsNode().boundsInRoot)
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
                pageSlider = true, value = 25f, valueRange = 0f..100f, onValueChange = { changes += it },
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
