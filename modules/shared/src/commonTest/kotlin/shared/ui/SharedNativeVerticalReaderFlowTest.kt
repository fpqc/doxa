package io.github.fpqc.doxa.shared.ui

import androidx.compose.ui.text.style.TextAlign
import io.github.fpqc.doxa.shared.reader.resolveSharedReaderFontFeatureSettings
import io.github.fpqc.doxa.shared.reader.resolveSharedReaderTextAlign
import io.github.fpqc.doxa.shared.reader.resolvePaginatedReaderTextAlign
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedNativeVerticalReaderFlowTest {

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
