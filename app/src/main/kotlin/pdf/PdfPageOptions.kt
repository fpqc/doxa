package io.github.fpqc.doxa.pdf

import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.shared.HighlightStyle

internal class PdfPageInk(
    val isEditMode: Boolean = false,
    val drawingState: PdfDrawingState? = null,
    val selectedTool: InkType = InkType.PEN,
    val activeToolThickness: Float = 0f,
    val eraserToolThickness: Float = 0f,
    val isStylusOnlyMode: Boolean = false,
    val stylusButtonHovering: Boolean = false,
    val isHighlighterSnapEnabled: Boolean = false,
)

internal class PdfPageActions(
    val onWordSelectedForAiDefinition: (String) -> Unit,
    val onTranslateText: (String) -> Unit,
    val onSearchText: (String) -> Unit,
    val onLinkClicked: (String) -> Unit,
    val onInternalLinkClicked: (Int) -> Unit,
    val onHighlightAdd: (Int, Pair<Int, Int>, String, PdfHighlightColor, HighlightStyle) -> Unit = { _, _, _, _, _ -> },
    val onHighlightUpdate: (String, PdfHighlightColor, HighlightStyle?) -> Unit = { _, _, _ -> },
    val onHighlightDelete: (String) -> Unit = {},
    val onNoteRequested: (String?) -> Unit = {},
    val onTts: (Int, Int) -> Unit = { _, _ -> },
    val customHighlightColors: Map<PdfHighlightColor, Color> = emptyMap(),
    val onPaletteClick: (() -> Unit)? = null,
)

internal class PdfPageBoxes(
    val selectedTextBoxId: String? = null,
    val onTextBoxChange: (PdfTextBox) -> Unit = {},
    val onTextBoxSelect: (String) -> Unit = {},
    val onTextBoxMenuAction: (PdfTextBoxMenuAction) -> Unit = {},
    val textBoxState: PdfViewerTextBoxSurfaceState,
)
