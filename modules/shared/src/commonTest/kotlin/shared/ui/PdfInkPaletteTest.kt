package io.github.fpqc.doxa.shared.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationDefaults
import io.github.fpqc.doxa.shared.pdf.SharedPdfHighlighterPalette
import kotlin.test.Test
import kotlin.test.assertEquals

class PdfInkPaletteTest {
    @Test
    fun emptyPalettesHaveEditableDefaults() {
        assertEquals(SharedPdfAnnotationDefaults.penPalette, pdfInkPaletteColors(false, emptyList()))
        assertEquals(SharedPdfHighlighterPalette.defaultColors, pdfInkPaletteColors(true, emptyList()))
    }

    @Test
    fun switchingSlotsPreservesDraftButLeavesOriginalPaletteAlone() {
        val palette = listOf(Color.Red.toArgb(), Color.Yellow.toArgb())
        val first = PdfPaletteDraft(palette, 0).edit(Color.Green.copy(alpha = 0.5f))
        val second = first.copy(slot = 1).edit(Color.Blue)
        assertEquals(listOf(Color.Green.toArgb(), Color.Blue.toArgb()), second.colors)
        assertEquals(Color.Yellow.toArgb(), first.colors[1])
        assertEquals(Color.Red.toArgb(), palette[0])
    }

    @Test
    fun highlighterUsesCurrentOpacityWhilePenKeepsSwatchAlpha() {
        val swatch = 0x66224488
        assertEquals(0x33224488, pdfPaletteColor(swatch, 0x33112233, true))
        assertEquals(0x55224488, pdfPaletteColor(swatch, 0x55112233, true))
        assertEquals(swatch, pdfPaletteColor(swatch, 0x55112233, false))
    }
}
