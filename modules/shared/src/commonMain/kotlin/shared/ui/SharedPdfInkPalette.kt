package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.pdf.PdfInkTool
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationDefaults
import io.github.fpqc.doxa.shared.pdf.SharedPdfHighlighterPalette

internal data class PdfPaletteDraft(val colors: List<Int>, val slot: Int) {
    fun edit(color: Color): PdfPaletteDraft {
        val updated = colors.toMutableList()
        updated[slot] = color.copy(alpha = 1f).toArgb()
        return copy(colors = updated)
    }
}

internal fun pdfPaletteColor(argb: Int, selectedColor: Int, highlighter: Boolean): Int =
    if (highlighter) argb.withSharedPdfAnnotationAlpha(Color(selectedColor).alpha) else argb

internal fun pdfInkPaletteColors(isHighlighter: Boolean, colors: List<Int>): List<Int> =
    if (isHighlighter) SharedPdfHighlighterPalette(colors).sanitized().colors
    else colors.ifEmpty { SharedPdfAnnotationDefaults.penPalette }

@Composable
internal fun rememberPdfPaletteDraft(tool: PdfInkTool) =
    remember(tool) { mutableStateOf<PdfPaletteDraft?>(null) }

@Composable
internal fun InkPalette(
    selectedTool: PdfInkTool,
    selectedColor: Int,
    isHighlighter: Boolean,
    penPalette: List<Int>,
    highlighterPalette: List<Int>,
    onColorSelected: (Int) -> Unit,
    onPaletteChange: (List<Int>) -> Unit,
) {
    val colors = if (isHighlighter) highlighterPalette else penPalette
    val activePalette = remember(colors, isHighlighter) { pdfInkPaletteColors(isHighlighter, colors) }
    val selectedPaletteIndex = remember(activePalette, selectedColor, isHighlighter) {
        sharedPdfSettingsSelectedPaletteIndex(
            activePalette = activePalette,
            selectedColor = selectedColor,
            matchRgbOnly = isHighlighter
        )
    }

    // A swatch's color can remain fixed while opacity or other slots change.
    // Keep the gesture alive, but use the current selection and palette at release.
    var draft by rememberPdfPaletteDraft(selectedTool)
    val selectPaletteColor by rememberUpdatedState { argb: Int ->
        onColorSelected(pdfPaletteColor(argb, selectedColor, isHighlighter))
    }
    val openColorPicker by rememberUpdatedState { slot: Int ->
        draft = PdfPaletteDraft(activePalette, slot)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            activePalette
                .take(if (isHighlighter) SharedPdfHighlighterPalette.MaxColors else 6)
                .forEachIndexed { index, argb ->
                    val isSelected = index == selectedPaletteIndex
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(28.dp)
                            // Android benchmark (`ToolSettingsPopup.kt`):
                            // UI tests address palette swatches by index.
                            .testTag("Palette_Item_$index")
                            .pointerInput(selectedTool, isHighlighter, argb, index) {
                                detectTapGestures(
                                    onTap = { selectPaletteColor(argb) },
                                    onLongPress = {
                                        openColorPicker(index)
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(color = Color(argb).copy(alpha = 1f))
                            if (isSelected) {
                                drawCircle(
                                    color = Color.White,
                                    radius = sharedPdfSelectionRingRadius(size.minDimension, 2.dp.toPx()),
                                    style = Stroke(width = 2.dp.toPx())
                                )
                            }
                        }
                    }
                }
        }
        Spacer(Modifier.width(16.dp))
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(28.dp)
                .background(Color.White.copy(alpha = 0.15f))
        )
        Spacer(Modifier.width(16.dp))
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .then(readerColorWheelBackground())
                .clickable {
                    if (selectedPaletteIndex != -1) {
                        openColorPicker(selectedPaletteIndex)
                    }
                }
        )
    }

    val editing = draft ?: return
    key(selectedTool, isHighlighter) {
        val initial = remember(editing.slot) { Color(editing.colors[editing.slot]).copy(alpha = 1f) }
        SharedHsvColorPickerDialog(
            initialColor = initial,
            title = readerString("label_spectrum", "Spectrum"),
            onDismiss = { draft = null },
            onSave = { color ->
                val next = editing.edit(color)
                onPaletteChange(next.colors)
                selectPaletteColor(color.toArgb())
                draft = null
            },
            resetColor = initial,
            stateKey = editing.slot,
            onLiveColorChange = { color ->
                if (draft?.slot == editing.slot) draft = editing.edit(color)
            },
        ) { liveColor ->
            SharedPdfHighlighterPalettePreview(
                colors = editing.colors,
                activeSlot = editing.slot,
                activeColor = liveColor,
                onSlotSelected = { slot -> draft = editing.copy(slot = slot) },
            )
        }
    }
}

internal fun sharedPdfSettingsSelectedPaletteIndex(
    activePalette: List<Int>,
    selectedColor: Int,
    matchRgbOnly: Boolean
): Int {
    return activePalette.indexOfFirst { paletteColor ->
        if (matchRgbOnly) {
            (paletteColor and 0x00FFFFFF) == (selectedColor and 0x00FFFFFF)
        } else {
            paletteColor == selectedColor
        }
    }
}

@Composable
private fun SharedPdfHighlighterPalettePreview(
    colors: List<Int>,
    activeSlot: Int,
    activeColor: Color,
    onSlotSelected: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        colors.forEachIndexed { index, argb ->
            val color = if (index == activeSlot) activeColor else Color(argb).copy(alpha = 1f)
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width = if (index == activeSlot) 3.dp else 1.dp,
                        color = if (index == activeSlot) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                        },
                        shape = CircleShape
                    )
                    .clickable { onSlotSelected(index) },
                contentAlignment = Alignment.Center
            ) {
                if (index == activeSlot) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(
                        text = "${index + 1}",
                        color = if (color.luminance() > 0.5f) Color.Black else Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
