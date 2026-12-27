package io.github.fpqc.doxa.paginatedreader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ParagraphInkTest {
    @get:Rule val ui = createComposeRule()

    @Test fun bookAndReaderGrayRenderIdenticalAntialiasedEdges() {
        val gray = Color(0xFFCCCCCC)
        val bookColor = mutableStateOf(false)
        val text = "At the men’s end of the table"
        val styled = buildAnnotatedString {
            append(text)
            addStyle(SpanStyle(color = gray), 0, length)
        }
        ui.setContent {
            val base = if (bookColor.value) Color.White else gray
            Box(Modifier.background(Color.Black).width(240.dp).testTag("line")) {
                LinkAwareText(
                    text = if (bookColor.value) styled else AnnotatedString(text),
                    style = TextStyle(color = base, fontSize = 20.sp),
                    isDarkTheme = true, themeBackgroundColor = Color.Black, themeTextColor = base,
                    onLinkClick = {}, onGeneralTap = {}
                )
            }
        }
        val line = ui.onNodeWithTag("line")
        val reference = line.captureToImage().toPixelMap()
        ui.runOnIdle { bookColor.value = true }
        val actual = line.captureToImage().toPixelMap()
        assertEquals(reference.width, actual.width)
        assertEquals(reference.height, actual.height)
        var edges = 0
        var different = 0
        for (y in 0 until actual.height) for (x in 0 until actual.width) {
            val expected = reference[x, y].toArgb()
            if ((expected and 255) in 1..203) edges++
            if (actual[x, y].toArgb() != expected) different++
        }
        assertTrue("no antialiased text", edges > 100)
        assertEquals("different pixels", 0, different)
    }
}
