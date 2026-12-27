package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.imageLoader
import io.github.fpqc.doxa.shared.HighlightColor
import io.github.fpqc.doxa.shared.UserHighlight
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** #665: a styled caption wraps a list. Only the second item owns the annotation. */
class NestedHighlightTest {
    @get:Rule val ui = createComposeRule()

    @Test fun paginatedListInsideCaption() = verify(false)
    @Test fun continuousListInsideCaption() = verify(true)

    private fun verify(continuous: Boolean) {
        val item = ListItemBlock(AnnotatedString("Item [22] marked"), "•", style = BlockStyle(), blockIndex = 7)
        val list = FlexContainerBlock(listOf(item.copy(blockIndex = 6), item), blockIndex = 8)
        val caption = FlexContainerBlock(listOf(list), blockIndex = 9)
        val mark = UserHighlight("saved", "test", "marked", HighlightColor.RED, 0)
        val scope = PaginatedPageHighlights(listOf(mark), mapOf(mark.id to mapOf(7 to listOf(10..15))))
        ui.setContent {
            Box(Modifier.width(270.dp).background(Color.White).testTag("content")) {
                if (continuous) {
                    NativeVerticalContentBlock(
                        block = caption,
                        pageIndex = 0, textStyle = TextStyle(color = Color.Black, fontSize = 16.sp),
                        imageSizeMultiplier = 1f, searchMark = null, searchHighlightColor = Color.Transparent,
                        ttsHighlightInfo = null, ttsHighlightColor = Color.Transparent,
                        textMeasurer = rememberTextMeasurer(), onLinkClickCallback = {}, onGeneralTapCallback = {},
                        pageHighlights = scope,
                        activeSelection = null, onSelectionChange = {}, onHighlightClick = { _, _ -> },
                        isDarkTheme = false, themeBackgroundColor = Color.White, themeTextColor = Color.Black,
                        blockLayoutMap = mutableMapOf(), density = LocalDensity.current, imageLoader = LocalContext.current.imageLoader
                    )
                } else {
                    RenderFlexChildBlock(
                        childBlock = list,
                        pageIndex = 0, textStyle = TextStyle(color = Color.Black, fontSize = 16.sp),
                        imageSizeMultiplier = 1f, searchMark = null, searchHighlightColor = Color.Transparent,
                        ttsHighlightInfo = null, ttsHighlightColor = Color.Transparent,
                        textMeasurer = rememberTextMeasurer(), onLinkClickCallback = {}, onGeneralTapCallback = {},
                        pageHighlights = scope,
                        activeSelection = null, onSelectionChange = {}, onHighlightClick = { _, _ -> },
                        isDarkTheme = false, themeBackgroundColor = Color.White, themeTextColor = Color.Black,
                        blockLayoutMap = mutableMapOf(), density = LocalDensity.current, imageLoader = LocalContext.current.imageLoader
                    )
                }
            }
        }
        val image = ui.onNodeWithTag("content").captureToImage().toPixelMap()
        val counts = IntArray(2)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val c = image[x, y]
            if (c.red - c.green > .12f) counts[2 * y / image.height]++
        }
        assertTrue("unmarked sibling: ${counts[0]}", counts[0] == 0)
        assertTrue("marked item: ${counts[1]}", counts[1] > 20)
    }
}
