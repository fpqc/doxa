package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ReaderHighlightPalette
import io.github.fpqc.doxa.shared.ReaderTool
import io.github.fpqc.doxa.shared.ReaderToolbarPreferences

/**
 * Highlight palette editor for the reader's four ARGB slots.
 */
@Composable
fun SharedReaderHighlightPaletteDialog(
    palette: ReaderHighlightPalette,
    onDismiss: () -> Unit,
    onSave: (ReaderHighlightPalette) -> Unit,
    modifier: Modifier = Modifier,
    initialSelection: Int = 0,
    maxDialogHeight: Dp = 600.dp
) {
    SharedHighlightPaletteSlotDialog(
        title = readerString("highlight_customize_title", "Customize palette"),
        slots = palette.sanitized().colors.map { Color(it) },
        defaultSlots = ReaderHighlightPalette.defaultColors.map { Color(it) },
        initialSelection = initialSelection,
        maxDialogHeight = maxDialogHeight,
        onSave = { saved ->
            onSave(
                palette.sanitized().let { base ->
                    saved.foldIndexed(base) { index, acc, color -> acc.withColorAt(index, color.toArgb()) }
                }
            )
        },
        onDismiss = onDismiss,
        modifier = modifier
    )
}

@Composable
/**
 * Spectrum swatch that opens the highlight palette editor. The single implementation:
 * the PDF selection overlay, the EPUB library sheets, reader navigation and search chrome all
 * use it, and Android's reader WebView used to keep a byte-identical local copy.
 * [readerColorWheelBackground] decides how it is drawn, so an e-ink panel gets an outlined
 * neutral swatch instead of a rainbow it cannot display.
 */
fun SharedReaderHighlightPaletteSpectrumButton(
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .then(readerColorWheelBackground())
            .clickable(onClick = onClick)
    )
}

internal fun Float.formatTwoDecimals(): String {
    val scaled = (this * 100).toInt()
    return "${scaled / 100}.${(scaled % 100).toString().padStart(2, '0')}"
}

internal fun ReaderToolbarPreferences.moveTool(tool: ReaderTool, delta: Int): ReaderToolbarPreferences {
    val order = sanitized().toolOrder.toMutableList()
    val index = order.indexOf(tool)
    if (index < 0) return this
    val target = (index + delta).coerceIn(0, order.lastIndex)
    if (index == target) return this
    val moved = order.removeAt(index)
    order.add(target, moved)
    return withToolOrder(order)
}

internal fun Long.toComposeColor(): Color {
    val value = this and 0xFFFFFFFFL
    val alpha = ((value shr 24) and 0xFF) / 255f
    val red = ((value shr 16) and 0xFF) / 255f
    val green = ((value shr 8) and 0xFF) / 255f
    val blue = (value and 0xFF) / 255f
    return Color(red = red, green = green, blue = blue, alpha = alpha.takeIf { it > 0f } ?: 1f)
}
