package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class NativeVerticalViewportTest {
    @get:Rule val ui = createComposeRule()

    @Test fun maximumMarginsRemainOutsideTheMeasuredViewportAfterJumping() {
        val margin = mutableStateOf(16.dp * 3f)
        var viewportHeight = 0
        ui.setContent {
            Box(Modifier.size(200.dp, 300.dp).background(Color.Black).testTag("reader")) {
                Box(Modifier.nativeVerticalViewport(margin.value) { viewportHeight = it.size.height }) {
                    LazyColumn(Modifier.fillMaxSize().testTag("list")) {
                        items(80) { Box(Modifier.fillMaxWidth().height(40.dp).background(Color.White)) }
                    }
                }
            }
        }

        fun checkMargins(enabled: Boolean) {
            val image = ui.onNodeWithTag("reader").captureToImage().toPixelMap()
            val x = image.width / 2
            val expected = if (enabled) Color.Black else Color.White
            assertEquals(expected, image[x, image.height / 10])
            assertEquals(Color.White, image[x, image.height / 2])
            assertEquals(expected, image[x, image.height * 9 / 10])
            val visibleHeight = (0 until image.height).count { y -> image[x, y] == Color.White }
            assertEquals(visibleHeight, viewportHeight)
        }
        checkMargins(true)
        ui.onNodeWithTag("list").performScrollToIndex(40)
        checkMargins(true)
        ui.runOnIdle { margin.value = 0.dp }
        checkMargins(false)
    }
}
