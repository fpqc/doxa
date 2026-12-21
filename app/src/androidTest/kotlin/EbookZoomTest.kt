package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.epubreader.EbookGestureSettings
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EbookZoomTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var pager: PagerState
    private lateinit var first: LayoutCoordinates
    private val reader get() = compose.onNodeWithTag("reader")

    private var ordinaryTaps = 0

    private fun show(
        reverse: Boolean = false, timeout: Long? = null, settings: EbookGestureSettings = EbookGestureSettings()
    ) {
        compose.setContent {
            val taps = remember { EbookTaps(mutableStateOf(settings)) { ordinaryTaps++ } }
            pager = rememberPagerState { 2 }
            val system = LocalViewConfiguration.current
            val config = if (timeout == null) system else object : ViewConfiguration by system {
                override val doubleTapTimeoutMillis = requireNotNull(timeout)
            }
            CompositionLocalProvider(LocalViewConfiguration provides config) {
                EpubOverviewPager(
                    pager, Modifier.fillMaxSize().testTag("reader"), reverse,
                    bookmarkCorner = {}, onSelect = null, animationMillis = 0, taps = taps
                ) { index, _ ->
                    Box(Modifier.fillMaxSize().onGloballyPositioned { if (index == 0) first = it }
                        .pointerInput(taps) { detectTapGestures(onTap = taps::tap) })
                }
            }
        }
    }

    private fun pinch(from: Float, to: Float) = reader.performTouchInput {
        val start = Offset(width * from, 0f)
        val end = Offset(width * to, 0f)
        down(0, center - start)
        down(1, center + start)
        updatePointerTo(0, center - end)
        updatePointerTo(1, center + end)
        move()
        up(1)
        up(0)
    }

    private fun checkPage(index: Int, scale: Float = 1f) = compose.runOnIdle {
        assertEquals(index, pager.settledPage)
        if (index == 0) {
            val dx = first.localToRoot(Offset(100f, 0f)) - first.localToRoot(Offset.Zero)
            assertEquals(scale, dx.x / 100f, 0.01f)
        }
    }

    @Test fun doubleTapZoomsBothWaysWithoutOpeningControls() {
        show()
        reader.performTouchInput { doubleClick(center) }
        checkPage(0, 2.5f)
        reader.performTouchInput { doubleClick(center) }
        checkPage(0)
        pinch(.1f, .4f)
        reader.performTouchInput { doubleClick(center) }
        checkPage(0)
        assertEquals(0, ordinaryTaps)
    }

    @Test fun onlySingleCenterTapWaitsForDoubleTap() = checkTapWindow(300L, 200L)
    @Test fun centerTapTracksLongerSystemTimeout() = checkTapWindow(450L, 300L)

    @Test fun shorterWindowUsesConfiguredFraction() = checkTapWindow(300L, 100L, EbookGestureSettings(delaySteps = 4))

    @Test fun disabledDoubleTapOpensImmediatelyAndStillAllowsPinching() {
        show(settings = EbookGestureSettings(doubleTap = false))
        compose.mainClock.autoAdvance = false
        reader.performTouchInput { click(center) }
        compose.runOnIdle { assertEquals(1, ordinaryTaps) }
        compose.mainClock.autoAdvance = true
        reader.performTouchInput { doubleClick(center) }
        checkPage(0)
        pinch(.1f, .4f)
        checkPage(0, 4f)
    }

    private fun checkTapWindow(
        systemMillis: Long, expectedMillis: Long, settings: EbookGestureSettings = EbookGestureSettings()
    ) {
        show(timeout = systemMillis, settings = settings)
        compose.mainClock.autoAdvance = false
        reader.performTouchInput { click(center.copy(x = width * .1f)) }
        compose.runOnIdle { assertEquals(1, ordinaryTaps) }
        reader.performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(expectedMillis - 20, ignoreFrameDuration = true)
        compose.runOnIdle { assertEquals(1, ordinaryTaps) }
        compose.mainClock.advanceTimeBy(40, ignoreFrameDuration = true)
        compose.runOnIdle { assertEquals(2, ordinaryTaps) }
    }

    @Test fun panThenTurnAndReturnAtNormalSize() {
        show()
        pinch(.1f, .4f)
        checkPage(0, 4f)
        reader.performTouchInput { swipeLeft() }
        checkPage(0, 4f)
        reader.performTouchInput { swipeLeft() }
        checkPage(1)
        reader.performTouchInput { swipeRight() }
        checkPage(0)
    }

    @Test fun pinchBackAndReverseDirection() {
        show(reverse = true)
        pinch(.1f, .3f)
        checkPage(0, 3f)
        pinch(.4f, .1f)
        checkPage(0)
        pinch(.2f, .4f)
        reader.performTouchInput { swipeRight() }
        checkPage(1)
        reader.performTouchInput { swipeLeft() }
        checkPage(0)
    }

    @Test fun continuousScrollStartsOnlyAfterPanningToBottom() {
        lateinit var list: LazyListState
        compose.setContent {
            list = rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize().testTag("reader").verticalEbookZoom(list), state = list) {
                items(2) { index ->
                    Box(Modifier.fillParentMaxSize().onGloballyPositioned { if (index == 0) first = it })
                }
            }
        }
        pinch(.1f, .4f)
        reader.performTouchInput { swipeUp() }
        compose.runOnIdle {
            assertEquals(0, list.firstVisibleItemIndex)
            assertEquals(0, list.firstVisibleItemScrollOffset)
            assertEquals(400f, (first.localToRoot(Offset(100f, 0f)) - first.localToRoot(Offset.Zero)).x, 1f)
        }
        reader.performTouchInput { swipeUp() }
        compose.runOnIdle {
            assertTrue(list.firstVisibleItemScrollOffset > 0)
            assertEquals(100f, (first.localToRoot(Offset(100f, 0f)) - first.localToRoot(Offset.Zero)).x, 1f)
        }
    }
}
