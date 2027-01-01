package io.github.fpqc.doxa.epubreader

import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.shared.EInkAppearance
import io.github.fpqc.doxa.shared.EInkDisplayProfile
import io.github.fpqc.doxa.shared.EInkPanelType
import io.github.fpqc.doxa.shared.ReaderTheme
import io.github.fpqc.doxa.shared.toEInkGrey
import io.github.fpqc.doxa.shared.ui.DebugMarketingTheme
import org.junit.Assert.*
import org.junit.Test

class EpubPaperTest {
    private val custom = ReaderTheme("mine", "Mine", Color.Red, Color.Blue, true, "texture", true)
    private val paper = EInkDisplayProfile(enabled = true)
    private fun resolve(
        id: String, display: EInkDisplayProfile = EInkDisplayProfile(),
        dark: Boolean = false, marketing: Boolean = false,
    ) = resolveEpubPaper(id, .25f, listOf(custom, custom.copy(id = "system")), marketing, dark, display)

    @Test fun builtInSystemWinsAndMissingThemesFallBackToSystem() {
        for (id in listOf("system", "missing")) {
            val day = resolve(id)
            assertFalse(day.dark)
            assertEquals(Color.White, day.background)
            assertEquals(Color.Black, day.ink)
            val night = resolve(id, dark = true)
            assertTrue(night.dark)
            assertEquals(Color.Black, night.background)
            assertEquals(Color(0xFFCCCCCC), night.ink)
        }
    }

    @Test fun electronicPaperOwnsSystemPolarityAndKeepsFullContrast() {
        assertFalse(resolve("system", paper, dark = true).dark)
        val ink = resolve("system", paper.copy(appearance = EInkAppearance.INK))
        assertTrue(ink.dark)
        assertEquals(Color.Black, ink.background)
        assertEquals(Color.White, ink.ink)
    }

    @Test fun customColoursConvertOnlyOnMonochromeButBothPanelsSuppressTexture() {
        val phone = resolve("mine")
        assertEquals("texture", phone.textureId)
        assertEquals(.75f, phone.textureAlpha)
        val colour = resolve("mine", paper.copy(panel = EInkPanelType.COLOR))
        val mono = resolve("mine", paper)
        for (display in listOf(colour, mono)) {
            assertTrue(display.dark)
            assertNull(display.textureId)
            assertEquals(0f, display.textureAlpha)
        }
        assertEquals(Color.Red, colour.background)
        assertEquals(Color.Blue, colour.ink)
        assertEquals(Color.Red.toEInkGrey(), mono.background)
        assertEquals(Color.Blue.toEInkGrey(), mono.ink)
    }

    @Test fun marketingOverrideReplacesCustomBeforePanelMapping() {
        val marketing = DebugMarketingTheme.readerTheme
        assertEquals(marketing.backgroundColor, resolve("mine", marketing = true).background)
        assertEquals(marketing.textColor.toEInkGrey(), resolve("mine", paper, marketing = true).ink)
    }
}
