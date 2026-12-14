package com.aryan.reader.paginatedreader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class OverviewTextLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun previewSkipsRegistrationAndRestoresHitTestingAtUnchangedSize() {
        var preview by mutableStateOf(true)
        val text = AnnotatedString("The same lines at the same size")
        val block = ParagraphBlock(content = text, cfi = "test", blockIndex = 0)
        var registrations = 0
        compose.setContent {
            TextWithEmphasis(
                text = text,
                style = TextStyle.Default,
                pageIndex = 0,
                textMeasurer = rememberTextMeasurer(),
                onLinkClick = {},
                onGeneralTap = {},
                block = block,
                highlightRanges = emptyMap(),
                userHighlights = emptyList(),
                activeSelection = null,
                onSelectionChange = {},
                onHighlightClick = { _, _ -> },
                isDarkTheme = false,
                themeBackgroundColor = Color.White,
                themeTextColor = Color.Black,
                isPreview = preview,
                cutoffDiagnosticsEnabled = false,
                onRegisterLayout = { layout, coordinates ->
                    assertTrue(coordinates.isAttached)
                    assertEquals(text.text, layout.layoutInput.text.text)
                    registrations++
                }
            )
        }
        repeat(2) {
            compose.onNodeWithText(text.text).assertIsDisplayed()
            compose.runOnIdle {
                assertEquals(0, registrations)
                preview = false
            }
            compose.runOnIdle {
                assertTrue(registrations > 0)
                registrations = 0
                preview = true
            }
        }
    }
}
