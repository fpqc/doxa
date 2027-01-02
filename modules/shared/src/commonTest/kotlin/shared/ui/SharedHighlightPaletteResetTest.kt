package io.github.fpqc.doxa.shared.ui

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedHighlightPaletteResetTest {
    @Test fun resetUsesTheStockColorOfTheActiveSlot() {
        val stock = listOf(Color.Red, Color.Blue)
        assertEquals(Color.Blue, paletteResetColor(stock, 1))
        assertEquals(Color.Red, paletteResetColor(stock, 3))
        assertEquals(Color.White, paletteResetColor(emptyList(), 1))
    }
}
