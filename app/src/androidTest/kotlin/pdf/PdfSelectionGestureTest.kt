package io.github.fpqc.doxa.pdf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PdfSelectionGestureTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun selectionHoldCannotAlsoTurnThePageOrStartDoubleTapZoom() {
        val gestures = mutableListOf<String>()
        compose.setContent {
            Box(Modifier.fillMaxSize().testTag("page").pointerInput(Unit) {
                detectPdfTapAndOneHandZoomGestures(
                    viewConfiguration = viewConfiguration,
                    canStartOneHandZoom = { true },
                    onTap = { gestures += "turn" },
                    onQuickDoubleTap = { gestures += "zoom" },
                    onOneHandZoomHoldStart = {},
                    onOneHandZoom = { _, _ -> },
                    onOneHandZoomEnd = {}
                )
            })
        }
        val page = compose.onNodeWithTag("page")
        page.performTouchInput { longClick(center.copy(x = width * .15f)) }
        compose.mainClock.advanceTimeBy(1000)
        compose.runOnIdle { assertEquals(emptyList<String>(), gestures) }
        page.performTouchInput { click(center.copy(x = width * .15f)) }
        compose.mainClock.advanceTimeBy(1000)
        page.performTouchInput { doubleClick(center) }
        compose.mainClock.advanceTimeBy(1000)
        compose.runOnIdle { assertEquals(listOf("turn", "zoom"), gestures) }
    }
}
