package io.github.fpqc.doxa.pdf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ui.animatedPadding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PdfOverlayInsetsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun reverseAtMidpointWithoutRestartingTheOtherPane() {
        var target by mutableStateOf(0.dp)
        var pane by mutableStateOf(0)
        var compositions = 0
        @Composable fun indicator(tag: String, inset: Dp) {
            val padding = rememberPdfOverlayInset(inset)
            SideEffect { compositions++ }
            Box(Modifier.animatedPadding(top = padding)) {
                Box(Modifier.size(8.dp).testTag(tag))
            }
        }

        compose.setContent {
            Row {
                key(pane) { indicator("left", target) }
                indicator("right", 80.dp)
            }
        }
        fun top(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top
        val origin = top("left")
        val full = top("right")
        assertTrue(full > origin)
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { target = 80.dp }
            compose.mainClock.advanceTimeBy(80)
            val rising = top("left")
            assertTrue(rising > origin && rising < full)
            val before = compose.runOnIdle { compositions }
            compose.mainClock.advanceTimeBy(32)
            assertTrue(top("left") > rising)
            compose.runOnIdle { assertEquals(before, compositions) }
            compose.runOnUiThread { target = 0.dp }
            compose.mainClock.advanceTimeBy(64)
            val reversing = top("left")
            assertTrue(reversing > origin && reversing < full)
            compose.mainClock.advanceTimeBy(64)
            assertTrue(top("left") < reversing)
            assertEquals(full, top("right"), 0f)
            compose.mainClock.advanceTimeBy(240)
            assertEquals(origin, top("left"), 0f)

            // A replaced pane starts at its own target, even during a previous animation.
            compose.runOnUiThread { target = 80.dp }
            compose.mainClock.advanceTimeBy(64)
            compose.runOnUiThread { pane++ }
            compose.mainClock.advanceTimeByFrame()
            assertEquals(full, top("left"), 0f)
            assertEquals(full, top("right"), 0f)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }
}
