package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.ReaderTheme
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.loadReaderTextureBitmap
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.shared.pdf.PdfReverseColorMode
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.BoxWithConstraintsScope

@Composable
internal fun BoxWithConstraintsScope.PdfPageContent(
    pageIndex: Int,
    totalPages: Int,
    virtualPage: VirtualPage?,
    externalScale: Float,
    showAllTextHighlights: Boolean,
    searchHighlightMode: SearchHighlightMode,
    isBookmarked: Boolean,
    onBookmarkClick: () -> Unit,
    placeholderBitmap: Bitmap?,
    isScrolling: Boolean,
    isVerticalScroll: Boolean,
    showPageNumberOverlay: Boolean,
    visualScaleProvider: () -> Float,
    activeTheme: ReaderTheme,
    activeTextureAlpha: Float,
    excludeImages: Boolean,
    reverseColorMode: PdfReverseColorMode,
    pageAnnotations: () -> List<PdfAnnotation>,
    richTextController: RichTextController?,
    textBoxes: List<PdfTextBox>,
    onTextBoxDragStart: (PdfTextBox, Offset, Offset) -> Unit,
    onTextBoxDrag: (Offset) -> Unit,
    onTextBoxDragEnd: () -> Unit,
    onTextBoxDragCancel: () -> Unit,
    onDragPageTurn: (Int) -> Unit,
    draggingBoxId: String?,
    isVisible: Boolean,
    isActivePage: Boolean,
    isBubbleZoomModeActive: Boolean,
    geometry: PdfPageGeometry,
    raster: PdfPageRaster,
    camera: PdfPageCamera,
    marks: PdfPageMarks,
    words: PdfPageWordSelection,
    motion: PdfPageMotion,
    bubbles: PdfPageBubbles,
    ink: PdfPageInk,
    actions: PdfPageActions,
    boxes: PdfPageBoxes,
    coroutineScope: CoroutineScope,
    targetPageId: String,
    pdfDocumentItem: ReaderDocument,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    effectiveScale: Float,
    needsTilingNow: Boolean,
    shouldPauseHighResTileRendering: Boolean,
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    @Suppress("DEPRECATION") val clipboardManager = LocalClipboardManager.current
    val canvasWidthPx = geometry.canvasWidthPx
    val canvasHeightPx = geometry.canvasHeightPx
    val currentVisualScale by rememberUpdatedState(visualScaleProvider)
    val teardropPx = remember(density) {
        derivedStateOf { with(density) { 24.dp.toPx() / currentVisualScale() } }
    }

    val isDarkMode = activeTheme.isDark || activeTheme.id == "reverse"
    // The reverse-color mode only has meaning for the PDF reverse theme. Keep a
    // persisted mode inert while another theme is selected.
    val effectiveReverseColorMode = if (activeTheme.id == "reverse") {
        reverseColorMode
    } else {
        PdfReverseColorMode.RGB
    }
    val backgroundColor = remember(activeTheme, isVerticalScroll) {
        if (activeTheme.id == "no_theme" || activeTheme.id == "system") {
            if (isVerticalScroll) Color.White else Color.Black
        } else if (activeTheme.id == "reverse") {
            if (isVerticalScroll) Color.Black else Color.White
        } else {
            activeTheme.backgroundColor
        }
    }

    Box(modifier = Modifier
        .fillMaxSize()
        .clipToBounds()
        .background(backgroundColor)) {
        RenderPdfPageBitmap(
            pageIndex, virtualPage, externalScale, isVerticalScroll, isVisible,
            pdfDocumentItem, targetPageId, raster, density, context, isPdfPage, pdfPageIndex,
            this@PdfPageContent.maxWidth, this@PdfPageContent.maxHeight,
        )
        val error = raster.pageErrorMessage
        when {
            raster.isLoadingPage -> PdfLoadingPage(
                placeholderBitmap, effectiveReverseColorMode, raster,
                if (excludeImages) marks.imageScreenRects else emptyList(),
            )

            error != null -> {
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .padding(16.dp)
                        .align(Alignment.Center)
                )
            }

            raster.bitmapState != null && raster.actualBitmapWidthPx > 0 && raster.actualBitmapHeightPx > 0 -> {
                val centeringOffsetX = (this@PdfPageContent.constraints.maxWidth - raster.actualBitmapWidthPx) / 2f
                val centeringOffsetY = (this@PdfPageContent.constraints.maxHeight - raster.actualBitmapHeightPx) / 2f
                val staticData = rememberPdfStaticData(
                    pageIndex, isScrolling, isVerticalScroll, activeTheme, activeTextureAlpha, excludeImages,
                    raster, motion, marks, effectiveScale, isDarkMode, centeringOffsetX,
                    centeringOffsetY, canvasWidthPx, canvasHeightPx, needsTilingNow,
                    shouldPauseHighResTileRendering, effectiveReverseColorMode,
                )
                val selectionData = rememberPdfSelectionData(
                    pageIndex, showAllTextHighlights, searchHighlightMode, actions.customHighlightColors, raster,
                    words, marks, isDarkMode, centeringOffsetX, centeringOffsetY,
                )

                val centeringPaddingEnd =
                    with(density) { centeringOffsetX.coerceAtLeast(0f).toDp() }
                val centeringPaddingTop =
                    with(density) { centeringOffsetY.coerceAtLeast(0f).toDp() }

                PdfPageRenderer(
                    staticData = staticData,
                    selectionData = selectionData,
                    totalPages = totalPages,
                    annotationsProvider = pageAnnotations,
                    drawingState = ink.drawingState,
                    onCanvasSizeChanged = { w, h ->
                        if (canvasWidthPx.floatValue != w || canvasHeightPx.floatValue != h) {
                            canvasWidthPx.floatValue = w
                            canvasHeightPx.floatValue = h
                        }
                    },
                    scale = camera.scale,
                    uiScale = effectiveScale,
                    offset = camera.offset,
                    startHandlePos = words.startHandleContentPosition.value,
                    endHandlePos = words.endHandleContentPosition.value,
                    teardropWidthPx = teardropPx.value,
                    onHighlightAdd = actions.onHighlightAdd,
                    onHighlightUpdate = actions.onHighlightUpdate,
                    onHighlightDelete = actions.onHighlightDelete,
                    onTts = actions.onTts,
                    onNote = actions.onNoteRequested,
                    teardropHeightPx = teardropPx.value,
                    activeDraggingHandle = words.activeDraggingHandle,
                    showMagnifier = words.activeDraggingHandle != null,
                    magnifierCenterTarget = words.activeDraggingHandle?.let(words::magnifierTarget) ?: Offset.Zero,
                    magnifierZoomFactor = 2f,
                    menuState = words.customMenuState,
                    onMenuDismiss = words::clear,
                    onCopy = { textToCopy ->
                        clipboardManager.setText(AnnotatedString(textToCopy))
                        words.clear()
                    },
                    onAiDefine = { textToDefine ->
                        actions.onWordSelectedForAiDefinition(textToDefine.trim())
                        words.clear()
                    },
                    onTranslate = { textToTranslate ->
                        actions.onTranslateText(textToTranslate.trim())
                        words.clear()
                    },
                    onSearch = { textToSearch ->
                        actions.onSearchText(textToSearch.trim())
                        words.clear()
                    },
                    onSelectAll = {
                        words.customMenuState = null
                        if (isPdfPage) coroutineScope.launch {
                            words.selectAll(pdfDocumentItem, pdfPageIndex, raster)
                        }
                    },
                    isBookmarked = isBookmarked,
                    onBookmarkClick = onBookmarkClick,
                    centeringPaddingTop = centeringPaddingTop,
                    centeringPaddingEnd = centeringPaddingEnd,
                    layoutCoordinates = motion.layoutCoordinates,
                    contentToScreenCoordinates = geometry::contentToScreen,
                    density = density,
                    isVerticalScroll = isVerticalScroll,
                    showPageNumberOverlay = showPageNumberOverlay,
                    isScrolling = isScrolling,
                    isEditMode = ink.isEditMode,
                    selectedTool = ink.selectedTool,
                    eraserPosition = motion.eraserPosition,
                    isStylusEraserOverride = motion.isStylusEraserOverride,
                    activeToolThickness = ink.activeToolThickness,
                    eraserToolThickness = ink.eraserToolThickness,
                    richTextController = richTextController,
                    textBoxes = textBoxes,
                    selectedTextBoxId = boxes.selectedTextBoxId,
                    onTextBoxChange = boxes.onTextBoxChange,
                    onTextBoxSelect = boxes.onTextBoxSelect,
                    onTextBoxMenuAction = boxes.onTextBoxMenuAction,
                    textBoxState = boxes.textBoxState,
                    onTextBoxDragStart = onTextBoxDragStart,
                    onTextBoxDrag = onTextBoxDrag,
                    onTextBoxDragEnd = onTextBoxDragEnd,
                    onTextBoxDragCancel = onTextBoxDragCancel,
                    onDragPageTurn = onDragPageTurn,
                    draggingBoxId = draggingBoxId,
                    onPaletteClick = actions.onPaletteClick,
                    isBubbleZoomModeActive = isBubbleZoomModeActive,
                    isActivePage = isActivePage,
                    isDetectingBubbles = bubbles.isDetectingBubbles,
                    detectedBubbles = bubbles.detectedBubbles,
                    animatingBubbleIndex = bubbles.animatingBubbleIndex,
                    bubbleExpansionProgress = bubbles.bubbleExpansionProgress.value,
                    expandedBubbleRender = bubbles.expandedBubbleRender
                )
            }

            else -> {
                Text(
                    text = stringResource(R.string.error_unable_to_display_page, pageIndex + 1),
                    modifier = Modifier
                        .padding(16.dp)
                        .align(Alignment.Center)
                )
            }
        }
    }
}

@Composable
private fun rememberPdfStaticData(
    pageIndex: Int,
    isScrolling: Boolean,
    isVerticalScroll: Boolean,
    activeTheme: ReaderTheme,
    activeTextureAlpha: Float,
    excludeImages: Boolean,
    raster: PdfPageRaster,
    motion: PdfPageMotion,
    marks: PdfPageMarks,
    effectiveScale: Float,
    isDarkMode: Boolean,
    centeringOffsetX: Float,
    centeringOffsetY: Float,
    canvasWidthPx: MutableFloatState,
    canvasHeightPx: MutableFloatState,
    needsTilingNow: Boolean,
    shouldPauseHighResTileRendering: Boolean,
    effectiveReverseColorMode: PdfReverseColorMode,
): PageStaticData {
    val context = LocalContext.current
    val imageScreenRects = marks.imageScreenRects
    val colorFilter = remember(activeTheme, effectiveReverseColorMode) {
        when (activeTheme.id) {
            "no_theme", "system" -> null
            "reverse" if (effectiveReverseColorMode == PdfReverseColorMode.RGB) -> {
                val colorMatrix = floatArrayOf(
                    -1f,  0f,  0f,  0f, 255f,
                    0f, -1f,  0f,  0f, 255f,
                    0f,  0f, -1f,  0f, 255f,
                    0f,  0f,  0f,  1f,   0f
                )
                ColorFilter.colorMatrix(ColorMatrix(colorMatrix))
            }
            // The Okular lightness/luma modes are baked into the page and tile
            // bitmaps off the main thread. Applying the legacy theme matrix on
            // top would erase hue/chroma and effectively transform twice.
            "reverse" -> null
            else -> {
                val bgR = activeTheme.backgroundColor.red * 255f
                val bgG = activeTheme.backgroundColor.green * 255f
                val bgB = activeTheme.backgroundColor.blue * 255f

                val fgR = activeTheme.textColor.red * 255f
                val fgG = activeTheme.textColor.green * 255f
                val fgB = activeTheme.textColor.blue * 255f

                val dr = (bgR - fgR) / 255f
                val dg = (bgG - fgG) / 255f
                val db = (bgB - fgB) / 255f

                val lumR = 0.2126f
                val lumG = 0.7152f
                val lumB = 0.0722f

                val colorMatrix = floatArrayOf(
                    dr * lumR, dr * lumG, dr * lumB, 0f, fgR,
                    dg * lumR, dg * lumG, dg * lumB, 0f, fgG,
                    db * lumR, db * lumG, db * lumB, 0f, fgB,
                    0f, 0f, 0f, 1f, 0f
                )
                ColorFilter.colorMatrix(ColorMatrix(colorMatrix))
            }
        }
    }
    val textureBitmap = remember(activeTheme.textureId) {
        loadReaderTextureBitmap(context, activeTheme.textureId)
    }
    val effectiveTextureAlpha = remember(activeTheme.textureId, activeTextureAlpha) {
        if (activeTheme.textureId == null) 0f else activeTextureAlpha.coerceIn(0f, 1f)
    }
    val textureBlendMode = remember(activeTheme.textureId, activeTheme.isDark, activeTheme.id) {
        if (activeTheme.isDark || activeTheme.id == "reverse") BlendMode.Screen else BlendMode.Multiply
    }
    val stableBitmapState = remember(raster.bitmapState) { StableHolder(raster.bitmapState) }
    val stableTiles = remember(raster.tiles) { StableHolder(raster.tiles) }
    val stableColorFilter = remember(colorFilter) { StableHolder(colorFilter) }
    val stableImageRects = remember(imageScreenRects) { StableHolder(imageScreenRects) }
    // Keep already-rendered tiles drawn during motion (pan/zoom/fling):
    // only new renders pause. Hiding tiles on touch made the sharp
    // region drop to low-res, unlike other readers.
    val shouldDrawHighResTiles = shouldDrawPdfHighResTiles(needsTilingNow)
    LaunchedEffect(shouldDrawHighResTiles, stableTiles.item.size, effectiveScale) {
        if (needsTilingNow || stableTiles.item.isNotEmpty()) {
            pdfZoomDiagnostic(
                "page=$pageIndex tileVisibility draw=$shouldDrawHighResTiles " +
                    "tiles=${stableTiles.item.size} scale=$effectiveScale " +
                    "pause=$shouldPauseHighResTileRendering scrolling=$isScrolling " +
                    "transforming=${motion.isTransforming} pageGesture=${motion.isPaginationPageGestureActive} " +
                    "fling=${motion.paginationPanFlingJob != null} cooldown=${motion.isPageTileRenderIdleCooldownActive}"
            )
        }
        if (stableTiles.item.isNotEmpty() && shouldDrawHighResTiles) {
            PdfVerticalPerfLog.d(
                "tile-display mode=${if (isVerticalScroll) "vertical" else "pagination"} page=$pageIndex " +
                    "visible=$shouldDrawHighResTiles tiles=${stableTiles.item.size} pause=$shouldPauseHighResTileRendering " +
                    "scale=${PdfVerticalPerfLog.f(effectiveScale)}"
            )
        }
    }

    return remember(
        stableBitmapState,
        stableTiles,
        shouldDrawHighResTiles,
        effectiveScale,
        centeringOffsetX,
        centeringOffsetY,
        canvasWidthPx.floatValue,
        canvasHeightPx.floatValue,
        raster.actualBitmapWidthPx,
        raster.actualBitmapHeightPx,
        stableColorFilter,
        isDarkMode,
        excludeImages,
        effectiveReverseColorMode,
        stableImageRects,
        textureBitmap,
        effectiveTextureAlpha,
        textureBlendMode
    ) {
        Timber.tag("PdfDrawPerf").v(
            "STATIC DATA GENERATED: Scale=$effectiveScale, Tiles=${stableTiles.item.size}"
        )
        PageStaticData(
            bitmap = stableBitmapState,
            tiles = stableTiles,
            shouldDrawHighResTiles = shouldDrawHighResTiles,
            effectiveScale = effectiveScale,
            centeringOffsetX = centeringOffsetX,
            centeringOffsetY = centeringOffsetY,
            canvasWidth = canvasWidthPx.floatValue,
            canvasHeight = canvasHeightPx.floatValue,
            targetWidth = raster.actualBitmapWidthPx,
            targetHeight = raster.actualBitmapHeightPx,
            colorFilter = stableColorFilter,
            isDarkMode = isDarkMode,
            excludeImages = excludeImages,
            reverseColorMode = effectiveReverseColorMode,
            imageRects = stableImageRects,
            textureBitmap = StableHolder(textureBitmap),
            textureAlpha = effectiveTextureAlpha,
            textureBlendMode = textureBlendMode
        )
    }
}

@Composable
private fun rememberPdfSelectionData(
    pageIndex: Int,
    showAllTextHighlights: Boolean,
    searchHighlightMode: SearchHighlightMode,
    customHighlightColors: Map<PdfHighlightColor, Color>,
    raster: PdfPageRaster,
    words: PdfPageWordSelection,
    marks: PdfPageMarks,
    isDarkMode: Boolean,
    centeringOffsetX: Float,
    centeringOffsetY: Float,
): PageSelectionData {
    val ttsHighlightColor = Color(0xFFFFECB3).copy(alpha = 0.4f)
    val allTextPageHighlightRects = marks.allTextPageHighlightRects

    val allTextPageHighlightColor = if (isDarkMode) {
        Color(0xFFFFEB3B).copy(alpha = 0.4f)
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0f)
    }

    val scrimColorForTextHighlight = if (isDarkMode) {
        Color.Transparent
    } else {
        Color.Black.copy(alpha = 0.4f)
    }

    val selectionHighlightColor = Color(0x6633B5E5)
    val mergedSelectionRects =
        remember(words.selectedWordScreenRects) { mergeRectsIntoLines(words.selectedWordScreenRects) }
    val mergedTtsHighlightRects =
        remember(raster.highlightedTextScreenRects) {
            mergeRectsIntoLines(raster.highlightedTextScreenRects)
        }
    val mergedAllTextPageHighlightRects =
        remember(allTextPageHighlightRects) {
            mergeRectsIntoLines(allTextPageHighlightRects)
        }

    val linkHighlightColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
    val pageLinks = marks.pageLinks
    val userHighlightScreenRects = marks.userHighlightScreenRects
    val mergedSearchFocusedRects = marks.searchFocusedRects
    val mergedSearchAllRects = marks.searchAllRects
    return remember(
        pageLinks,
        showAllTextHighlights,
        raster.actualBitmapWidthPx,
        raster.actualBitmapHeightPx,
        mergedAllTextPageHighlightRects,
        mergedTtsHighlightRects,
        mergedSelectionRects,
        centeringOffsetX,
        centeringOffsetY,
        linkHighlightColor,
        scrimColorForTextHighlight,
        allTextPageHighlightColor,
        ttsHighlightColor,
        selectionHighlightColor,
        pageIndex,
        mergedSearchFocusedRects,
        mergedSearchAllRects,
        searchHighlightMode,
        userHighlightScreenRects,
        customHighlightColors
    ) {
        PageSelectionData(
            pageLinks = StableHolder(pageLinks),
            showAllTextHighlights = showAllTextHighlights,
            actualBitmapWidthPx = raster.actualBitmapWidthPx,
            actualBitmapHeightPx = raster.actualBitmapHeightPx,
            mergedAllTextPageHighlightRects = StableHolder(
                mergedAllTextPageHighlightRects
            ),
            mergedTtsHighlightRects = StableHolder(mergedTtsHighlightRects),
            mergedSelectionRects = StableHolder(mergedSelectionRects),
            centeringOffsetX = centeringOffsetX,
            centeringOffsetY = centeringOffsetY,
            linkHighlightColor = linkHighlightColor,
            scrimColorForTextHighlight = scrimColorForTextHighlight,
            allTextPageHighlightColor = allTextPageHighlightColor,
            ttsHighlightColor = ttsHighlightColor,
            selectionHighlightColor = selectionHighlightColor,
            pageIndex = pageIndex,
            mergedSearchFocusedRects = StableHolder(mergedSearchFocusedRects),
            mergedSearchAllRects = StableHolder(mergedSearchAllRects),
            searchHighlightMode = searchHighlightMode,
            userHighlightScreenRects = StableHolder(userHighlightScreenRects),
            customHighlightColors = StableHolder(customHighlightColors)
        )
    }
}

@Composable
private fun PdfLoadingPage(
    placeholder: Bitmap?,
    mode: PdfReverseColorMode,
    raster: PdfPageRaster,
    protectedRects: List<android.graphics.Rect>,
) {
    val placeholderRenderBitmap = rememberPdfReverseBitmap(
        bitmap = placeholder,
        mode = mode,
        protectedRects = protectedRects,
        targetWidth = raster.actualBitmapWidthPx.takeIf { it > 0 } ?: placeholder?.width ?: 0,
        targetHeight = raster.actualBitmapHeightPx.takeIf { it > 0 } ?: placeholder?.height ?: 0,
    )
    if (placeholderRenderBitmap != null && !placeholderRenderBitmap.isRecycled) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (!placeholderRenderBitmap.isRecycled) {
                val canvasWidth = size.width
                val canvasHeight = size.height
                val bitmapWidth = placeholderRenderBitmap.width
                val bitmapHeight = placeholderRenderBitmap.height

                if (bitmapWidth <= 0 || bitmapHeight <= 0) return@Canvas

                val canvasAspectRatio = canvasWidth / canvasHeight
                val bitmapAspectRatio =
                    bitmapWidth.toFloat() / bitmapHeight.toFloat()

                val dstWidth: Float
                val dstHeight: Float

                if (bitmapAspectRatio > canvasAspectRatio) {
                    dstWidth = canvasWidth
                    dstHeight = dstWidth / bitmapAspectRatio
                } else {
                    dstHeight = canvasHeight
                    dstWidth = dstHeight * bitmapAspectRatio
                }

                val dstOffset = Offset(
                    x = (canvasWidth - dstWidth) / 2f,
                    y = (canvasHeight - dstHeight) / 2f
                )

                drawImage(
                    image = placeholderRenderBitmap.asImageBitmap(),
                    dstOffset = IntOffset(
                        dstOffset.x.roundToInt(), dstOffset.y.roundToInt()
                    ),
                    dstSize = IntSize(
                        dstWidth.roundToInt(), dstHeight.roundToInt()
                    )
                )
            }
        }
    }
}
