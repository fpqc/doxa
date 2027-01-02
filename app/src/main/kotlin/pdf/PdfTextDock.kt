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

package io.github.fpqc.doxa.pdf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import io.github.fpqc.doxa.epubreader.SystemUiMode
import io.github.fpqc.doxa.pdf.data.TextStyleConfig
import io.github.fpqc.doxa.shared.afterEdit
import io.github.fpqc.doxa.shared.pdf.SharedPdfRichListType
import io.github.fpqc.doxa.shared.pdf.SharedPdfSideWheelHeight
import io.github.fpqc.doxa.shared.pdf.SharedPdfSideWheelWidth
import io.github.fpqc.doxa.shared.pdf.isPdfTextDockSideDocked
import io.github.fpqc.doxa.shared.pdf.isPdfTextDockTopAnchored
import io.github.fpqc.doxa.shared.pdf.isSharedPdfAnnotationDockSide
import io.github.fpqc.doxa.shared.pdf.pdfTextDockKeyboardLiftPx
import io.github.fpqc.doxa.shared.pdf.pdfTextDockRestingBottomPadding
import io.github.fpqc.doxa.shared.pdf.sharedPdfTextBoxDockState
import kotlin.math.roundToInt
import timber.log.Timber

@Composable
internal fun androidx.compose.foundation.layout.BoxScope.PdfTextDock(
    surfaceState: PdfViewerSurfaceState,
    richTextController: RichTextController,
    boxMaxWidthFloat: Float,
    boxMaxHeightFloat: Float,
    isImeVisible: Boolean,
) {
    val systemUiMode by surfaceState.systemUiMode
    val dockLocation by surfaceState.annotationDock.location
    val isDockDragging by surfaceState.annotationDock.dragging
    val textDockLocation by surfaceState.textDock.location
    val textDockOffset by surfaceState.textDock.offset
    val isTextDockDragging by surfaceState.textDock.dragging
    val statusBarHeightDp = surfaceState.statusBarHeightDp.value
    val isDockMinimized by surfaceState.isDockMinimized
    val bottomPadding = pdfTextDockRestingBottomPadding(
        isImeVisible = isImeVisible,
        dockLocation = dockLocation,
        isDockMinimized = isDockMinimized,
    )
    // A top-docked text bar stacks below a top-docked pen dock, mirroring
    // how the bottom-docked bar clears the pen dock via bottomPadding.
    val topPadding = (if (dockLocation == DockLocation.TOP && !isDockDragging) PdfMainDockHeight else 0.dp) +
        (if (systemUiMode == SystemUiMode.DEFAULT) statusBarHeightDp else 0.dp)
    val popupsBelowBar = isPdfTextDockTopAnchored(textDockLocation, isTextDockDragging)
    val isTextStickyBottom = textDockLocation == DockLocation.BOTTOM && !isTextDockDragging
    val isTextFloating = isTextDockDragging || textDockLocation == DockLocation.FLOATING
    val textSnapPreview by surfaceState.textDock.preview
    val currentDensity = LocalDensity.current
    val textDockHeightPx = with(currentDensity) { PdfTextDockHeight.toPx() }
    val textDockFloatPad = 16.dp
    val textDockFloatPadPx = with(currentDensity) { textDockFloatPad.toPx() }
    // Last measured position of the dock box in the overlay. Drags seed
    // from here so picking the bar up never teleports it: sticky positions
    // carry inset/resting offsets (keyboard lift, pen-dock clearance, nav
    // bars) that a hardcoded formula can't reproduce, which caused both
    // the pickup jump and releases landing away from the finger.
    val textDockMeasuredOffset = remember(surfaceState) { mutableStateOf<Offset?>(null) }
    // A floating (or in-drag) bar parked where the keyboard opens would be
    // covered: ride it up to sit just above the keyboard, like bottom-dock.
    val textDockLiftPx = pdfTextDockKeyboardLiftPx(
        isImeVisible = isImeVisible,
        isFloating = isTextFloating,
        // Floating adds vertical padding around the bar: clear the whole
        // visual box, not just the bar, or the keyboard still eats its edge.
        dockBottomPx = textDockOffset.y + textDockFloatPadPx + textDockHeightPx,
        keyboardTopPx = boxMaxHeightFloat - WindowInsets.ime.getBottom(currentDensity),
    )
    val isTextTopBottomSticky =
        (textDockLocation == DockLocation.TOP || textDockLocation == DockLocation.BOTTOM) && !isTextDockDragging
    val isTextSideSticky = isPdfTextDockSideDocked(textDockLocation) && !isTextDockDragging
    // While dragging, the bar renders as it will land (preview edge
    // or floating): hovering a side edge flips it to the wheel
    // appearance live.
    val textDragPreview =
        if (isTextDockDragging) textSnapPreview else null
    val textRenderLocation = textDragPreview ?: textDockLocation
    val renderTextSideWhileDragging = isTextDockDragging &&
        isPdfTextDockSideDocked(textRenderLocation)
    val renderTextTopBottomWhileDragging = isTextDockDragging &&
        (textRenderLocation == DockLocation.TOP || textRenderLocation == DockLocation.BOTTOM)
    val dragModifier =
        if (isTextFloating || isTextSideSticky) {
            Modifier.offset {
                IntOffset(
                    textDockOffset.x.roundToInt(), (textDockOffset.y - textDockLiftPx).roundToInt()
                )
            }
        } else {
            Modifier
        }
    // Settle glide applied under the live drag offset: the dock
    // eases into its slot instead of jumping (shared on the surface
    // state so the pen dock section can nudge this wheel clear).
    val textGlide = surfaceState.textDock.glide
    val textGlideModifier =
        if (isTextDockDragging) {
            Modifier
        } else {
            Modifier.offset {
                IntOffset(
                    textGlide.value.x.roundToInt(),
                    textGlide.value.y.roundToInt(),
                )
            }
        }

    val alignModifier = when {
        isTextFloating -> Modifier
        popupsBelowBar -> Modifier.align(Alignment.TopCenter)
        // Side wheels pin to the top edge; the stored offset
        // carries the free Y slide.
        isTextSideSticky -> Modifier.align(Alignment.TopStart)
        else -> Modifier.align(Alignment.BottomCenter)
    }

    val widthModifier = when {
        isTextTopBottomSticky -> Modifier.fillMaxWidth()
        isTextSideSticky -> Modifier
        renderTextTopBottomWhileDragging -> Modifier.fillMaxWidth()
        renderTextSideWhileDragging -> Modifier
        else -> Modifier.padding(horizontal = 16.dp)
    }

    val insetsModifier =
        if (isTextStickyBottom) {
            Modifier.windowInsetsPadding(
                if (isImeVisible) WindowInsets.ime.union(WindowInsets.navigationBars)
                else WindowInsets.navigationBars
            )
        } else {
            Modifier
        }

    // Same-side stacking replaced the old inward push-to-center: a
    // text wheel dropped onto the pen wheel's edge slides above or
    // below it at drop time (see settleTextTo), so both wheels stay
    // flush to the edge.
    val paddingModifier = when {
        isTextStickyBottom -> Modifier.padding(bottom = bottomPadding)
        popupsBelowBar -> Modifier.padding(top = topPadding)
        isTextSideSticky -> Modifier
        renderTextTopBottomWhileDragging && textRenderLocation == DockLocation.TOP ->
            Modifier.padding(top = topPadding)
        renderTextTopBottomWhileDragging ->
            Modifier.padding(bottom = bottomPadding)
        renderTextSideWhileDragging -> Modifier
        else -> Modifier.padding(vertical = textDockFloatPad)
    }

    val textDockDragGesture = textDockGesture(
        surfaceState, boxMaxWidthFloat, boxMaxHeightFloat, topPadding, bottomPadding,
        textDockHeightPx, isImeVisible, textDockMeasuredOffset,
    )
    PdfDockPreview(textSnapPreview, PdfTextDockHeight)
    Box(
        modifier = Modifier
            .then(alignModifier)
            .then(dragModifier)
            .then(textGlideModifier)
            .onGloballyPositioned {
                if (!isTextDockDragging) {
                    textDockMeasuredOffset.value = it.positionInParent()
                    surfaceState.textDock.measuredRect =
                        Rect(it.localToRoot(Offset.Zero), it.size.toSize())
                }
            }
            .then(widthModifier)
            .then(insetsModifier)
            .then(paddingModifier)
    ) {
        TextDockControls(surfaceState, richTextController, boxMaxWidthFloat, textDockDragGesture,
            popupsBelowBar, textRenderLocation, isTextDockDragging)
    }
}

@Composable
internal fun androidx.compose.foundation.layout.BoxScope.PdfDockPreview(location: DockLocation?, height: Dp) {
    val edge = when (location) {
        DockLocation.LEFT -> Modifier.fillMaxHeight().width(SharedPdfSideWheelWidth).align(Alignment.CenterStart)
        DockLocation.RIGHT -> Modifier.fillMaxHeight().width(SharedPdfSideWheelWidth).align(Alignment.CenterEnd)
        DockLocation.TOP -> Modifier.fillMaxWidth().height(height).align(Alignment.TopCenter)
        DockLocation.BOTTOM -> Modifier.fillMaxWidth().height(height).align(Alignment.BottomCenter)
        else -> return
    }
    Box(edge.background(Color.Black))
}

@Composable
private fun textDockGesture(
    surfaceState: PdfViewerSurfaceState,
    boxMaxWidthFloat: Float,
    boxMaxHeightFloat: Float,
    topPadding: Dp,
    bottomPadding: Dp,
    textDockHeightPx: Float,
    isImeVisible: Boolean,
    measured: State<Offset?>,
): Modifier {
    val density = surfaceState.density.value
    val context = surfaceState.context
    val coroutineScope = surfaceState.coroutineScope
    val systemUiMode by surfaceState.systemUiMode
    val navBarHeight = surfaceState.navBarHeight.value
    val dockLocation by surfaceState.annotationDock.location
    val isDockDragging by surfaceState.annotationDock.dragging
    val dockOffset by surfaceState.annotationDock.offset
    val textDockLocation by surfaceState.textDock.location
    val textDockOffset by surfaceState.textDock.offset
    val statusBarHeightDp = surfaceState.statusBarHeightDp.value
    val textWheelWidthPx = with(density) { SharedPdfSideWheelWidth.toPx() }
    val textWheelHeightPx = with(density) { SharedPdfSideWheelHeight.toPx() }
    val textStatusTopPx = with(density) {
        if (systemUiMode == SystemUiMode.DEFAULT) statusBarHeightDp.toPx() else 0f
    }
    val textNavBottomPx = if (systemUiMode == SystemUiMode.DEFAULT) {
        navBarHeight.toFloat()
    } else {
        0f
    }
    // Side wheels slide freely along the edge: Y lives in the drag
    // offset, clamped clear of the status and navigation bars.
    fun textSideSlotX(location: DockLocation): Float = when (location) {
        DockLocation.RIGHT -> boxMaxWidthFloat - textWheelWidthPx
        else -> 0f
    }
    // Overlap gap between two docks (stacking / nudges).
    val textDockOverlapGapPx = with(density) { 8.dp.toPx() }

    val currentDensity = LocalDensity.current
    // Drag detection lives on the bar itself (passed down), NOT on this
    // positioned container: its empty padding zones overlay the pen
    // dock / page content and must stay touch-transparent, otherwise
    // taps on controls beneath (e.g. the pen dock's close button) die here.
    return Modifier.pointerInput(
        surfaceState, textDockLocation, boxMaxWidthFloat, boxMaxHeightFloat,
        currentDensity, topPadding, bottomPadding, navBarHeight, textStatusTopPx, textNavBottomPx,
        isImeVisible, dockLocation, isDockDragging,
    ) {
        val dock = surfaceState.textDock
        val onDragStart: (Offset) -> Unit = {
            val startX = (boxMaxWidthFloat / 2) - (size.width / 2)
            dock.begin(measured.value ?: when (textDockLocation) {
                DockLocation.BOTTOM -> Offset(startX, boxMaxHeightFloat - textDockHeightPx - 50f)
                DockLocation.TOP -> Offset(startX, 50f)
                DockLocation.LEFT, DockLocation.RIGHT -> Offset(textSideSlotX(textDockLocation), textDockOffset.y)
                DockLocation.FLOATING -> textDockOffset
            })
        }
        fun settleTextTo(target: DockLocation) {
            val bottomPadPx = with(currentDensity) { bottomPadding.toPx() }
            val bottomY = boxMaxHeightFloat - textDockHeightPx - bottomPadPx - navBarHeight.toFloat()
            val drop = PdfDockDrop(
                boxMaxWidthFloat, boxMaxHeightFloat, textDockHeightPx, bottomY,
                textWheelWidthPx, textWheelHeightPx, textStatusTopPx,
                boxMaxHeightFloat - textNavBottomPx, textDockOverlapGapPx,
            )
            val landed = drop.place(
                target, textDockOffset, size, surfaceState.annotationDock.measuredRect,
                isSharedPdfAnnotationDockSide(dockLocation) && !isDockDragging,
            )
            dock.settle(coroutineScope, target, landed)
            saveTextDockState(context, target, landed)
            if (drop.clearWheel(
                    target, surfaceState.annotationDock, with(currentDensity) { topPadding.toPx() },
                    boxMaxHeightFloat - navBarHeight.toFloat() - bottomPadPx - textDockHeightPx,
                    coroutineScope,
                )) {
                saveDockState(context, dockLocation, dockOffset)
            }
        }
        val onDrag: (PointerInputChange, Offset) -> Unit = { change, amount ->
            change.consume()
            dock.dragBy(amount, boxMaxWidthFloat, boxMaxHeightFloat, size)
        }
        val onDragEnd: () -> Unit = {
            val threshold = boxMaxHeightFloat - navBarHeight.toFloat() -
                with(currentDensity) { bottomPadding.toPx() } - textDockHeightPx -
                with(currentDensity) { 24.dp.toPx() }
            settleTextTo(dock.dropTarget(threshold))
        }
        detectDockDrag(dock, onDragStart, onDrag, onDragEnd)
    }
}

private fun decorations(underline: Boolean, strike: Boolean): TextDecoration = when {
    underline && strike -> TextDecoration.Underline + TextDecoration.LineThrough
    underline -> TextDecoration.Underline
    strike -> TextDecoration.LineThrough
    else -> TextDecoration.None
}

@Composable
private fun TextDockControls(
    surfaceState: PdfViewerSurfaceState,
    richTextController: RichTextController,
    boxMaxWidthFloat: Float,
    textDockDragGesture: Modifier,
    popupsBelowBar: Boolean,
    textRenderLocation: DockLocation,
    isTextDockDragging: Boolean,
) {
    val viewModel = surfaceState.viewModel
    val textBoxes = surfaceState.textBoxes
    val selectedTextBoxId by surfaceState.selectedTextBoxId
    val displayPageRatios = surfaceState.displayPageRatios
    val highlighterPalette = surfaceState.highlighterPalette
    val penPalette = surfaceState.penPalette
    val annotationSettingsRepo = surfaceState.annotationSettingsRepo
    val toolSettings = surfaceState.toolSettings
    val onInsertTextBox = surfaceState.onInsertTextBox
    val customFonts = surfaceState.customFonts
    val currentDensity = LocalDensity.current
    // Page rich text is retired: the dock edits text boxes only. With no
    // box selected it shows the default style new boxes are created with.
    val selection = remember(selectedTextBoxId, textBoxes, toolSettings.textStyle) {
        PdfTextDockSelection(textBoxes, selectedTextBoxId, toolSettings.textStyle)
    }
    val effectiveStyle by remember(selection, displayPageRatios, boxMaxWidthFloat, currentDensity) {
        derivedStateOf {
            val box = selection.box
            if (box != null) {
                val pageRatio = displayPageRatios[box.pageIndex]
                val estimatedPageHeightPx = if (pageRatio > 0) boxMaxWidthFloat / pageRatio else boxMaxWidthFloat

                val fontSizePx = box.fontSize * estimatedPageHeightPx
                val fontSizeSp = with(currentDensity) { fontSizePx.toSp() }

                SpanStyle(
                    color = box.color,
                    background = box.backgroundColor,
                    fontSize = fontSizeSp,
                    fontWeight = if (box.isBold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (box.isItalic) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = decorations(box.isUnderline, box.isStrikeThrough)
                )
            } else {
                val defaults = toolSettings.textStyle
                SpanStyle(
                    color = Color(defaults.colorArgb),
                    background = Color(defaults.backgroundColorArgb),
                    fontSize = defaults.fontSize.sp,
                    fontWeight = if (defaults.isBold) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (defaults.isItalic) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = decorations(defaults.isUnderline, defaults.isStrikeThrough)
                )
            }
        }
    }
    TextAnnotationDock(
        dragGestureModifier = textDockDragGesture,
        currentStyle = effectiveStyle,
        textColorPalette = penPalette,
        onTextColorPaletteChange = { newPalette ->
            annotationSettingsRepo.updatePenPalette(newPalette)
        },
        backgroundColorPalette = highlighterPalette,
        onBackgroundColorPaletteChange = { newPalette ->
            annotationSettingsRepo.updateHighlighterPalette(newPalette)
        },
        onUpdateStyle = { newStyle ->
            Timber.tag(PDF_TEXT_BOX_INPUT_TRACE_TAG).d(
                "event=style_update target=text_box " +
                    "selectedTextBoxId=${selectedTextBoxId ?: "none"} fontSize=${newStyle.fontSize.value} " +
                    "bold=${newStyle.fontWeight == FontWeight.Bold} italic=${newStyle.fontStyle == FontStyle.Italic} " +
                    "underline=${newStyle.textDecoration?.contains(TextDecoration.Underline) == true} " +
                    "strike=${newStyle.textDecoration?.contains(TextDecoration.LineThrough) == true}"
            )
            val newConfig = TextStyleConfig(
                colorArgb = newStyle.color.toArgb(),
                backgroundColorArgb = newStyle.background.toArgb(),
                fontSize = newStyle.fontSize.value,
                isBold = newStyle.fontWeight == FontWeight.Bold,
                isItalic = newStyle.fontStyle == FontStyle.Italic,
                isUnderline = newStyle.textDecoration?.contains(TextDecoration.Underline) == true,
                isStrikeThrough = newStyle.textDecoration?.contains(TextDecoration.LineThrough) == true,
                fontPath = toolSettings.textStyle.fontPath,
                fontName = toolSettings.textStyle.fontName
            )
            // Always persists the default (new boxes inherit it);
            // additionally updates the selected box. Page rich text
            // is retired, so there is no page-controller branch.
            annotationSettingsRepo.updateTextStyle(newConfig)

            if (selectedTextBoxId != null) {
                val idx = textBoxes.indexOfFirst { it.id == selectedTextBoxId }
                if (idx != -1) {
                    val old = textBoxes[idx]
                    val pageRatio = displayPageRatios[old.pageIndex]
                    val estimatedPageHeightPx = if (pageRatio > 0) boxMaxWidthFloat / pageRatio else boxMaxWidthFloat

                    val newFontSizePx = with(currentDensity) { newStyle.fontSize.toPx() }
                    val newFontSizeNorm = if (estimatedPageHeightPx > 0) newFontSizePx / estimatedPageHeightPx else old.fontSize

                    textBoxes[idx] = old.copy(identity = old.identity.afterEdit(),
                        color = newStyle.color,
                        backgroundColor = newStyle.background,
                        fontSize = newFontSizeNorm,
                        isBold = newStyle.fontWeight == FontWeight.Bold,
                        isItalic = newStyle.fontStyle == FontStyle.Italic,
                        isUnderline = newStyle.textDecoration?.contains(TextDecoration.Underline) == true,
                        isStrikeThrough = newStyle.textDecoration?.contains(TextDecoration.LineThrough) == true
                    )
                }
            }
        },
        onApplyToSelection = {},
        onPopupStateChange = { isVisible ->
            richTextController.showCursorOverride = !isVisible
        },
        onInsertTextBox = onInsertTextBox,
        bottomDockPadding = 0.dp,
        customFonts = customFonts,
        onImportFont = viewModel::importFont,
        onFontSelected = { name, path ->
            Timber.tag("PdfFontDebug").i("UI Action: Font Selected -> Name: $name, Path: $path")
            Timber.tag(PDF_TEXT_BOX_INPUT_TRACE_TAG).d(
                "event=style_font_update target=text_box " +
                    "selectedTextBoxId=${selectedTextBoxId ?: "none"}"
            )
            val currentConfig = toolSettings.textStyle
            val newConfig = currentConfig.copy(fontPath = path, fontName = name)
            annotationSettingsRepo.updateTextStyle(newConfig)

            if (selectedTextBoxId != null) {
                val idx = textBoxes.indexOfFirst { it.id == selectedTextBoxId }
                if (idx != -1) {
                    val oldBox = textBoxes[idx]
                    textBoxes[idx] = oldBox.copy(identity = oldBox.identity.afterEdit(), fontPath = path, fontName = name)
                }
            }
        },
        currentFontName = selection.fontName,
        popupsBelowBar = popupsBelowBar,
        dockLocation = textRenderLocation,
        spinEnabled = !isTextDockDragging,
        // Page rich text is retired: the paragraph row belongs to the
        // selected text box only; hidden when nothing is selected.
        paragraphState = selection.box?.let { box ->
            sharedPdfTextBoxDockState(box.text, box.paragraphs, surfaceState.textBoxSurfaceState.selectionFor(box))
        },
        onNumberedListClick = {
            surfaceState.textBoxSurfaceState.applyTextBoxListType(textBoxes, selectedTextBoxId, SharedPdfRichListType.NUMBERED)
        },
        onBulletedListClick = {
            surfaceState.textBoxSurfaceState.applyTextBoxListType(textBoxes, selectedTextBoxId, SharedPdfRichListType.BULLET)
        },
        onAlignmentSelected = { align ->
            surfaceState.textBoxSurfaceState.applyTextBoxAlignment(textBoxes, selectedTextBoxId, align)
        },
        // Page editor retired: boxes are created by tapping the page.
        showInsertTextBox = false,
    )
}
