package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.ui.SharedReaderIcons
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTypographyIconTest {
    @Test fun outlinedAaUsesTheReaderSymbolGrid() {
        val icon = SharedReaderIcons.MatchCase
        assertEquals(24f, icon.defaultWidth.value, 0f)
        assertEquals(960f, icon.viewportHeight, 0f)
        assertEquals(1, icon.root.size)
    }
}
