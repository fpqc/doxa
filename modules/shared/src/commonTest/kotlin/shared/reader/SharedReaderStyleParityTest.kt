package io.github.fpqc.doxa.shared.reader

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.paginatedreader.lineHeightWithRubyReserve
import io.github.fpqc.doxa.paginatedreader.resolveReaderBlockFontFamily
import io.github.fpqc.doxa.paginatedreader.resolveReaderBlockFontWeight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SharedReaderStyleParityTest {
    @Test
    fun `block weight prefers css over user weight`() {
        assertEquals(
            FontWeight.Bold,
            resolveReaderBlockFontWeight(FontWeight.Bold, FontWeight(300), isHeader = false)
        )
        assertEquals(
            FontWeight(600),
            resolveReaderBlockFontWeight(FontWeight(600), FontWeight(300), isHeader = true)
        )
    }

    @Test
    fun `block weight falls back to user weight for body and bold for headers`() {
        assertEquals(
            FontWeight(300),
            resolveReaderBlockFontWeight(null, FontWeight(300), isHeader = false)
        )
        assertEquals(
            FontWeight.Bold,
            resolveReaderBlockFontWeight(null, FontWeight(300), isHeader = true)
        )
        assertNull(resolveReaderBlockFontWeight(null, null, isHeader = false))
    }

    @Test
    fun `block family prefers picked reader typeface except monospace`() {
        assertEquals(FontFamily.Serif, resolveReaderBlockFontFamily(FontFamily.Serif, FontFamily.Default))
        assertEquals(FontFamily.SansSerif, resolveReaderBlockFontFamily(FontFamily.Serif, FontFamily.SansSerif))
        assertEquals(FontFamily.Monospace, resolveReaderBlockFontFamily(FontFamily.Monospace, FontFamily.SansSerif))
        assertEquals(FontFamily.Default, resolveReaderBlockFontFamily(null, FontFamily.Default))
        assertEquals(FontFamily.SansSerif, resolveReaderBlockFontFamily(null, FontFamily.SansSerif))
    }

    @Test
    fun `ruby reserve grows vertical leading only`() {
        assertEquals(30.sp, lineHeightWithRubyReserve(30.sp, 20.sp, hasRuby = true, isVertical = false))
        assertEquals(30.sp, lineHeightWithRubyReserve(30.sp, 20.sp, hasRuby = false, isVertical = true))
        assertEquals(31.sp, lineHeightWithRubyReserve(30.sp, 20.sp, hasRuby = true, isVertical = true))
    }
}
