package io.github.fpqc.doxa.pdf

import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput

/** ACTION_VIEW imports the file asynchronously. A tap before layout never reaches the reader. */
internal fun ComposeTestRule.revealPdfToolbar() {
    fun present(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    waitUntil(timeoutMillis = 20_000) { present(VERTICAL_SCROLL_TAG) }
    if (!present("PageNumberIndicator")) {
        onNodeWithTag(VERTICAL_SCROLL_TAG).performTouchInput { click(center) }
    }
    waitUntil(timeoutMillis = 5_000) { present("PageNumberIndicator") }
}
