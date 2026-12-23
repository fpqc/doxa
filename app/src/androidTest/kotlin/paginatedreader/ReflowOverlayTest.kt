package io.github.fpqc.doxa.paginatedreader

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import io.github.fpqc.doxa.epubreader.EpubReflowOverlay
import org.junit.Rule
import org.junit.Test

class ReflowOverlayTest {
    @get:Rule val ui = createComposeRule()

    private val waiting = mutableStateOf(true)
    private val spinner = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

    private fun mount() {
        ui.mainClock.autoAdvance = false
        ui.setContent {
            EpubReflowOverlay(waiting.value, Color.Black, Color.White)
        }
    }

    @Test fun slowRestoreStopsAsSoonAsReadable() {
        mount()
        ui.mainClock.advanceTimeBy(250)
        ui.onNode(spinner).assertExists()
        waiting.value = false
        ui.mainClock.advanceTimeByFrame()
        ui.onNode(spinner).assertDoesNotExist()
    }

    @Test fun cachedRestoreCancelsPendingSpinner() {
        mount()
        ui.mainClock.advanceTimeBy(80)
        ui.onNode(spinner).assertDoesNotExist()
        waiting.value = false
        ui.mainClock.advanceTimeBy(500)
        ui.onNode(spinner).assertDoesNotExist()
    }
}
