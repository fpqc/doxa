package io.github.fpqc.doxa.pdf

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.SystemUiMode

/** The workspace already excludes the navigation bar for a split pane. */
internal fun pdfDragClearancePx(
    density: Density,
    editing: Boolean,
    navBarPx: Int,
    dock: DockLocation,
    minimized: Boolean,
    mode: SystemUiMode,
    showBars: Boolean,
    bottomToolbarEnabled: Boolean,
): Float {
    val toolbar = showBars && !editing && bottomToolbarEnabled
    val navigation = when (mode) {
        SystemUiMode.DEFAULT -> navBarPx
        SystemUiMode.SYNC -> if (toolbar) navBarPx else 0
        SystemUiMode.HIDDEN -> 0
    }
    val reserve = when {
        editing && dock == DockLocation.BOTTOM && !minimized -> PdfMainDockHeight
        editing -> 16.dp
        toolbar -> 56.dp
        else -> 0.dp
    }
    return with(density) { reserve.toPx() } + navigation
}

// Editing the page and actively drawing on it are distinct reader states.
internal fun pdfDragBottomPx(editing: Boolean, imePx: Int, clearancePx: Float): Float =
    if (editing && imePx > 0) imePx.toFloat() else clearancePx

/** Positive motion scrolls down. In a very short viewport the upper zone wins. */
internal fun pdfBoxDragDelta(
    boxY: Float,
    height: Float,
    cameraZoom: Float,
    screenHeight: Float,
    headerHeightPx: Float,
    bottomContentPaddingPx: Float,
): Float {
    val zone = 50f
    // Preserve the existing header plus one header of drag clearance.
    val top = headerHeightPx + headerHeightPx
    val bottom = screenHeight - bottomContentPaddingPx
    val boxBottom = boxY + height * cameraZoom
    return when {
        boxY < top + zone -> -15f * (1f - ((boxY - top) / zone).coerceIn(0f, 1f))
        boxBottom > bottom - zone -> 15f * (1f - ((bottom - boxBottom) / zone).coerceIn(0f, 1f))
        else -> 0f
    }
}
