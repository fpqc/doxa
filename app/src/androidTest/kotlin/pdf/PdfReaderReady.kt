package io.github.fpqc.doxa.pdf

import android.os.SystemClock
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput

/** ACTION_VIEW can replace the first surface while the document and its page ratios load. */
internal fun ComposeTestRule.revealPdfToolbar() {
    val surface = onNodeWithTag(VERTICAL_SCROLL_TAG)
    val indicator = onNodeWithTag("PageNumberIndicator")
    waitUntil(timeoutMillis = 20_000) { surface.isDisplayed() }
    // Reacquire the surface after startup. Give single-tap recognition and the toolbar
    // transition time to complete before retrying a tap lost to a replaced surface.
    var nextTap = SystemClock.uptimeMillis() + 500
    waitUntil(timeoutMillis = 5_000) {
        if (indicator.isDisplayed()) return@waitUntil true
        if (SystemClock.uptimeMillis() >= nextTap && surface.isDisplayed()) {
            surface.performTouchInput { click(center) }
            nextTap = SystemClock.uptimeMillis() + 1_000
        }
        false
    }
}
