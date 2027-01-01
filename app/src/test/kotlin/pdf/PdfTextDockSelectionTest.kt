package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.data.CustomFontEntity
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.TextStyleConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PdfTextDockSelectionTest {
    private val defaults = TextStyleConfig(fontName = "Default")
    private val box = PdfTextBox(
        "chosen", 0, Rect.Zero, "text", Color.Black, Color.Transparent, .02f,
        fontName = "Original", identity = null,
    )

    @Test fun openDockObservesFontImportsWithoutReselectingTheBox() = runTest {
        val pane = PdfViewerSurfaceState(this)
        val labels = derivedStateOf { pane.customFonts.map { it.displayName } }
        assertEquals(emptyList<String>(), labels.value)
        pane.customFonts = listOf(CustomFontEntity("id", "New", "new.ttf", "ttf", "/new.ttf", 1L))
        assertEquals(listOf("New"), labels.value)
        pane.customFonts = emptyList()
        assertEquals(emptyList<String>(), labels.value)
    }

    @Test fun sameIdReplacementUpdatesStyleSourceAndLabelWithoutChangingDefaults() {
        val boxes = mutableStateListOf(box)
        val selection = PdfTextDockSelection(boxes, box.id, defaults)
        assertEquals("Original", selection.fontName)
        val replacement = box.copy(fontName = "Updated", fontPath = "/fonts/fallback.ttf", isBold = true)
        boxes[0] = replacement
        assertSame(replacement, selection.box)
        assertEquals("Updated", selection.fontName)
        boxes[0] = replacement.copy(fontName = null)
        assertEquals("fallback", selection.fontName)
        boxes.clear()
        assertNull(selection.box)
        assertNull(selection.fontName)
    }

    @Test fun defaultsOnlyLabelAnUnselectedDock() {
        val boxes = mutableStateListOf(box.copy(fontName = null))
        assertNull(PdfTextDockSelection(boxes, box.id, defaults).fontName)
        assertEquals("Default", PdfTextDockSelection(boxes, null, defaults).fontName)
        val fromPath = defaults.copy(fontName = null, fontPath = "/fonts/Regular.otf")
        assertEquals("Regular", PdfTextDockSelection(boxes, null, fromPath).fontName)
    }
}
