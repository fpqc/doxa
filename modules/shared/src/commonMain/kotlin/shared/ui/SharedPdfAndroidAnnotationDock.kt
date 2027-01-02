package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoNotTouch
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.DockLocation
import io.github.fpqc.doxa.shared.pdf.PdfInkTool
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationHighlighterTools
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationPenTools
import io.github.fpqc.doxa.shared.pdf.isSharedPdfAnnotationDockFullBar
import io.github.fpqc.doxa.shared.pdf.isSharedPdfAnnotationDockSide
import io.github.fpqc.doxa.shared.pdf.isSharedPdfAnnotationEraserActive
import io.github.fpqc.doxa.shared.pdf.isSharedPdfAnnotationHighlighterActive
import io.github.fpqc.doxa.shared.pdf.isSharedPdfAnnotationPenActive
import io.github.fpqc.doxa.shared.pdf.isSharedPdfAnnotationSelectActive
import io.github.fpqc.doxa.shared.pdf.isSharedPdfAnnotationTextActive
import io.github.fpqc.doxa.shared.pdf.resolveSharedPdfAnnotationDockToolClick

/** Both layouts use the same control order. A minimized floating dock has only a restore button. */
@Composable
fun SharedPdfAndroidAnnotationDock(
    selectedTool: PdfInkTool,
    activePenColor: Color,
    activeHighlighterColor: Color,
    onToolClick: (PdfInkTool) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClose: () -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    lastPenTool: PdfInkTool,
    modifier: Modifier = Modifier,
    lastHighlighterTool: PdfInkTool = PdfInkTool.HIGHLIGHTER,
    isSticky: Boolean = false,
    isMinimized: Boolean,
    onToggleMinimize: () -> Unit,
    isStylusOnlyMode: Boolean,
    onToggleStylusOnlyMode: () -> Unit,
    dockLocation: DockLocation = DockLocation.BOTTOM,
) {
    val showFullDock = isSharedPdfAnnotationDockFullBar(isSticky, isMinimized)
    val isVertical = isSharedPdfAnnotationDockSide(dockLocation)

    if (!showFullDock) {
        Surface(
            color = Color(0xFF1E1E1E),
            shape = CircleShape,
            shadowElevation = 8.dp,
            modifier = modifier.size(48.dp),
        ) {
            Box(
                modifier = Modifier.clickable(onClick = onToggleMinimize),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.VisibilityOff,
                    contentDescription = readerString("content_desc_show_dock", "Show dock"),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        return
    }

    val content: @Composable (AnnotationCell) -> Unit = { cell ->
        when (cell) {
            AnnotationCell.CLOSE, AnnotationCell.VISIBILITY, AnnotationCell.STYLUS ->
                DockControls(cell, isMinimized, isStylusOnlyMode, onClose, onToggleMinimize, onToggleStylusOnlyMode)
            AnnotationCell.UNDO, AnnotationCell.REDO ->
                DockHistory(cell, canUndo && !isMinimized, canRedo && !isMinimized, onUndo, onRedo)
            else -> DockTool(
                cell, selectedTool, activePenColor, activeHighlighterColor,
                lastPenTool, lastHighlighterTool, isMinimized, onToolClick,
            )
        }
    }
    if (isVertical) {
        Box(modifier) {
            SharedPdfAnnotationDockWheelContent(dockLocation, isMinimized, isSticky, content)
        }
    } else {
        Surface(
            color = Color(0xFF1E1E1E),
            shape = if (isSticky) RectangleShape else RoundedCornerShape(percent = 50),
            shadowElevation = if (isSticky) 0.dp else 8.dp,
            modifier = modifier.height(56.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                content(AnnotationCell.CLOSE)
                content(AnnotationCell.VISIBILITY)
                Box(
                    modifier = Modifier
                        .height(20.dp)
                        .width(1.dp)
                        .background(Color.White.copy(alpha = 0.2f)),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.graphicsLayer { alpha = if (isMinimized) 0.3f else 1f },
                ) {
                    if (!isMinimized) content(AnnotationCell.STYLUS)
                    content(AnnotationCell.SELECT)
                    content(AnnotationCell.PEN)
                    content(AnnotationCell.HIGHLIGHT)
                    content(AnnotationCell.TEXT)
                    content(AnnotationCell.ERASE)
                }
                content(AnnotationCell.UNDO)
                content(AnnotationCell.REDO)
            }
        }
    }
}

private enum class AnnotationCell { CLOSE, VISIBILITY, STYLUS, SELECT, PEN, HIGHLIGHT, TEXT, ERASE, UNDO, REDO }

@Composable
private fun SharedPdfAnnotationDockWheelContent(
    dockLocation: DockLocation,
    isMinimized: Boolean,
    spinEnabled: Boolean,
    content: @Composable (AnnotationCell) -> Unit,
) {
    val cells = remember(isMinimized) {
        AnnotationCell.entries.filterNot { isMinimized && it == AnnotationCell.STYLUS }
    }
    // Unkeyed so the spin position survives edge flips (e.g. previewing the
    // right edge mid-drag) and minimize toggles.
    var wheelRotation by remember { mutableStateOf(0f) }
    SharedPdfSideWheelDock(
        dockLocation = dockLocation,
        backgroundColor = Color(0xFF1E1E1E),
        rotationDeg = wheelRotation,
        onRotationChange = { wheelRotation = it },
        itemCount = cells.size,
        spinEnabled = spinEnabled,
    ) { index ->
        val cell = cells[index]
        val dimmed = isMinimized && cell in AnnotationCell.SELECT..AnnotationCell.ERASE
        Box(
            modifier = Modifier.graphicsLayer { alpha = if (dimmed) 0.3f else 1f },
            contentAlignment = Alignment.Center,
        ) {
            content(cell)
        }
    }
}

@Composable
private fun DockControls(
    cell: AnnotationCell,
    isMinimized: Boolean,
    isStylusOnlyMode: Boolean,
    onClose: () -> Unit,
    onToggleMinimize: () -> Unit,
    onToggleStylusOnlyMode: () -> Unit,
) {
    when (cell) {
        AnnotationCell.CLOSE -> Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.1f))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = readerString("content_desc_close_edit_mode", "Close edit mode"),
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
        AnnotationCell.VISIBILITY -> {
            val visIcon = if (isMinimized) Icons.Default.VisibilityOff else Icons.Default.Visibility
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleMinimize),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = visIcon,
                    contentDescription = readerString("content_desc_toggle_visibility", "Toggle visibility"),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        AnnotationCell.STYLUS -> {
            val iconVector = if (isStylusOnlyMode) Icons.Default.DoNotTouch else Icons.Default.TouchApp
            val iconTint = if (isStylusOnlyMode) Color(0xFFE57373) else Color.White
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (isStylusOnlyMode) 0.15f else 0f))
                    .clickable(onClick = onToggleStylusOnlyMode),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = iconVector,
                    contentDescription = readerString("content_desc_stylus_only_mode", "Stylus-only mode"),
                    tint = iconTint,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        else -> Unit
    }
}

@Composable
private fun DockTool(
    cell: AnnotationCell,
    selectedTool: PdfInkTool,
    activePenColor: Color,
    activeHighlighterColor: Color,
    lastPenTool: PdfInkTool,
    lastHighlighterTool: PdfInkTool,
    isMinimized: Boolean,
    onToolClick: (PdfInkTool) -> Unit,
) {
    when (cell) {
        AnnotationCell.SELECT -> SharedPdfDockIcon(
            tool = PdfInkTool.SELECT,
            isActive = isSharedPdfAnnotationSelectActive(selectedTool, isMinimized),
            tintColor = if (isMinimized) Color.Gray else Color.White,
            description = readerString("content_desc_select_mode", "Select"),
            sizeDp = 36.dp,
            iconSizeDp = 20.dp,
            onClick = { if (!isMinimized) onToolClick(PdfInkTool.SELECT) },
        )
        AnnotationCell.PEN -> {
            val isPenActive = isSharedPdfAnnotationPenActive(selectedTool, isMinimized)
            SharedPdfDockIcon(
                tool = PdfInkTool.PEN,
                isActive = isPenActive,
                tintColor = if (isMinimized) Color.Gray else activePenColor,
                description = readerString("content_desc_pen", "Pen"),
                sizeDp = 36.dp,
                iconSizeDp = 20.dp,
                onClick = {
                    if (!isMinimized) {
                        onToolClick(
                            resolveSharedPdfAnnotationDockToolClick(
                                selectedTool = selectedTool,
                                clickedGroup = PdfInkTool.PEN,
                                lastPenTool = lastPenTool,
                                lastHighlighterTool = lastHighlighterTool,
                            ),
                        )
                    }
                },
            )
        }
        AnnotationCell.HIGHLIGHT -> {
            val isHighlighterActive = isSharedPdfAnnotationHighlighterActive(selectedTool, isMinimized)
            SharedPdfDockIcon(
                tool = PdfInkTool.HIGHLIGHTER,
                isActive = isHighlighterActive,
                tintColor = if (isMinimized) Color.Gray else activeHighlighterColor.copy(alpha = 1f),
                description = readerString("content_desc_highlighter", "Highlighter"),
                sizeDp = 36.dp,
                iconSizeDp = 20.dp,
                onClick = {
                    if (!isMinimized) {
                        onToolClick(
                            resolveSharedPdfAnnotationDockToolClick(
                                selectedTool = selectedTool,
                                clickedGroup = PdfInkTool.HIGHLIGHTER,
                                lastPenTool = lastPenTool,
                                lastHighlighterTool = lastHighlighterTool,
                            ),
                        )
                    }
                },
            )
        }
        AnnotationCell.TEXT -> SharedPdfDockIcon(
            tool = PdfInkTool.TEXT,
            isActive = isSharedPdfAnnotationTextActive(selectedTool, isMinimized),
            tintColor = if (isMinimized) Color.Gray else Color.White,
            description = readerString("content_desc_text", "Text"),
            sizeDp = 36.dp,
            iconSizeDp = 20.dp,
            onClick = { if (!isMinimized) onToolClick(PdfInkTool.TEXT) },
        )
        AnnotationCell.ERASE -> SharedPdfDockIcon(
            tool = PdfInkTool.ERASER,
            isActive = isSharedPdfAnnotationEraserActive(selectedTool, isMinimized),
            tintColor = if (isMinimized) Color.Gray else Color.White,
            description = readerString("content_desc_eraser", "Eraser"),
            sizeDp = 36.dp,
            iconSizeDp = 20.dp,
            onClick = { if (!isMinimized) onToolClick(PdfInkTool.ERASER) },
        )
        else -> Unit
    }
}

@Composable
private fun DockHistory(
    cell: AnnotationCell, canUndo: Boolean, canRedo: Boolean, onUndo: () -> Unit, onRedo: () -> Unit,
) {
    val undo = cell == AnnotationCell.UNDO
    val enabled = if (undo) canUndo else canRedo
    Box(
        modifier = Modifier.size(36.dp).clip(CircleShape)
            .clickable(enabled = enabled, onClick = if (undo) onUndo else onRedo),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (undo) Icons.AutoMirrored.Filled.Undo else Icons.AutoMirrored.Filled.Redo,
            contentDescription = if (undo) readerString("content_desc_undo", "Undo")
                else readerString("content_desc_redo", "Redo"),
            tint = if (enabled) Color.White else Color.White.copy(alpha = 0.3f),
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun SharedPdfDockIcon(
    tool: PdfInkTool,
    isActive: Boolean,
    tintColor: Color,
    description: String,
    sizeDp: androidx.compose.ui.unit.Dp,
    iconSizeDp: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    val backgroundAlpha = if (isActive) 0.15f else 0f
    Box(
        modifier = Modifier
            .size(sizeDp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = backgroundAlpha))
            .semantics { selected = isActive }
            .testTag("DockItem_$description")
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when (tool) {
            PdfInkTool.TEXT -> SharedPdfAndroidPathIcon(
                pathData = SharedPdfAndroidKeyboardPath,
                tint = tintColor,
                modifier = Modifier.size(iconSizeDp),
            )
            PdfInkTool.ERASER -> SharedPdfAndroidPathIcon(
                pathData = SharedPdfAndroidEraserPath,
                tint = tintColor,
                modifier = Modifier.size(iconSizeDp),
            )
            PdfInkTool.HIGHLIGHTER,
            PdfInkTool.HIGHLIGHTER_ROUND -> SharedPdfAndroidPathIcon(
                pathData = SharedPdfAndroidMarkerPath,
                tint = tintColor,
                modifier = Modifier.size(iconSizeDp),
            )
            PdfInkTool.PEN,
            PdfInkTool.FOUNTAIN_PEN,
            PdfInkTool.PENCIL -> SharedPdfAndroidPathIcon(
                pathData = SharedPdfAndroidPenPath,
                tint = tintColor,
                modifier = Modifier.size(iconSizeDp),
            )
            PdfInkTool.NONE -> SharedPdfAndroidPathIcon(
                pathData = SharedPdfAndroidTouchAppPath,
                tint = tintColor,
                modifier = Modifier.size(iconSizeDp),
            )
            PdfInkTool.SELECT -> SharedPdfAndroidPathIcon(
                pathData = SharedPdfAndroidLassoSelectPath,
                tint = tintColor,
                modifier = Modifier.size(iconSizeDp),
            )
        }
    }
}

internal val SharedPdfAnnotationPenToolsForDock: Set<PdfInkTool>
    get() = SharedPdfAnnotationPenTools

internal val SharedPdfAnnotationHighlighterToolsForDock: Set<PdfInkTool>
    get() = SharedPdfAnnotationHighlighterTools

/**
 * Android-parity tool-settings popup content.
 *
 * Benchmark: `ToolSettingsPopup.kt` — pen / highlighter type selector,
 * thickness + opacity sliders, 6-color palette with long-press spectrum,
 * straight-line switch for highlighters, eraser size preview.
 * Shared rendering lives in [SharedPdfAnnotationToolSettingsPanel]; this
 * wrapper picks the panel from the selected tool like Android does
 * (`isHighlighter` / `isEraser`) so callers don't need the private enum.
 */
@Composable
fun SharedPdfAndroidToolSettingsPopup(
    selectedTool: PdfInkTool,
    selectedColor: Int,
    strokeWidth: Float,
    actualToolConfigs: Map<PdfInkTool, io.github.fpqc.doxa.shared.pdf.PdfToolConfig> = emptyMap(),
    penPalette: List<Int>,
    highlighterPalette: List<Int>,
    onToolSelected: (PdfInkTool) -> Unit,
    onColorSelected: (Int) -> Unit,
    onStrokeWidthChange: (Float) -> Unit,
    onPaletteChange: (List<Int>) -> Unit,
    isHighlighterSnapEnabled: Boolean,
    onHighlighterSnapChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: androidx.compose.ui.unit.Dp? = null,
) {
    val isEraser = selectedTool == PdfInkTool.ERASER
    val isHighlighter = selectedTool in SharedPdfAnnotationHighlighterTools
    val panel = when {
        isEraser -> SharedPdfAnnotationSettingsPanel.ERASER
        isHighlighter -> SharedPdfAnnotationSettingsPanel.HIGHLIGHTER
        else -> SharedPdfAnnotationSettingsPanel.PEN
    }
    val panelTools = when (panel) {
        SharedPdfAnnotationSettingsPanel.PEN -> listOf(
            PdfInkTool.FOUNTAIN_PEN,
            PdfInkTool.PEN,
            PdfInkTool.PENCIL,
        )
        SharedPdfAnnotationSettingsPanel.HIGHLIGHTER -> listOf(
            PdfInkTool.HIGHLIGHTER,
            PdfInkTool.HIGHLIGHTER_ROUND,
        )
        SharedPdfAnnotationSettingsPanel.ERASER -> listOf(PdfInkTool.ERASER)
    }
    Box(modifier = modifier) {
        SharedPdfAnnotationToolSettingsPanel(
            panel = panel,
            tools = panelTools,
            selectedTool = selectedTool,
            selectedColor = selectedColor,
            strokeWidth = strokeWidth,
            toolConfigs = actualToolConfigs,
            penPalette = penPalette,
            highlighterPalette = highlighterPalette,
            onToolSelected = onToolSelected,
            onColorSelected = onColorSelected,
            onStrokeWidthChange = onStrokeWidthChange,
            onPaletteChange = onPaletteChange,
            isHighlighterSnapEnabled = isHighlighterSnapEnabled,
            onHighlighterSnapChange = onHighlighterSnapChange,
            maxHeight = maxHeight,
        )
    }
}
