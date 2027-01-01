package io.github.fpqc.doxa.shared.reader

import io.github.fpqc.doxa.shared.SharedNativePaginationBaseFontSizeSp
import kotlin.test.Test
import kotlin.test.assertEquals

class MeasurementBaseStyleParityTest {
    @Test
    fun `typographic overrides are empty until the reader leaves a neutral value`() {
        val neutral = ReaderSettings(fontSize = SharedNativePaginationBaseFontSizeSp.toInt())
        assertEquals(ReaderTypographicOverrides(), neutral.readerTypographicOverrides())
        assertEquals(null, neutral.readerFontFamilyOverride())

        // Each control is independent: moving one leaves every other preference empty.
        assertEquals(
            ReaderTypographicOverrides(lineSpacing = 1.9f),
            neutral.copy(lineSpacing = 1.9f).readerTypographicOverrides()
        )
        assertEquals(
            ReaderTypographicOverrides(paragraphSpacing = 2.5f),
            neutral.copy(paragraphSpacing = 2.5f).readerTypographicOverrides()
        )
        assertEquals(
            ReaderTypographicOverrides(textAlign = SharedReaderTextAlign.JUSTIFY),
            neutral.copy(textAlign = SharedReaderTextAlign.JUSTIFY).readerTypographicOverrides()
        )
        assertEquals(
            ReaderTypographicOverrides(fontWeight = 700),
            neutral.copy(fontWeight = 700).readerTypographicOverrides()
        )
        assertEquals(
            ReaderTypographicOverrides(letterSpacing = -0.02f),
            neutral.copy(letterSpacing = -0.02f).readerTypographicOverrides()
        )
        assertEquals(
            ReaderTypographicOverrides(imageScale = 1.6f),
            neutral.copy(imageScale = 1.6f).readerTypographicOverrides()
        )

        // "Original" is the book's own face, so it is not a choice; a named or custom font is.
        assertEquals(null, neutral.copy(fontFamily = "Original").readerFontFamilyOverride())
        assertEquals("Lora", neutral.copy(fontFamily = "Lora").readerTypographyLayer().fontFamily)
        assertEquals("Lora", neutral.copy(fontFamily = "Lora").readerTypographicOverrides().fontFamily)
    }
}
