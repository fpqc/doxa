package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.shared.HighlightColor
import io.github.fpqc.doxa.shared.UserHighlight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WrappedHighlightTest {
    @get:Rule val ui = createComposeRule()

    @Test fun tapOpensOnlyTheMarkedCopyAfterALineBreak() {
        val content = "several words on the first line before marked"
        val first = ParagraphBlock(AnnotatedString(content), blockIndex = 6)
        val block = WrappingContentBlock(
            ImageBlock("", null, 30f, 25f, blockIndex = 5),
            listOf(first, first.copy(blockIndex = 7)), blockIndex = 8
        )
        val saved = UserHighlight("saved", "test", "marked", HighlightColor.RED, 0)
        val page = PaginatedPageHighlights(listOf(saved),
            mapOf(saved.id to mapOf(7 to listOf(content.indexOf("marked") until content.length))))
        var clicked: String? = null
        ui.setContent {
            Box(Modifier.width(180.dp).background(Color.White).testTag("wrapped")) {
                WrappingContentLayout(
                    block = block, pageHighlights = page, onHighlightClick = { h, _ -> clicked = h.id },
                    textStyle = TextStyle(color = Color.Black, fontSize = 16.sp),
                    imageSizeMultiplier = 1f, hideImages = true, searchMark = null, ttsHighlightInfo = null,
                    searchHighlightColor = Color.Transparent, ttsHighlightColor = Color.Transparent,
                    isDarkTheme = false, themeBackgroundColor = Color.White, themeTextColor = Color.Black,
                    onLinkClick = {}, onGeneralTap = {}
                )
            }
        }
        val node = ui.onNodeWithTag("wrapped")
        val image = node.captureToImage().toPixelMap()
        val pixels = mutableListOf<Offset>()
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val color = image[x, y]
            if (color.red - color.green > .12f) pixels.add(Offset(x.toFloat(), y.toFloat()))
        }
        assertTrue("missing highlight", pixels.size > 20)
        assertTrue("duplicate painted in first paragraph", pixels.all { it.y >= image.height / 2 })
        val target = pixels[pixels.size / 2]
        node.performTouchInput { click(target.copy(y = target.y - image.height / 2f)) }
        ui.runOnIdle { assertEquals(null, clicked) }
        node.performTouchInput { click(target) }
        ui.runOnIdle { assertEquals(saved.id, clicked) }
    }
}
