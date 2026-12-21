package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.shared.HighlightColor
import io.github.fpqc.doxa.shared.UserHighlight
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ParagraphGestureTest {
    private enum class Content { Plain, Highlight, Link }

    @get:Rule val rule = createComposeRule()

    @Test fun plainTextSelectionHighlightsAndLinksSurviveContentChanges() {
        val mode = mutableStateOf(Content.Plain)
        val highlight = UserHighlight(id = "h", cfi = "/4/0", text = "beta",
            color = HighlightColor.YELLOW, chapterIndex = 0)
        var selected = ""
        var taps = 0
        var clicked = ""
        var link = ""
        lateinit var layout: TextLayoutResult
        rule.setContent {
            val measurer = rememberTextMeasurer()
            val step = mode.value
            val text = buildAnnotatedString {
                append("Alpha beta gamma. A second line of text.")
                if (step == Content.Link) addStringAnnotation("URL", "chapter.xhtml#target", 6, 10)
            }
            TextWithEmphasis(
                text = text, modifier = Modifier.testTag("paragraph").width(260.dp).background(Color.White),
                style = TextStyle(fontSize = 22.sp, color = Color.Black), pageIndex = 3,
                textMeasurer = measurer, onLinkClick = { link = it }, onGeneralTap = { taps++ },
                block = ParagraphBlock(content = text, cfi = "/4/0", blockIndex = 0),
                highlightRanges = if (step == Content.Highlight) mapOf("h" to listOf(6..9)) else emptyMap(),
                userHighlights = if (step == Content.Highlight) listOf(highlight) else emptyList(),
                activeSelection = null, onSelectionChange = { selected = it?.text.orEmpty() },
                onHighlightClick = { h, _ -> clicked = h.id }, isDarkTheme = false,
                themeBackgroundColor = Color.White, themeTextColor = Color.Black,
                cutoffDiagnosticsEnabled = false,
                onRegisterLayout = { result, _ -> layout = result }
            )
        }
        val node = rule.onNodeWithTag("paragraph")
        fun frame(step: Content): android.graphics.Bitmap {
            rule.runOnIdle { mode.value = step }
            rule.waitForIdle()
            return node.captureToImage().asAndroidBitmap()
        }
        val original = frame(Content.Plain)
        val pos = layout.getBoundingBox(7).center
        node.performTouchInput { click(pos) }
        rule.runOnIdle { assertEquals(1, taps) }
        node.performTouchInput { longClick(pos) }
        rule.runOnIdle { assertEquals("beta", selected) }
        assertFalse("highlight visible", original.sameAs(frame(Content.Highlight)))
        node.performTouchInput { click(pos) }
        rule.runOnIdle { assertEquals("h", clicked) }
        frame(Content.Link)
        node.performTouchInput { click(pos) }
        rule.runOnIdle {
            assertEquals("chapter.xhtml#target", link)
            assertEquals(1, taps)
        }
        assertTrue(original.sameAs(frame(Content.Plain)))
        node.performTouchInput { click(pos) }
        rule.runOnIdle { assertEquals(2, taps) }
    }
}
