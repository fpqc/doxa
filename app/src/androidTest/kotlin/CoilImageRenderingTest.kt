package io.github.fpqc.doxa

import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.imageLoader
import io.github.fpqc.doxa.paginatedreader.BlockStyle
import io.github.fpqc.doxa.paginatedreader.CssStyle
import io.github.fpqc.doxa.paginatedreader.MathBlock
import io.github.fpqc.doxa.paginatedreader.RenderNativeMathBlock
import io.github.fpqc.doxa.paginatedreader.SemanticImage
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubNativeImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoilImageRenderingTest {
    @get:Rule val compose = createComposeRule()

    private val svg = """
        <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">
          <rect width="32" height="64" fill="#ff0000"/>
          <rect x="32" width="32" height="64" fill="#0000ff"/>
        </svg>
    """.trimIndent()
    private val frame = Modifier.testTag("svg").size(80.dp).background(Color.Black)

    @Test
    fun nativeMathUsesApplicationSvgFetcherAndDrawsBothColors() {
        val math = MathBlock(
            svgContent = svg, altText = "Math", style = BlockStyle(),
            elementId = null, cfi = null, blockIndex = 0,
        )
        compose.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                RenderNativeMathBlock(math, TextStyle.Default, LocalContext.current.imageLoader, frame)
            }
        }
        awaitPaintedSvg()
    }

    @Test
    fun sharedEpubImageDecodesInlineSvgToBitmapAndDrawsBothColors() {
        val image = SemanticImage(
            path = "data:image/svg+xml;base64," + Base64.encodeToString(svg.encodeToByteArray(), Base64.NO_WRAP),
            altText = "", intrinsicWidth = 64f, intrinsicHeight = 64f,
            style = CssStyle(), elementId = null, cfi = null,
        )
        compose.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                SharedMobileEpubNativeImage(image, frame, decodeMaxWidthPx = 128, decodeMaxHeightPx = 128)
            }
        }
        awaitPaintedSvg()
    }

    private fun awaitPaintedSvg() {
        // The request can finish before the next draw. Wait for visible pixels well inside each rect.
        compose.waitUntil(timeoutMillis = 10_000) {
            val pixels = compose.onNodeWithTag("svg").captureToImage().toPixelMap()
            val left = pixels[pixels.width / 4, pixels.height / 2]
            val right = pixels[3 * pixels.width / 4, pixels.height / 2]
            left.red > 0.8f && left.green < 0.2f && left.blue < 0.2f &&
                right.red < 0.2f && right.green < 0.2f && right.blue > 0.8f
        }
    }
}
