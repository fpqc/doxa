package io.github.fpqc.doxa.paginatedreader.serialization

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import io.github.fpqc.doxa.paginatedreader.FontFamilyMapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.protobuf.ProtoBuf

class FontFamilySerializerTest {
    private val proto = ProtoBuf

    // A list-backed family mirrors what loading a book-embedded @font-face file produces:
    // an instance with no reverse mapping in FontFamilyMapper, which used to trigger
    // encodeNull on an optional ProtoBuf property.
    private val customEmbeddedFamily = FontFamily(listOf(Font(0)))

    @Test
    fun restoredHeadingUsesOnlyTheReopenedBooksFontMap() {
        val writer = proto.withBookFonts(mapOf("Cormorant SC" to customEmbeddedFamily))
        val heading = SpanStyle(fontFamily = customEmbeddedFamily, fontFeatureSettings = "\"smcp\" 1")
        val bytes = writer.encodeToByteArray(SpanStyleSerializer, heading)
        val reopened = proto.withBookFonts(mapOf("Cormorant SC" to customEmbeddedFamily))
        assertEquals(heading, reopened.decodeFromByteArray(SpanStyleSerializer, bytes))
        val other = FontFamily(listOf(Font(1)))
        val differentBook = proto.withBookFonts(mapOf("Cormorant SC" to other))
        assertEquals(other, differentBook.decodeFromByteArray(SpanStyleSerializer, bytes).fontFamily)
        assertNull(proto.decodeFromByteArray(SpanStyleSerializer, bytes).fontFamily)
        val missing = proto.withBookFonts(mapOf("Other" to other))
        assertNull(missing.decodeFromByteArray(SpanStyleSerializer, bytes).fontFamily)
        val generic = SpanStyle(fontFamily = FontFamily.Serif)
        assertEquals(generic, writer.decodeFromByteArray(SpanStyleSerializer,
            writer.encodeToByteArray(SpanStyleSerializer, generic)))
    }

    @Test
    fun genericFamiliesRoundTripThroughProtoBuf() {
        listOf(
            FontFamily.Serif,
            FontFamily.SansSerif,
            FontFamily.Monospace,
            FontFamily.Cursive,
            FontFamily.Default
        ).forEach { family ->
            val bytes = proto.encodeToByteArray(FontFamilySerializer, family)
            assertEquals(family, proto.decodeFromByteArray(FontFamilySerializer, bytes))
        }
    }

    @Test
    fun unmappedCustomFamilyDoesNotThrowAndDegradesToUnspecified() {
        val bytes = proto.encodeToByteArray(FontFamilySerializer, customEmbeddedFamily)
        assertNull(proto.decodeFromByteArray(FontFamilySerializer, bytes))
    }

    @Test
    fun nullFamilyEncodesWithoutEncodeNull() {
        val bytes = proto.encodeToByteArray(FontFamilySerializer, null)
        assertNull(proto.decodeFromByteArray(FontFamilySerializer, bytes))
    }

    @Test
    fun spanStyleWithCustomFamilySurvivesProtoBufRoundTrip() {
        val style = SpanStyle(
            color = androidx.compose.ui.graphics.Color.Red,
            fontFamily = customEmbeddedFamily,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
        )
        val restored = proto.decodeFromByteArray(
            SpanStyleSerializer,
            proto.encodeToByteArray(SpanStyleSerializer, style)
        )
        assertEquals(style.color, restored.color)
        assertEquals(style.fontWeight, restored.fontWeight)
        assertNull(restored.fontFamily)
    }
}
