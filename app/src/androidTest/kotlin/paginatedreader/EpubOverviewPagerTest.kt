package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.epubreader.EpubReaderPageSlider
import io.github.fpqc.doxa.epubreader.EpubSliderState
import io.github.fpqc.doxa.epubreader.PaginatedJump
import io.github.fpqc.doxa.epubreader.EpubTopBarVisibility
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import io.github.fpqc.doxa.epubreader.SpreadDisplay
import io.github.fpqc.doxa.epubreader.cycleSpreadDisplay
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EpubOverviewPagerTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun heldAnimationRedirectsMidFlightAndReleaseDoesNotRestartIt() {
        lateinit var pager: PagerState
        lateinit var jump: PaginatedJump
        lateinit var scope: CoroutineScope
        compose.setContent {
            pager = rememberPagerState(initialPage = 900) { 2210 }
            scope = rememberCoroutineScope()
            jump = remember(pager) { PaginatedJump(pager, true) { true } }
            Box(Modifier.size(280.dp)) {
                EpubOverviewPager(
                    state = pager, modifier = Modifier.fillMaxSize(), reverseLayout = false,
                    pageForSlot = jump.pageForSlot, bookmarkCorner = {}, onSelect = {},
                    animationMillis = 0, jump = jump,
                ) { index, _ -> Box(Modifier.fillMaxSize().testTag("card-$index")) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        try {
            fun send(target: Int) {
                compose.runOnUiThread { scope.launch { jump.redirectOverview(target) } }
                compose.mainClock.advanceTimeBy(200)
                compose.runOnUiThread { assertEquals(target, jump.sliderTarget) }
            }
            send(1900)
            send(350)
            send(1610)
            val route = compose.runOnUiThread { requireNotNull(jump.pageForSlot) }
            compose.runOnUiThread { scope.launch { jump.redirectOverview(1610) } }
            compose.mainClock.advanceTimeBy(64)
            compose.runOnUiThread { assertTrue(route === jump.pageForSlot) }
            compose.mainClock.advanceTimeBy(3000)
            compose.runOnUiThread {
                assertEquals(1610, pager.currentPage)
                assertEquals(null, jump.sliderTarget)
                assertEquals(null, jump.pageForSlot)
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun heldSliderKeepsVisibleNeighboursAndRestoresOffscreenPagesOnRelease() {
        val slider = EpubSliderState()
        lateinit var pager: PagerState
        compose.setContent {
            pager = rememberPagerState(initialPage = 50) { 2500 }
            val jump = remember(pager) { PaginatedJump(pager, true) { slider.followingPreview } }
            Box(Modifier.size(280.dp)) {
                EpubOverviewPager(
                    state = pager, modifier = Modifier.fillMaxSize(), reverseLayout = false,
                    bookmarkCorner = {}, onSelect = {}, animationMillis = 0, jump = jump,
                ) { index, _ -> Box(Modifier.fillMaxSize().testTag("card-$index")) }
            }
        }
        compose.runOnIdle { slider.beginPreview() }
        compose.runOnIdle { assertEquals(1, pager.layoutInfo.beyondViewportPageCount) }
        for (page in listOf(1800, 320, 1920)) {
            compose.runOnIdle {
                slider.beginPreview(moved = true)
                pager.requestScrollToPage(page)
            }
            compose.runOnIdle {
                assertEquals(page, pager.currentPage)
                assertEquals(0, pager.layoutInfo.beyondViewportPageCount)
            }
            for (visible in page - 1..page + 1) {
                val bounds = compose.onNodeWithTag("card-$visible").fetchSemanticsNode().boundsInRoot
                assertTrue("missing card $visible at $page", bounds.width > 0f)
            }
        }
        compose.runOnIdle { slider.finishScrub() }
        compose.runOnIdle {
            assertEquals(1, pager.layoutInfo.beyondViewportPageCount)
            assertEquals(1920, pager.currentPage)
        }
    }

    @Test
    fun previewIncludesPaperAboveBodyWithoutReducingMeasuredBodyOrClippingFooter() {
        var inset by mutableStateOf(40.dp)
        compose.setContent {
            val pager = rememberPagerState { 1 }
            val chrome = OverviewChrome(28.dp, 30.dp, 0.dp, paperInset = inset,
                paper = Modifier.background(Color.White).testTag("strip")) { null }
            Box(Modifier.size(240.dp, 300.dp).testTag("viewport")) {
                EpubOverviewPager(
                    state = pager, modifier = Modifier.fillMaxSize(), reverseLayout = false,
                    bookmarkCorner = { Box(Modifier.size(20.dp).testTag("ribbon")) },
                    onSelect = {}, animationMillis = 0, chrome = chrome,
                ) { _, _ ->
                    Box(Modifier.fillMaxSize().testTag("body")) {
                        Box(Modifier.align(Alignment.BottomCenter).height(16.dp).fillMaxWidth().testTag("footer"))
                    }
                }
            }
        }
        fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        for (status in listOf(40.dp, 0.dp)) {
            compose.runOnIdle { inset = status }
            val viewport = bounds("viewport")
            val body = bounds("body")
            val scale = body.width / viewport.width
            assertEquals(viewport.height * scale, body.height, 2f)
            assertEquals(body.bottom, bounds("footer").bottom, 1f)
            assertEquals(with(compose.density) { status.toPx() } * scale,
                body.top - bounds("ribbon").top, 2f)
            if (status > 0.dp) assertEquals(body.top, bounds("strip").bottom, 1f)
            else compose.onNodeWithTag("strip", useUnmergedTree = true).assertDoesNotExist()
        }
    }

    @Test
    fun captionClearsControlsWithAndWithoutBottomToolbar() {
        var wide by mutableStateOf(false)
        var toolbar by mutableStateOf(false)
        var search by mutableStateOf(false)
        compose.setContent {
            val pager = rememberPagerState(initialPage = 1) { 3 }
            val chrome = OverviewChrome(
                55.dp, if (toolbar) 153.dp else 108.dp, if (search) 44.dp else 24.dp,
            ) { if (search) "Chapter · Page ${it + 1}" else "Pages left" }
            Box(Modifier.size(if (wide) 340.dp else 280.dp, if (wide) 320.dp else 480.dp)
                .testTag("viewport")) {
                EpubOverviewPager(
                    state = pager, modifier = Modifier.fillMaxSize(), reverseLayout = false,
                    bookmarkCorner = {}, onSelect = {}, animationMillis = 0, chrome = chrome,
                ) { index, _ -> Box(Modifier.fillMaxSize().testTag("paper-$index")) }
            }
        }
        for (horizontal in listOf(false, true)) for (tools in listOf(false, true)) for (finding in listOf(false, true)) {
            compose.runOnIdle { wide = horizontal; toolbar = tools; search = finding }
            compose.waitForIdle()
            val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode().boundsInRoot
            val paper = compose.onNodeWithTag("paper-1").fetchSemanticsNode().boundsInRoot
            val caption = compose.onNodeWithText(if (finding) "Chapter · Page 2" else "Pages left")
                .fetchSemanticsNode().boundsInRoot
            val reserved = with(compose.density) { (if (tools) 153.dp else 108.dp).toPx() }
            assertEquals(viewport.center.x, caption.center.x, 2f)
            assertTrue("caption $caption under $paper", caption.top > paper.bottom)
            assertTrue("caption $caption above controls", caption.bottom < viewport.bottom - reserved)
        }
    }

    @Test
    fun readoutCyclesAcrossTheEntireStripIncludingWhenHidden() {
        var mode by mutableStateOf(SpreadDisplay.CHAPTER)
        compose.setContent {
            Box(Modifier.fillMaxWidth().height(36.dp).testTag("strip")
                .cycleSpreadDisplay(mode) { mode = mode.next() })
        }
        val strip = compose.onNodeWithTag("strip")
        strip.performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(SpreadDisplay.BOOK, mode) }
        strip.performTouchInput { click(Offset(width - 2f, center.y)) }
        compose.runOnIdle { assertEquals(SpreadDisplay.HIDDEN, mode) }
        strip.performTouchInput { click(Offset(2f, center.y)) }
        compose.runOnIdle { assertEquals(SpreadDisplay.CHAPTER, mode) }
    }

    @Test
    fun countingKeepsTheReservedEdgeOnThePaper() {
        var top by mutableStateOf(false)
        compose.setContent {
            Box(Modifier.size(140.dp).background(Color.Red).testTag("paper")) {
                SpreadReadout(32.dp, top).Frame(0, 0.dp, Modifier.background(Color.Blue)) {
                    Box(Modifier.fillMaxSize().background(Color.Green))
                }
            }
        }
        for (atTop in listOf(false, true)) {
            compose.runOnIdle { top = atTop }
            val image = compose.onNodeWithTag("paper").captureToImage().toPixelMap()
            assertTrue(image[image.width / 2, if (atTop) 4 else image.height - 5].blue > .95f)
            assertTrue(image[image.width / 2, image.height / 2].green > .95f)
        }
    }

    @Test
    fun countingSlidesTheTrackAndKeepsTheStatusInsetCovered() {
        var open by mutableStateOf(true)
        val progress = PaginationProgress(listOf(3, 1))
        compose.setContent {
            Box(Modifier.size(280.dp)) {
                EpubTopBarVisibility(open, 48.dp, ReaderMotionPolicy(), Modifier) {
                    Box(Modifier.fillMaxWidth().height(100.dp).testTag("toolbar"))
                }
                EpubReaderPageSlider(
                    progress = if (open) progress else null, overviewOpen = open,
                    showBookPageCount = true, onOpenChapters = {}, isVisible = open,
                    totalPages = 100, sliderCurrentPage = 51f, isTwoPageSpread = false,
                    totalBookPageCount = 100, onScrub = {}, onJumpToPage = {}, onScrubFinished = {},
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        val title = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .targetContext.getString(io.github.fpqc.doxa.R.string.paginating_stream)
        val label = compose.onNodeWithText("$title (0%)")
        val toolbar = compose.onNodeWithTag("toolbar")
        val labelY = label.fetchSemanticsNode().boundsInRoot.top
        val top = toolbar.fetchSemanticsNode().boundsInRoot.top
        compose.mainClock.autoAdvance = false
        try {
            for (enter in listOf(false, true)) {
                compose.runOnIdle { open = enter }
                compose.mainClock.advanceTimeBy(if (enter) 96L else 112L)
                val travel = label.fetchSemanticsNode().boundsInRoot.top - labelY
                assertTrue(travel > with(compose.density) { 14.dp.toPx() })
                assertTrue(toolbar.fetchSemanticsNode().boundsInRoot.bottom >= top + with(compose.density) { 47.dp.toPx() })
                compose.mainClock.advanceTimeBy(240L)
                if (enter) label.assertExists() else label.assertDoesNotExist()
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun countingUsesOnlyTheSliderMarkerSpace() {
        val progress = PaginationProgress(listOf(3, 1))
        var counting by mutableStateOf(true)
        compose.setContent {
            EpubReaderPageSlider(
                progress = if (counting) progress else null, returnPage = 6,
                overviewOpen = true, showBookPageCount = true, onOpenChapters = {}, isVisible = true,
                totalPages = 100, sliderCurrentPage = 51f, isTwoPageSpread = false,
                totalBookPageCount = 100, onScrub = {}, onJumpToPage = {}, onScrubFinished = {},
                modifier = Modifier.testTag("navigation"),
            )
        }
        val title = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .targetContext.getString(io.github.fpqc.doxa.R.string.paginating_stream)
        fun bounds() = compose.onNodeWithTag("navigation").fetchSemanticsNode().boundsInRoot
        val before = bounds()
        val label = compose.onNodeWithText("$title (0%)")
        assertTrue(label.fetchSemanticsNode().boundsInRoot.bottom < before.center.y)
        compose.runOnIdle { progress.finalized(0) }
        label.assertDoesNotExist()
        val next = compose.onNodeWithText("$title (75%)")
        next.assertExists()
        assertEquals(before, bounds())
        compose.runOnIdle { counting = false }
        next.assertDoesNotExist()
        assertEquals(before, bounds())
    }

    @Test
    fun readoutSharesThePageTransform() {
        var counting by mutableStateOf(true)
        var overview by mutableStateOf(false)
        compose.setContent {
            val pager = rememberPagerState(initialPage = 1) { 3 }
            Box(Modifier.size(280.dp)) {
                EpubOverviewPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    reverseLayout = false,
                    bookmarkCorner = {},
                    onSelect = if (overview) ({ _: Int -> overview = false }) else null,
                    animationMillis = 0,
                ) { spread, _ ->
                    val readout = if (counting) SpreadReadout(32.dp) else SpreadReadout(32.dp) { index, margin ->
                        assertEquals(32.dp, margin)
                        Box(Modifier.fillMaxWidth().height(32.dp).testTag("label-$index"))
                    }
                    readout.Frame(spread, 32.dp) {
                        Box(Modifier.fillMaxSize().testTag("body-$spread"))
                    }
                }
            }
        }
        fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("label-1").assertDoesNotExist()
        val during = bounds("body-1")
        compose.runOnIdle { counting = false }
        assertEquals(during, bounds("body-1"))
        val full = bounds("label-1")
        assertEquals(bounds("body-1").bottom, full.top, 1f)
        compose.runOnIdle { overview = true }
        compose.waitForIdle()
        val preview = bounds("label-1")
        assertEquals(full.width * 0.7f, preview.width, 2f)
        assertEquals(full.height * 0.7f, preview.height, 2f)
        for (page in 0..2) {
            val body = bounds("body-$page")
            val label = bounds("label-$page")
            assertTrue(label.width > 0f)
            assertEquals(body.left, label.left, 1f)
            assertEquals(body.bottom, label.top, 1f)
        }
    }

    @Test
    fun gutterOnlyHandlesStationaryReadingTaps() {
        var reading by mutableStateOf(true)
        var opens = 0
        compose.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                SpreadGutter(20f, reading) { opens++ }
            }
        }
        compose.onRoot().performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(1, opens) }
        compose.onRoot().performTouchInput { swipeLeft(startX = center.x) }
        compose.runOnIdle {
            assertEquals(1, opens)
            reading = false
        }
        compose.onRoot().performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun gapDoesNotSelectAPageButVisibleNeighboursStillDo() {
        val selections = mutableListOf<Int>()
        compose.setContent {
            val pager = rememberPagerState(initialPage = 1) { 3 }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(280.dp).testTag("overview")) {
                    EpubOverviewPager(
                        state = pager,
                        modifier = Modifier.fillMaxSize(),
                        reverseLayout = false,
                        bookmarkCorner = {},
                        onSelect = { selections.add(it) },
                        animationMillis = 0
                    ) { _, _ -> Box(Modifier.fillMaxSize()) }
                }
            }
        }
        val strip = compose.onNodeWithTag("overview")
        strip.performTouchInput {
            click(Offset(width * .11f, center.y))
            click(Offset(width * .89f, center.y))
        }
        compose.runOnIdle { assertTrue(selections.isEmpty()) }
        strip.performTouchInput {
            click(Offset(width * .05f, center.y))
            click(Offset(width * .95f, center.y))
            click(center)
        }
        compose.runOnIdle {
            assertEquals(listOf(0, 2), selections.take(2).sorted())
            assertEquals(listOf(1), selections.drop(2))
        }
    }

    @Test
    fun loadedPageNeverShowsPlaceholderOnEntryOrEitherExit() {
        var overview by mutableStateOf(false)
        lateinit var pager: PagerState
        val loaded = mutableSetOf<Int>()
        val regressions = mutableListOf<Int>()
        val modes = mutableMapOf<Int, Boolean>()
        compose.setContent {
            pager = rememberPagerState { 1000 }
            EpubOverviewPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                reverseLayout = false,
                bookmarkCorner = {},
                onSelect = if (overview) ({ _: Int -> overview = false }) else null,
                animationMillis = 200
            ) { index, reading ->
                var content by remember(index) { mutableStateOf(false) }
                LaunchedEffect(index) { content = true }
                val placeholder = !content
                // Observe every committed frame, even if the replacement loads before idle.
                SideEffect {
                    if (!placeholder) loaded.add(index)
                    if (placeholder && index in loaded && index == pager.currentPage) {
                        regressions.add(index)
                    }
                    modes[index] = reading
                }
                Box(Modifier.fillMaxSize())
            }
        }
        fun checkPage(index: Int, reading: Boolean) = compose.runOnIdle {
            assertTrue(index in loaded)
            assertEquals(reading, modes[index])
            assertTrue("Placeholder returned on $regressions", regressions.isEmpty())
        }
        checkPage(0, true)
        for (target in 0..1) {
            compose.runOnIdle { overview = true }
            checkPage(0, false)
            if (target != 0) compose.runOnIdle { runBlocking { pager.scrollToPage(target) } }
            checkPage(target, false)
            compose.runOnIdle { overview = false }
            checkPage(target, true)
        }
    }
}
