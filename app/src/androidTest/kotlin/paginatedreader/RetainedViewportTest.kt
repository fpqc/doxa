package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import io.github.fpqc.composecontent.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class RetainedViewportTest {
    @get:Rule val ui = createComposeRule()

    @Test fun slideAndOverview() {
        val motion = ResidentMotion()
        var center by mutableIntStateOf(1)
        var overview by mutableStateOf(false)
        var reverse by mutableStateOf(false)
        var clicked = -1
        val colors = listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow)
        val compositions = IntArray(4)
        ui.setContent {
            ResidentViewport(center, 4, motion, Modifier.size(200.dp).testTag("strip"),
                reverse, overview, durationMillis = 0) { id ->
                SideEffect { compositions[id]++ }
                Box(Modifier.fillMaxSize().background(colors[id]).clickable { clicked = id })
            }
        }
        val strip = ui.onNodeWithTag("strip")
        fun checkColors(left: Color, right: Color) {
            val map = strip.captureToImage().toPixelMap()
            assertEquals(left, map[map.width / 12, map.height / 2])
            assertEquals(right, map[map.width * 11 / 12, map.height / 2])
        }
        checkColors(Color.Green, Color.Green)
        strip.performTouchInput { click() }
        ui.runOnIdle {
            assertEquals(1, clicked)
            assertEquals(Backend.Retained, motion.backend)
            motion.progress(.6f)
            assertEquals(2, motion.target(0f))
        }
        checkColors(Color.Green, Color.Blue)
        ui.runOnIdle {
            assertArrayEquals(intArrayOf(1, 1, 1, 0), compositions)
            motion.progress(-.5f)
        }
        checkColors(Color.Red, Color.Green)
        ui.runOnIdle { center = 2; reverse = true }
        checkColors(Color.Blue, Color.Blue)
        ui.runOnIdle { motion.progress(.5f) }
        checkColors(Color.Yellow, Color.Blue)
        ui.runOnIdle { overview = true }
        checkColors(Color.Yellow, Color.Green)
        ui.runOnIdle { motion.position(2.5) }
        checkColors(Color.Yellow, Color.Blue)
    }

    @Test fun fadeAndTimedSettlement() {
        val motion = ResidentMotion(Transition.Fade)
        var center by mutableIntStateOf(0)
        lateinit var scope: CoroutineScope
        ui.setContent {
            scope = rememberCoroutineScope()
            ResidentViewport(center, 3, motion, Modifier.size(100.dp).testTag("fade")) {
                Box(Modifier.fillMaxSize().background(if (it == 0) Color.Red else Color.Blue))
            }
        }
        val node = ui.onNodeWithTag("fade")
        ui.runOnIdle { motion.progress(.5f) }
        val blended = node.captureToImage().toPixelMap()[20, 20]
        assertEquals(.5f, blended.red, .02f)
        assertEquals(.5f, blended.blue, .02f)
        ui.runOnIdle {
            scope.launch {
                if (motion.animateTo(1, 80)) center = 1
            }
        }
        ui.waitUntil(3000) { center == 1 }
        assertEquals(Color.Blue, node.captureToImage().toPixelMap()[20, 20])
    }

    @Test fun allPagesCanJumpAndReturn() {
        val state = ContentState()
        ui.setContent {
            ContentViewport(5, Modifier.size(100.dp).testTag("pages"), state) {
                Box(Modifier.fillMaxSize().background(if (it == 4) Color.Blue else Color.Red))
            }
        }
        for (index in listOf(4, 0)) {
            ui.runOnIdle { assertTrue(state.goTo(index)) }
            val pixels = ui.onNodeWithTag("pages").captureToImage().toPixelMap()
            assertEquals(if (index == 4) Color.Blue else Color.Red, pixels[20, 20])
        }
    }
}
