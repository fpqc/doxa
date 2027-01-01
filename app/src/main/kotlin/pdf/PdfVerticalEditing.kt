/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
// PdfVerticalReader.kt
@file:Suppress("COMPOSE_APPLIER_CALL_MISMATCH", "VariableNeverRead")

package io.github.fpqc.doxa.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.zIndex
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

internal class PdfVerticalInk {
    var globalEraserPosition by mutableStateOf<Offset?>(null)
    var isStylusEraserOverride by mutableStateOf(false)
    // In-progress SELECT lasso in document px (null when idle).
    var selectLassoDocPoints by mutableStateOf<List<Offset>?>(null)
    // Measured size of the floating selection edit bar, so it can be kept
    // fully on-screen when the selection sits near a screen edge.
    var editBarSizePx by mutableStateOf(IntSize.Zero)
}

internal class PdfVerticalBoxDrag {
    var draggingBoxId by mutableStateOf<String?>(null)
        private set
    var draggingBoxOffset by mutableStateOf(Offset.Zero)
    var draggingBoxSize by mutableStateOf(Size.Zero)
    var draggingBoxPageHeight by mutableFloatStateOf(0f)
    private var settling: Job? = null

    fun begin(id: String) {
        cancel()
        draggingBoxId = id
    }

    fun cancel() {
        val previous = settling
        settling = null
        draggingBoxId = null
        previous?.cancel()
    }

    // A new gesture can begin even on the same box before the old snap animation ends.
    fun finish(scope: CoroutineScope, drop: suspend (String) -> Unit) {
        val id = draggingBoxId ?: return
        if (settling != null) return
        val task = scope.launch { drop(id) }
        settling = task
        task.invokeOnCompletion {
            if (settling === task) {
                settling = null
                draggingBoxId = null
            }
        }
    }
}

@Composable
internal fun PdfVerticalCamera.KeepDraggedBoxVisible(
    dragClearancePx: Float,
    reserveDragKeyboard: Boolean,
    drag: PdfVerticalBoxDrag,
    imeBottom: Int,
    fullPagePositions: List<PdfVerticalPagePosition>,
) {
    val dragBottomPx = pdfDragBottomPx(reserveDragKeyboard, imeBottom, dragClearancePx)
    LaunchedEffect(
        drag.draggingBoxId,
        drag.draggingBoxOffset,
        screenHeight,
        fullPagePositions,
        dragBottomPx,
        headerHeightPx
    ) {
        if (drag.draggingBoxId != null) {
            while (isActive) {
                val scrollDelta = pdfBoxDragDelta(
                    drag.draggingBoxOffset.y, drag.draggingBoxSize.height, cameraZoom,
                    screenHeight, headerHeightPx, dragBottomPx,
                )
                if (abs(scrollDelta) > 0.1f) {
                    val currentY = cameraPanY
                    val newPanY = currentY - scrollDelta

                    val zoomedDocHeight = totalDocHeight * cameraZoom
                    val minPanY =
                        (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(
                            headerHeightPx
                        )

                    val finalPanY = newPanY.coerceIn(minPanY, headerHeightPx)
                    panYAnimatable.snapTo(finalPanY)
                    commitRenderedCamera(cameraZoom, cameraPanX, finalPanY)
                }
                delay(16)
            }
        }
    }
}

@Composable
internal fun BoxScope.VerticalEditingOverlay(
    camera: PdfVerticalCamera,
    isEditMode: Boolean,
    allAnnotations: () -> Map<Int, List<PdfAnnotation>>,
    selectedTool: InkType,
    textBoxes: List<PdfTextBox>,
    activeToolThickness: Float,
    eraserToolThickness: Float,
    inkSelection: PdfInkSelection,
    isSelectionTransformActive: Boolean,
    onSelectionDelete: () -> Unit,
    onSelectionDuplicate: () -> Unit,
    onSelectionColorLive: (androidx.compose.ui.graphics.Color) -> Unit,
    onSelectionStyleReverted: () -> Unit,
    onSelectionPaletteChange: (List<androidx.compose.ui.graphics.Color>) -> Unit,
    onSelectionThickness: (Float) -> Unit,
    onSelectionThicknessFinished: () -> Unit,
    selectionEditColor: androidx.compose.ui.graphics.Color?,
    selectionEditThickness: Float,
    selectionThicknessRange: ClosedFloatingPointRange<Float>,
    selectionPalette: List<androidx.compose.ui.graphics.Color>,
    ink: PdfVerticalInk,
    drag: PdfVerticalBoxDrag,
    isDarkMode: Boolean,
    density: Density,
    layoutInfo: List<PdfPageLayout>,
) = with(camera) {
    val eraserPosition = ink.globalEraserPosition
    if (isEditMode && (selectedTool == InkType.ERASER || ink.isStylusEraserOverride) && eraserPosition != null) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val eraserStrokeWidth = resolveEraserStrokeWidth(
                ink.isStylusEraserOverride,
                activeToolThickness,
                eraserToolThickness
            )
            val radiusPx = if (eraserStrokeWidth > 0f) {
                eraserStrokeWidth * screenWidth * cameraZoom
            } else {
                8.dp.toPx()
            }

            drawCircle(color = Color.White.copy(alpha = 0.3f), radius = radiusPx, center = eraserPosition)

            drawCircle(
                color = Color.Black,
                radius = radiusPx,
                center = eraserPosition,
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }

    if (drag.draggingBoxId != null) {
        val draggedBox = textBoxes.find { it.id == drag.draggingBoxId }
        if (draggedBox != null) {
            val currentBoxHeight = drag.draggingBoxSize.height
            val fontScaleRatio =
                if (currentBoxHeight > 0) drag.draggingBoxPageHeight / currentBoxHeight else 1f

            val currentZoom = cameraZoom
            val boxBottomY = drag.draggingBoxOffset.y + (drag.draggingBoxSize.height * currentZoom)
            val spaceBelow = screenHeight - boxBottomY
            val overlayHandlePos =
                if (spaceBelow < with(density) { 60.dp.toPx() }) HandlePosition.TOP else HandlePosition.BOTTOM

            Box(modifier = Modifier
                .offset {
                    IntOffset(
                        drag.draggingBoxOffset.x.roundToInt(), drag.draggingBoxOffset.y.roundToInt()
                    )
                }
                .graphicsLayer {
                    scaleX = currentZoom
                    scaleY = currentZoom
                    transformOrigin = TransformOrigin(0f, 0f)
                }
                .zIndex(100f)) {
                ResizableTextBox(
                    box = draggedBox.copy(
                        relativeBounds = Rect(0f, 0f, 1f, 1f),
                        fontSize = draggedBox.fontSize * fontScaleRatio
                    ),
                    isSelected = true,
                    isEditMode = false,
                    isDarkMode = isDarkMode,
                    pageWidthPx = drag.draggingBoxSize.width,
                    pageHeightPx = drag.draggingBoxSize.height,
                    scale = currentZoom,
                    handlePosition = overlayHandlePos,
                    onBoundsChanged = {},
                    onTextChanged = { _, _ -> },
                    onSelect = {},
                    onDragStart = {},
                    onDrag = { _, _ -> },
                    onDragEnd = {})
            }
        }
    }

    // Ink selection floating edit bar (SELECT tool only, hidden mid-gesture
    // and whenever annotation mode is off).
    if (isEditMode && selectedTool == InkType.SELECT && !inkSelection.isEmpty &&
        ink.selectLassoDocPoints == null && !isSelectionTransformActive
    ) {
        val editPageIndex = inkSelection.pageIndex
        val editPage = layoutInfo.firstOrNull { it.index == editPageIndex }
        val editSelected = if (editPageIndex == null) {
            emptyList()
        } else {
            (allAnnotations()[editPageIndex] ?: emptyList())
                .filter { it.id in inkSelection.selectedIds }
        }
        val editBounds = if (editSelected.isNotEmpty()) {
            pdfSelectionUnionBounds(editSelected)
        } else {
            null
        }
        if (editPage != null && editBounds != null) {
            val zoom = cameraZoom
            val screenLeft = editBounds.left * editPage.width * zoom + cameraPanX
            val screenRight = editBounds.right * editPage.width * zoom + cameraPanX
            val screenTop =
                (editPage.y + editBounds.top * editPage.height) * zoom + cameraPanY
            val screenBottom =
                (editPage.y + editBounds.bottom * editPage.height) * zoom + cameraPanY
            // Keep clear of the rotate handle floating above the box.
            val aboveY = screenTop - with(density) { 108.dp.toPx() }
            val preferredTopY = if (aboveY > headerHeightPx) {
                aboveY
            } else {
                screenBottom + with(density) { 12.dp.toPx() }
            }
            // Keep the whole bar on-screen: clamp horizontally by the
            // measured bar width and vertically by the measured height.
            // (First frame measures at Zero size; the clamp tightens on
            // the remeasure pass.)
            val edgeMarginPx = with(density) { 8.dp.toPx() }
            val halfScreen = screenWidth / 2f
            val maxShift =
                (halfScreen - ink.editBarSizePx.width / 2f - edgeMarginPx)
                    .coerceAtLeast(0f)
            val xShift = (((screenLeft + screenRight) / 2f) - halfScreen)
                .coerceIn(-maxShift, maxShift)
            val topMin = headerHeightPx + edgeMarginPx
            val topMax = (screenHeight - ink.editBarSizePx.height - edgeMarginPx)
                .coerceAtLeast(topMin)
            val barTopY = preferredTopY.coerceIn(topMin, topMax)
            Box(modifier = Modifier.fillMaxSize()) {
                PdfInkSelectionEditBar(
                    selectedColor = selectionEditColor,
                    selectionPalette = selectionPalette,
                    onPaletteChange = onSelectionPaletteChange,
                    onColorLive = onSelectionColorLive,
                    onColorReverted = onSelectionStyleReverted,
                    thickness = selectionEditThickness,
                    thicknessRange = selectionThicknessRange,
                    onThicknessChange = onSelectionThickness,
                    onThicknessChangeFinished = onSelectionThicknessFinished,
                    canDuplicate = editSelected.isNotEmpty(),
                    onDuplicate = onSelectionDuplicate,
                    onDelete = onSelectionDelete,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .onSizeChanged { ink.editBarSizePx = it }
                        .offset {
                            IntOffset(
                                xShift.roundToInt(),
                                barTopY.roundToInt(),
                            )
                        }
                        .widthIn(max = with(density) { (screenWidth - 16.dp.toPx()).toDp() }),
                )
            }
        }
    }
}
