package io.github.fpqc.doxa.shared.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.paginatedreader.BlockStyle
import io.github.fpqc.doxa.shared.reader.resolveSharedReaderFontFeatureSettings
import io.github.fpqc.doxa.shared.reader.resolveSharedReaderTextAlign
import io.github.fpqc.doxa.shared.reader.resolvePaginatedReaderTextAlign
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedNativeVerticalReaderFlowTest {
    @Test
    fun `shared native spacing clamps negative css lengths before Compose padding`() {
        assertEquals(0.dp, (-12).dp.safeDp())
        assertEquals(0.dp, Dp.Unspecified.safeDp())
        assertEquals(8.dp, 8.dp.safeDp())
    }

    @Test
    fun `shared native visibility hides css hidden blocks`() {
        assertEquals(true, BlockStyle(visibility = "hidden").isSharedNativeVisibilityHidden())
        assertEquals(false, BlockStyle(visibility = "visible").isSharedNativeVisibilityHidden())
        assertEquals(false, BlockStyle().isSharedNativeVisibilityHidden())
    }

@Test
    fun `shared native link style makes links visible`() {
        val style = sharedNativeReaderLinkSpanStyle(
            isDarkTheme = false,
            themeBackgroundColor = Color.White,
            themeTextColor = Color.Black
        )

        assertEquals(true, style.color.isSpecified)
        assertEquals(true, style.background.isSpecified)
        assertEquals(true, style.textDecoration?.contains(TextDecoration.Underline))
    }

    @Test
    fun `css justify downgrades unless shared setting explicitly forces alignment`() {
        assertEquals(TextAlign.Left, resolvePaginatedReaderTextAlign(TextAlign.Justify, null))
        assertEquals(TextAlign.Justify, resolvePaginatedReaderTextAlign(TextAlign.Justify, TextAlign.Justify))
        assertEquals(TextAlign.Right, resolvePaginatedReaderTextAlign(TextAlign.Center, TextAlign.Right))
        assertEquals(TextAlign.Center, resolvePaginatedReaderTextAlign(TextAlign.Center, null))
        assertEquals(
            TextAlign.Left,
            resolveSharedReaderTextAlign(
                cssTextAlign = TextAlign.Justify,
                fallbackTextAlign = TextAlign.Start
            )
        )
        assertEquals(
            TextAlign.Justify,
            resolveSharedReaderTextAlign(
                cssTextAlign = TextAlign.Justify,
                fallbackTextAlign = TextAlign.Justify
            )
        )
        assertEquals(
            TextAlign.Right,
            resolveSharedReaderTextAlign(
                cssTextAlign = TextAlign.Center,
                fallbackTextAlign = TextAlign.Right
            )
        )
        assertEquals(
            TextAlign.Left,
            resolveSharedReaderTextAlign(
                cssTextAlign = TextAlign.Center,
                fallbackTextAlign = TextAlign.Left
            )
        )
    }

    @Test
    fun `css numeric font variants map to shared native font features`() {
        assertEquals(
            """"tnum" on, "zero" on""",
            resolveSharedReaderFontFeatureSettings(
                existingSettings = null,
                fontVariantNumeric = "tabular-nums slashed-zero"
            )
        )
        assertEquals(
            """"smcp" on, "onum" on, "pnum" on""",
            resolveSharedReaderFontFeatureSettings(
                existingSettings = """"smcp" on""",
                fontVariantNumeric = "oldstyle-nums proportional-nums"
            )
        )
    }
}
