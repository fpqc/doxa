package io.github.fpqc.doxa.pdf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.epubreader.SystemUiMode
import io.github.fpqc.doxa.shared.DockLocation
import io.github.fpqc.doxa.shared.ui.SharedPdfSideWheelDock
import kotlin.math.abs
import kotlin.math.round
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PdfWheelInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun batchedMotionSettlesOnAToolAndDisablingStopsMomentum() {
        var angle by mutableFloatStateOf(0f)
        var enabled by mutableStateOf(true)
        var furthest = 0f
        compose.setContent {
            SharedPdfSideWheelDock(
                DockLocation.LEFT, Color.Black, angle,
                { angle = it; furthest = maxOf(furthest, it) },
                itemCount = 10, spinEnabled = enabled, modifier = Modifier.testTag("wheel")
            ) {}
        }
        val wheel = compose.onNodeWithTag("wheel")
        wheel.performTouchInput {
            down(center)
            repeat(7) { moveBy(Offset(0f, 10.dp.toPx()), delayMillis = 8) }
            up()
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertTrue("lost drag deltas: $furthest", furthest > 35f)
            assertEquals(round(angle / 36f) * 36f, angle, 0.1f)
        }
        compose.mainClock.autoAdvance = false
        try {
            wheel.performTouchInput { swipeUp(durationMillis = 100) }
            compose.mainClock.advanceTimeBy(48)
            enabled = false
            compose.mainClock.advanceTimeBy(48)
            val stopped = angle
            compose.mainClock.advanceTimeBy(600)
            assertEquals(stopped, angle, 0f)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun popupFollowsBothEdgesInTheLowerHalf() {
        var side by mutableStateOf(DockLocation.LEFT)
        compose.setContent {
            val scope = rememberCoroutineScope()
            val density = LocalDensity.current
            val pane = remember(side, density) {
                PdfViewerSurfaceState(scope).apply {
                    systemUiMode = PdfViewerMutableValue({ SystemUiMode.DEFAULT }, {})
                    annotationDock = PdfDockMotion(side, Offset(0f, with(density) { 96.dp.toPx() }))
                }
            }
            Box(Modifier.size(300.dp).testTag("pane")) {
                Box(annotationPopupModifier(pane, with(density) { 300.dp.toPx() })) {
                    Box(Modifier.size(48.dp).testTag("settings"))
                }
            }
        }
        for (edge in listOf(DockLocation.LEFT, DockLocation.RIGHT)) {
            compose.runOnIdle { side = edge }
            val pane = compose.onNodeWithTag("pane").fetchSemanticsNode().boundsInRoot
            val popup = compose.onNodeWithTag("settings").fetchSemanticsNode().boundsInRoot
            assertTrue(abs(pane.bottom - popup.bottom - pane.height * 0.04f) < 3f)
            assertTrue(if (edge == DockLocation.LEFT) popup.center.x < pane.center.x else popup.center.x > pane.center.x)
        }
    }
}
