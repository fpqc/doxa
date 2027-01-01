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

import kotlinx.coroutines.CoroutineScope
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.ml.SpeechBubble
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.shared.ReaderTheme
import io.github.fpqc.doxa.shared.SearchResult
import io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.launch
import androidx.compose.runtime.State

@Composable
internal fun PdfVerticalCamera.VerticalSheet(
    page: PdfPageLayout,
    layout: PdfVerticalLayout,
    ink: PdfPageInk,
    actions: PdfPageActions,
    boxes: PdfPageBoxes,
    selectionDismissal: PdfSelectionDismissal,
    drag: PdfVerticalBoxDrag,
    tapZoom: PdfVerticalTapZoom,
    readerRootCoordinates: State<LayoutCoordinates?>,
    scope: CoroutineScope,
    density: Density,
    pdfDocument: StableHolder<ReaderDocument>,
    documentKey: String,
    activeTheme: ReaderTheme,
    activeTextureAlpha: Float,
    excludeImages: Boolean,
    reverseColorMode: PdfReverseColorMode,
    totalPages: Int,
    virtualPages: List<VirtualPage>,
    onPageClick: () -> Unit,
    showAllTextHighlights: Boolean,
    onHighlightLoading: (Boolean) -> Unit,
    searchQuery: String,
    searchHighlightMode: SearchHighlightMode,
    searchResultToHighlight: SearchResult?,
    ttsHighlightData: TtsHighlightData?,
    ttsReadingPage: Int?,
    onBookmarkClick: (Int) -> Unit,
    allAnnotations: () -> Map<Int, List<PdfAnnotation>>,
    onDrawStart: (Int, PdfPoint, Boolean) -> Unit,
    onDraw: (Int, PdfPoint, Boolean) -> Unit,
    onDrawEnd: () -> Unit,
    richTextController: RichTextController?,
    textBoxesByPage: Map<Int, List<PdfTextBox>>,
    onTextBoxCreateAt: (pageIndex: Int, xRel: Float, yRel: Float) -> Unit,
    onTextBoxMoved: (String, Int, Rect) -> Unit,
    isAutoScrollPlaying: Boolean,
    isScrollLocked: Boolean,
    userHighlightsByPage: Map<Int, List<PdfUserHighlight>>,
    isBubbleZoomModeActive: Boolean,
    showPageNumberOverlay: Boolean,
    onDetectBubbles: suspend (Int, Bitmap) -> List<SpeechBubble>,
    bookmarkSet: Set<PdfBookmark>,
) {
    val isBookmarked = remember(bookmarkSet, page.index) { bookmarkSet.any { it.pageIndex == page.index } }
    val visibleScreenRectLambda = rememberPageViewport(page)
    val pageTtsData = if (ttsReadingPage == page.index) ttsHighlightData else null
    val searchResultForPage = searchResultToHighlight?.takeIf { it.locationInSource == page.index }

    val onDrawStartLambda = remember(page.index, onDrawStart) {
        { point: PdfPoint, isEraserOverride: Boolean ->
            onDrawStart(page.index, point, isEraserOverride)
        }
    }

    val currentOnDraw by rememberUpdatedState(onDraw)
    val onDrawLambda = remember(page.index) {
        { point: PdfPoint, isEraserOverride: Boolean ->
            currentOnDraw(page.index, point, isEraserOverride)
        }
    }

    val onSingleTapLambda = remember(onPageClick, selectionDismissal) {
        { _: Offset? ->
            if (!selectionDismissal.dismiss()) onPageClick()
            Unit
        }
    }

    val onRichTextTapLambda = { index: Int, x: Float, y: Float, width: Float, height: Float ->
        handlePdfSheetTextTap(
            index, x, y, width, height, ink.isEditMode, ink.selectedTool,
            boxes.selectedTextBoxId, textBoxesByPage, boxes.onTextBoxSelect, onTextBoxCreateAt,
        )
    }
    val onTtsHighlightCenter: (Float) -> Unit = { center ->
        if (page.index == ttsReadingPage) centerHighlight(scope, page, center)
    }
    val onSearchHighlightCenter: (Float) -> Unit = { center ->
        if (searchResultForPage != null) centerHighlight(scope, page, center)
    }

    val pageAnnotationsProvider = remember(page.index, allAnnotations) {
        { allAnnotations()[page.index] ?: emptyList() }
    }
    val virtualPage =
        if (virtualPages.isNotEmpty()) virtualPages.getOrNull(page.index)
        else VirtualPage.PdfPage(page.index)

    Box(modifier = Modifier
        .layoutId(page)
    ) {
        PdfPageComposable(
            pdfDocument = pdfDocument,
            documentKey = documentKey,
            pageIndex = page.index,
            virtualPage = virtualPage,
            totalPages = totalPages,
            activeTheme = activeTheme,
            activeTextureAlpha = activeTextureAlpha,
            excludeImages = excludeImages,
            reverseColorMode = reverseColorMode,
            externalScale = highResScale,
            onScaleChanged = {},
            showAllTextHighlights = showAllTextHighlights,
            onHighlightLoading = onHighlightLoading,
            searchQuery = searchQuery,
            searchHighlightMode = searchHighlightMode,
            searchResultToHighlight = searchResultForPage,
            onSingleTap = onSingleTapLambda,
            onRichTextTap = onRichTextTapLambda,
            onWordSelectedForAiDefinition = actions.onWordSelectedForAiDefinition,
            onTranslateText = actions.onTranslateText,
            onSearchText = actions.onSearchText,
            ttsHighlightData = pageTtsData,
            onLinkClicked = actions.onLinkClicked,
            onInternalLinkClicked = actions.onInternalLinkClicked,
            isBookmarked = isBookmarked,
            onBookmarkClick = { onBookmarkClick(page.index) },
            isZoomEnabled = false,
            isScrolling = isDragging ||
                isFlinging ||
                isScrollPreparing ||
                isTileRenderIdleCooldownActive,
            isVerticalScroll = true,
            showPageNumberOverlay = showPageNumberOverlay,
            isScrollLocked = isScrollLocked,
            visualScaleProvider = currentScaleProvider,
            doubleTapReaderCoordinates = { readerRootCoordinates.value },
            onDoubleTap = tapZoom.onDoubleTapToZoom,
            selectionDismissal = selectionDismissal,
            onTtsHighlightCenterCalculated = onTtsHighlightCenter,
            onSearchHighlightCenterCalculated = onSearchHighlightCenter,
            isEditMode = ink.isEditMode,
            pageAnnotations = pageAnnotationsProvider,
            drawingState = ink.drawingState,
            onDrawStart = onDrawStartLambda,
            onDraw = onDrawLambda,
            onDrawEnd = onDrawEnd,
            visibleScreenRect = visibleScreenRectLambda,
            selectedTool = ink.selectedTool,
            richTextController = richTextController,
            isStylusOnlyMode = ink.isStylusOnlyMode,
            stylusButtonHovering = ink.stylusButtonHovering,
            isHighlighterSnapEnabled = ink.isHighlighterSnapEnabled,
        isAutoScrollPlaying = isAutoScrollPlaying,
            textBoxes = textBoxesByPage[page.index].orEmpty(),
            selectedTextBoxId = boxes.selectedTextBoxId,
            onTextBoxChange = boxes.onTextBoxChange,
            onTextBoxSelect = boxes.onTextBoxSelect,
            onTextBoxMenuAction = boxes.onTextBoxMenuAction,
            textBoxState = boxes.textBoxState,
            userHighlights = userHighlightsByPage[page.index].orEmpty(),
            onHighlightAdd = actions.onHighlightAdd,
            onHighlightUpdate = actions.onHighlightUpdate,
            onHighlightDelete = actions.onHighlightDelete,
            onNoteRequested = actions.onNoteRequested,
            onTts = actions.onTts,
            activeToolThickness = ink.activeToolThickness,
            eraserToolThickness = ink.eraserToolThickness,
            customHighlightColors = actions.customHighlightColors,
            onPaletteClick = actions.onPaletteClick,
            onTextBoxDragStart = { box, localTopLeft, _ ->
                beginBoxDrag(drag, page, box, localTopLeft)
            },
            onTextBoxDrag = { delta -> drag.draggingBoxOffset += delta * cameraZoom },
            onTextBoxDragEnd = {
                drag.finish(scope) { id ->
                    finishBoxDrag(drag, id, layout.pages, density, onTextBoxMoved)
                }
            },
            onTextBoxDragCancel = drag::cancel,
            draggingBoxId = drag.draggingBoxId,
            isBubbleZoomModeActive = isBubbleZoomModeActive,
            onDetectBubbles = onDetectBubbles
        )
    }

    if (page.index < totalPages - 1 && layout.dividerHeight > 0) {
        val dividerYPx = page.yPx + page.heightPx
        Box(
            modifier = Modifier
                .layoutId(
                    DividerLayout(
                        yPx = dividerYPx,
                        widthPx = page.widthPx,
                        heightPx = layout.dividerHeight
                    )
                )
                .background(
                    MaterialTheme.colorScheme.surfaceVariant
                ))
    }
}

@Composable
private fun PdfVerticalCamera.rememberPageViewport(
    page: PdfPageLayout,
): () -> androidx.compose.ui.unit.IntRect? {
    return remember(this, page, screenWidth, screenHeight) {
        {
            val zoom = cameraZoom
            val panX = cameraPanX
            val panY = cameraPanY

            val viewportLeft = -panX / zoom
            val viewportTop = -panY / zoom
            val viewportRight = (-panX + screenWidth) / zoom
            val viewportBottom = (-panY + screenHeight) / zoom

            val pageLeft = 0f
            val pageRight = page.width
            val pageTop = page.y
            val pageBottom = page.y + page.height

            val visibleLeft = max(viewportLeft, pageLeft)
            val visibleTop = max(viewportTop, pageTop)
            val visibleRight = min(viewportRight, pageRight)
            val visibleBottom = min(viewportBottom, pageBottom)

            if (visibleLeft < visibleRight && visibleTop < visibleBottom) {
                val localLeft = (visibleLeft - pageLeft).toInt()
                val localTop = (visibleTop - pageTop).toInt()
                val localRight = (visibleRight - pageLeft).toInt()
                val localBottom = (visibleBottom - pageTop).toInt()

                val result = androidx.compose.ui.unit.IntRect(
                    left = localLeft,
                    top = localTop,
                    right = localRight,
                    bottom = localBottom
                )
                result
            } else {
                null
            }
        }
    }
}

private fun PdfVerticalCamera.centerHighlight(scope: CoroutineScope, page: PdfPageLayout, highlightCenterY: Float) {
    if (isInteracting) return
    val currentZ = cameraZoom
    val absoluteHighlightY = page.y + highlightCenterY
    val targetPanY =
        (screenHeight / 2) - (absoluteHighlightY * currentZ)
    val zoomedDocHeight = totalDocHeight * currentZ
    val minPanY =
        (screenHeight - footerHeightPx - zoomedDocHeight).coerceAtMost(
            headerHeightPx
        )

    val clampedPanY = targetPanY.coerceIn(
        minPanY, headerHeightPx
    )

    scope.launch {
        panYAnimatable.animateTo(
            clampedPanY, animationSpec = tween(500)
        )
        commitRenderedCamera(cameraZoom, cameraPanX, clampedPanY)
    }
}

private fun PdfVerticalCamera.beginBoxDrag(
    drag: PdfVerticalBoxDrag,
    page: PdfPageLayout,
    box: PdfTextBox,
    localTopLeft: Offset,
) {
    val currentZoom = cameraZoom
    val panX = cameraPanX
    val panY = cameraPanY
    val pageScreenY = page.y * currentZoom + panY

    val boxScreenX = panX + (localTopLeft.x * currentZoom)
    val boxScreenY = pageScreenY + (localTopLeft.y * currentZoom)

    drag.draggingBoxSize = Size(
        box.relativeBounds.width * page.width,
        box.relativeBounds.height * page.height
    )
    drag.draggingBoxPageHeight = page.height

    drag.draggingBoxOffset = Offset(boxScreenX, boxScreenY)
    drag.begin(box.id)
}

internal fun pdfVerticalDropPage(
    pages: List<PdfPageLayout>,
    screenTop: Float,
    documentHeight: Float,
    panY: Float,
    zoom: Float,
): PdfPageLayout? {
    if (!zoom.isFinite() || zoom <= 0f) return null
    val center = (screenTop - panY) / zoom + documentHeight / 2f
    // Nearest center picks the wrong page next to a much shorter sheet.
    return pages.minByOrNull { page ->
        abs(center - center.coerceIn(page.y, page.y + page.height))
    }
}

internal fun pdfVerticalDropStart(origin: Float, fraction: Float, padding: Float): Float {
    val room = (1f - fraction).coerceAtLeast(0f)
    val inset = padding.coerceIn(0f, room / 2f)
    return origin.coerceIn(inset, room - inset)
}

private suspend fun PdfVerticalCamera.finishBoxDrag(
    drag: PdfVerticalBoxDrag,
    id: String,
    layoutInfo: List<PdfPageLayout>,
    density: Density,
    onTextBoxMoved: (String, Int, Rect) -> Unit,
) {
    val zoom = cameraZoom
    val start = drag.draggingBoxOffset
    val size = drag.draggingBoxSize
    val page = pdfVerticalDropPage(layoutInfo, start.y, size.height, cameraPanY, zoom) ?: return
    if (page.widthPx <= 0 || page.heightPx <= 0) return
    val width = (size.width / page.width).coerceIn(0f, 1f)
    val height = (size.height / page.height).coerceIn(0f, 1f)
    val padding = with(density) { 12.dp.toPx() } / zoom
    val x = pdfVerticalDropStart((start.x - cameraPanX) / zoom / page.width, width, padding / page.width)
    val y = pdfVerticalDropStart(((start.y - cameraPanY) / zoom - page.y) / page.height, height, padding / page.height)
    val target = Offset(cameraPanX + x * page.width * zoom, cameraPanY + (page.y + y * page.height) * zoom)
    Animatable(0f).animateTo(1f) {
        drag.draggingBoxOffset = lerp(start, target, value)
    }
    onTextBoxMoved(id, page.index, Rect(x, y, x + width, y + height))
}
