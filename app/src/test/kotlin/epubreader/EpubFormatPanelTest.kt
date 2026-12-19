package io.github.fpqc.doxa.epubreader

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EpubFormatPanelTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val format = EpubReaderFormatState(context, "book", false)

    @Test fun builtInSelectionReplacesImportedPathWithoutChangingSize() {
        format.currentFontSizeEm = 1.25f
        format.selectFont(ReaderFont.ORIGINAL, "custom.otf")
        assertEquals("custom.otf", format.currentCustomFontPath)
        format.selectFont(ReaderFont.LORA, null)
        assertEquals(ReaderFont.LORA, format.currentFontFamily)
        assertNull(format.currentCustomFontPath)
        assertEquals(1.25f, format.currentFontSizeEm)
    }

    @Test fun resetRestoresAllTwelveFields() {
        format.selectFont(ReaderFont.ORIGINAL, "custom.ttf")
        format.currentTextAlign = ReaderTextAlign.JUSTIFY
        format.currentLineHeight = 1.4f
        format.currentImageSize = 1.3f
        format.currentParagraphGap = 2f
        format.currentFontSizeEm = 1.25f
        format.currentVerticalMargin = 0f
        format.currentHorizontalMargin = 0f
        format.currentFontWeight = 200
        format.currentLetterSpacing = 0.05f
        format.currentSpreadGapDp = 40f
        format.reset()
        assertNull(format.currentCustomFontPath)
        assertEquals(ReaderFont.ORIGINAL, format.currentFontFamily)
        assertEquals(ReaderTextAlign.DEFAULT, format.currentTextAlign)
        assertEquals(DEFAULT_LINE_HEIGHT_VAL, format.currentLineHeight)
        assertEquals(DEFAULT_IMAGE_SIZE_VAL, format.currentImageSize)
        assertEquals(DEFAULT_PARAGRAPH_GAP_VAL, format.currentParagraphGap)
        assertEquals(DEFAULT_FONT_SIZE_VAL, format.currentFontSizeEm)
        assertEquals(DEFAULT_VERTICAL_MARGIN_VAL, format.currentVerticalMargin)
        assertEquals(DEFAULT_HORIZONTAL_MARGIN_VAL, format.currentHorizontalMargin)
        assertEquals(DEFAULT_FONT_WEIGHT_VAL, format.currentFontWeight)
        assertEquals(DEFAULT_LETTER_SPACING_VAL, format.currentLetterSpacing)
        assertEquals(DEFAULT_SPREAD_GAP_DP_VAL, format.currentSpreadGapDp)
        format.selectFont(ReaderFont.LATO, null)
        format.reset()
        assertEquals(ReaderFont.ORIGINAL, format.currentFontFamily)
    }
}
