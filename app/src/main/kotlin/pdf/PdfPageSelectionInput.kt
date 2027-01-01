package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.State
import androidx.compose.ui.platform.ViewConfiguration
import kotlinx.coroutines.CoroutineScope
import android.content.Context
import android.graphics.Rect
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import io.github.fpqc.doxa.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.coroutines.cancellation.CancellationException

@Composable
internal fun Modifier.pdfSelectionInput(
    pageIndex: Int,
    isVerticalScroll: Boolean,
    isEditMode: Boolean,
    pdfDocumentItem: ReaderDocument,
    raster: PdfPageRaster,
    context: Context,
    viewConfiguration: ViewConfiguration,
    coroutineScope: CoroutineScope,
    motion: PdfPageMotion,
    camera: PdfPageCamera,
    isPdfPage: Boolean,
    pdfPageIndex: Int,
    handleTouchWidthPxState: State<Float>,
    handleTouchHeightPxState: State<Float>,
    words: PdfPageWordSelection,
    centeringOffsetXState: State<Float>,
    centeringOffsetYState: State<Float>,
    inputScale: Float,
    inputOffset: Offset,
    screenToContentCoordinates: (Offset) -> Offset,
    contentToScreenCoordinates: (Offset) -> Offset
): Modifier {
    val centeringOffsetX by centeringOffsetXState
    val centeringOffsetY by centeringOffsetYState
    val latestIsOneHandZooming by rememberUpdatedState(camera.isOneHandZooming)
    // A page replacement invalidates the detector. Renders within that page keep the same owner.
    return this.pointerInput(
        raster,
        pdfDocumentItem,
        pageIndex,
        raster.actualBitmapWidthPx,
        raster.actualBitmapHeightPx,
        raster.currentPageRotation,
        centeringOffsetX,
        centeringOffsetY,
        camera.scale,
        camera.offset,
        motion.isTransforming,
        isVerticalScroll,
        inputScale,
        inputOffset,
        isEditMode
    ) {
        if (motion.isTransforming) return@pointerInput
        if (isEditMode) return@pointerInput

        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var dragStartedOnHandle = false
            val shp = words.startHandleContentPosition.value
            val ehp = words.endHandleContentPosition.value
            val handleTouchWidthPx = handleTouchWidthPxState.value
            val handleTouchHeightPx = handleTouchHeightPxState.value

            if (shp != null) {
                val handleScreenPos = contentToScreenCoordinates(shp)
                val handleRect = Rect(
                    (handleScreenPos.x - handleTouchWidthPx / 2).toInt(),
                    handleScreenPos.y.toInt(),
                    (handleScreenPos.x + handleTouchWidthPx / 2).toInt(),
                    (handleScreenPos.y + handleTouchHeightPx).toInt()
                )
                if (handleRect.contains(
                        down.position.x.toInt(), down.position.y.toInt()
                    )
                ) {
                    words.activeDraggingHandle = Handle.START
                    dragStartedOnHandle = true
                    down.consume()
                    words.customMenuState = null
                    Timber.d("PointerInput: Press on START teardrop handle")
                }
            }

            if (!dragStartedOnHandle && ehp != null) {
                val handleScreenPos = contentToScreenCoordinates(ehp)
                val handleRect = Rect(
                    (handleScreenPos.x - handleTouchWidthPx / 2).toInt(),
                    handleScreenPos.y.toInt(),
                    (handleScreenPos.x + handleTouchWidthPx / 2).toInt(),
                    (handleScreenPos.y + handleTouchHeightPx).toInt()
                )
                if (handleRect.contains(
                        down.position.x.toInt(), down.position.y.toInt()
                    )
                ) {
                    words.activeDraggingHandle = Handle.END
                    dragStartedOnHandle = true
                    down.consume()
                    words.customMenuState = null
                    Timber.d("PointerInput: Press on END teardrop handle")
                }
            }

            if (dragStartedOnHandle) {
                Timber.d(
                    "PointerInput: Drag started on handle ${words.activeDraggingHandle}"
                )
                motion.showMagnifier = true
                words.customMenuState = null

                val rects = words.selectedWordScreenRects
                // (keep the magnifier target logic here as
                // is)
                if (rects.isNotEmpty()) {
                    val relevantRect = when (words.activeDraggingHandle) {
                        Handle.START -> rects.first()
                        Handle.END -> rects.last()
                        else -> null
                    }
                    val handlePos = when (words.activeDraggingHandle) {
                        Handle.START -> words.startHandleContentPosition.value
                        Handle.END -> words.endHandleContentPosition.value
                        else -> null
                    }
                    if (relevantRect != null && handlePos != null) {
                        motion.magnifierBitmapCenterTarget = Offset(
                            x = handlePos.x, y = relevantRect.exactCenterY()
                        )
                    }
                } else {
                    val initialHandlePos = when (words.activeDraggingHandle) {
                        Handle.START -> words.startHandleContentPosition.value
                        Handle.END -> words.endHandleContentPosition.value
                        else -> null
                    }
                    initialHandlePos?.let { contentPos ->
                        motion.magnifierBitmapCenterTarget = contentPos
                    }
                }

                val dragEventChannel = Channel<Offset>(Channel.CONFLATED)

                val dragWorker = coroutineScope.launch(Dispatchers.IO) {
                    var pageForDrag: ReaderPage? = null
                    var textPageForDrag: ReaderTextPage? = null
                    var pageCharCountForDrag = 0

                    PdfiumEngineProvider.beginForegroundInteraction()
                    try {
                        if (isPdfPage) {
                            PdfiumEngineProvider.withPdfium {
                                pageForDrag = pdfDocumentItem.openPage(pdfPageIndex)
                                textPageForDrag = pageForDrag?.openTextPage()
                                pageCharCountForDrag =
                                    textPageForDrag?.textPageCountChars() ?: 0
                            }
                        }

                        for (dragPosition in dragEventChannel) {
                            if (words.activeDraggingHandle != null) {
                                val pDrag = pageForDrag
                                val tDrag = textPageForDrag
                                val dragHandle = words.activeDraggingHandle
                                val currentRange = words.selectionCharRange.value
                                if (pDrag != null && tDrag != null &&
                                    dragHandle != null && currentRange != null
                                ) {
                                    val touchInContentCoords =
                                        screenToContentCoordinates(dragPosition)
                                    val update = PdfiumEngineProvider.withPdfium {
                                        resolvePdfiumDragSelectionUpdate(
                                            page = pDrag,
                                            textPage = tDrag,
                                            touchInContent = touchInContentCoords,
                                            pageCharCount = pageCharCountForDrag,
                                            currentRange = currentRange,
                                            activeHandle = dragHandle,
                                            bitmapWidth = raster.actualBitmapWidthPx,
                                            bitmapHeight = raster.actualBitmapHeightPx,
                                            rotation = raster.currentPageRotation
                                        )
                                    }
                                    if (update != null) {
                                        withContext(Dispatchers.Main) {
                                            words.activeDraggingHandle = update.activeHandle
                                            words.selectionCharRange.value = update.range
                                            words.selectedWordScreenRects = update.screenRects
                                            if (update.screenRects.isNotEmpty()) {
                                                val firstRect = update.screenRects.first()
                                                val lastRect = update.screenRects.last()
                                                words.startHandleContentPosition.value =
                                                    Offset(
                                                        firstRect.left.toFloat(),
                                                        firstRect.bottom.toFloat()
                                                    )
                                                words.endHandleContentPosition.value =
                                                    Offset(
                                                        lastRect.right.toFloat(),
                                                        lastRect.bottom.toFloat()
                                                    )
                                                val relevantRect =
                                                    when (words.activeDraggingHandle) {
                                                        Handle.START -> firstRect
                                                        Handle.END -> lastRect
                                                        null -> null
                                                    }
                                                val handleContentPos =
                                                    when (words.activeDraggingHandle) {
                                                        Handle.START -> words.startHandleContentPosition.value
                                                        Handle.END -> words.endHandleContentPosition.value
                                                        null -> null
                                                    }
                                                if (relevantRect != null && handleContentPos != null) {
                                                    motion.magnifierBitmapCenterTarget = Offset(
                                                        x = handleContentPos.x,
                                                        y = relevantRect.exactCenterY()
                                                    )
                                                }
                                            } else {
                                                words.startHandleContentPosition.value = null
                                                words.endHandleContentPosition.value = null
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Timber.e(e, "Error during handle drag worker")
                    } finally {
                        PdfiumEngineProvider.endForegroundInteraction()
                        withContext(NonCancellable) {
                            withContext(Dispatchers.IO) {
                                try {
                                    textPageForDrag?.close()
                                } catch (_: Exception) {
                                }
                                try {
                                    pageForDrag?.close()
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }

                try {
                    drag(down.id) { change ->
                        dragEventChannel.trySend(change.position)
                        change.consume()
                    }
                } finally {
                    dragEventChannel.close()
                }
                dragWorker.invokeOnCompletion {
                    coroutineScope.launch {
                        if (words.selectionCharRange.value != null && words.selectedWordScreenRects.isNotEmpty()) {
                            val currentRange = words.selectionCharRange.value!!
                            var pageForMenu: ReaderPage? = null
                            var textPageForMenu: ReaderTextPage? = null
                            try {
                                val text = withContext(Dispatchers.IO) {
                                    PdfiumEngineProvider.withPdfiumForegroundInteraction {
                                        PdfiumEngineProvider.withPdfium {
                                            pageForMenu = pdfDocumentItem.openPage(pdfPageIndex)
                                            textPageForMenu = pageForMenu?.openTextPage()
                                            textPageForMenu?.textPageGetText(
                                                currentRange.first,
                                                currentRange.second - currentRange.first
                                            )
                                        }
                                    }
                                }
                                if (!text.isNullOrBlank()) {
                                    val combinedRect = Rect(words.selectedWordScreenRects.first())
                                    words.selectedWordScreenRects.forEach { combinedRect.union(it) }

                                    words.customMenuState = CustomPdfMenuState(
                                        selectedText = text,
                                        anchorRect = combinedRect,
                                        charRange = currentRange
                                    )
                                    Timber.d(
                                        "Menu shown after drag. Anchor: ${words.customMenuState?.anchorRect}"
                                    )
                                } else {
                                    words.customMenuState = null
                                }
                            } catch (e: Exception) {
                                Timber.e(
                                    e, "Error fetching text for menu after drag"
                                )
                                words.customMenuState = null
                            } finally {
                                withContext(NonCancellable) {
                                    withContext(Dispatchers.IO) {
                                        try {
                                            textPageForMenu?.close()
                                        } catch (_: Exception) {
                                        }
                                        try {
                                            pageForMenu?.close()
                                        } catch (_: Exception) {
                                        }
                                    }
                                }
                            }
                        } else {
                            words.customMenuState = null
                        }
                        words.activeDraggingHandle = null
                        motion.showMagnifier = false
                        Timber.d(
                            "PointerInput: Drag on handle completed/cancelled. Menu state: ${words.customMenuState}"
                        )
                    }
                }
            } else {
                val longPressTimeout = viewConfiguration.longPressTimeoutMillis
                try {
                    withTimeout(longPressTimeout) {
                        waitForUpOrCancellation()
                    }
                } catch (_: PointerEventTimeoutCancellationException) {
                    if (latestIsOneHandZooming) {
                        waitForUpOrCancellation()?.consume()
                        return@awaitEachGesture
                    }
                    down.consume()
                    Timber.d(
                        "PointerInput: Long press detected at screen position ${down.position}"
                    )
                    words.selectionCharRange.value = null
                    words.customMenuState = null
                    motion.showMagnifier = false

                    coroutineScope.launch {
                        var tempPage: ReaderPage? = null
                        var tempTextPage: ReaderTextPage? = null
                        try {
                            if (!isPdfPage) return@launch

                            val touchInContentCoords = screenToContentCoordinates(down.position)
                            Timber.d("Long press: initial touch in content coords: $touchInContentCoords")

                            if (touchInContentCoords.x < 0 || touchInContentCoords.x > raster.actualBitmapWidthPx || touchInContentCoords.y < 0 || touchInContentCoords.y > raster.actualBitmapHeightPx) {
                                Timber.d("Long press: Touch point outside bitmap bounds.")
                                return@launch
                            }

                            var pdfiumSelectionSuccessful = false
                            val pdfiumSelection = withContext(Dispatchers.IO) {
                                PdfiumEngineProvider.withPdfiumForegroundInteraction {
                                    PdfiumEngineProvider.withPdfium {
                                        val openedPage = pdfDocumentItem.openPage(pdfPageIndex)
                                        tempPage = openedPage
                                        val openedTextPage = openedPage?.openTextPage()
                                        tempTextPage = openedTextPage
                                        if (openedPage == null || openedTextPage == null) {
                                            return@withPdfium null
                                        }

                                        val pdfCoords = openedPage.mapDeviceCoordsToPage(
                                            startX = 0,
                                            startY = 0,
                                            sizeX = raster.actualBitmapWidthPx,
                                            sizeY = raster.actualBitmapHeightPx,
                                            rotate = raster.currentPageRotation,
                                            deviceX = touchInContentCoords.x.toInt(),
                                            deviceY = touchInContentCoords.y.toInt()
                                        )
                                        val charTolerance = 5.0
                                        val charIndex = openedTextPage.textPageGetCharIndexAtPos(
                                            x = pdfCoords.x.toDouble(),
                                            y = pdfCoords.y.toDouble(),
                                            xTolerance = charTolerance,
                                            yTolerance = charTolerance
                                        )
                                        if (charIndex == -1) return@withPdfium null

                                        val pageCharCount = openedTextPage.textPageCountChars()
                                        val wordBoundaries = findWordBoundaries(
                                            openedTextPage, charIndex, pageCharCount
                                        ) ?: return@withPdfium null
                                        val screenRects = computePdfSelectionScreenRects(
                                            page = openedPage,
                                            textPage = openedTextPage,
                                            charRange = wordBoundaries,
                                            bitmapWidth = raster.actualBitmapWidthPx,
                                            bitmapHeight = raster.actualBitmapHeightPx,
                                            rotation = raster.currentPageRotation
                                        )
                                        val selectedText = if (screenRects.isNotEmpty()) {
                                            openedTextPage.textPageGetText(
                                                wordBoundaries.first,
                                                wordBoundaries.second - wordBoundaries.first
                                            )
                                        } else {
                                            null
                                        }
                                        PdfLongPressSelection(
                                            range = wordBoundaries,
                                            screenRects = screenRects,
                                            text = selectedText
                                        )
                                    }
                                }
                            }

                            if (pdfiumSelection != null) {
                                val selection = pdfiumSelection
                                withContext(Dispatchers.Main) {
                                    words.selectionCharRange.value = selection.range
                                    words.selectedWordScreenRects = selection.screenRects
                                    if (selection.screenRects.isNotEmpty()) {
                                        val firstRect = selection.screenRects.first()
                                        val lastRect = selection.screenRects.last()
                                        words.startHandleContentPosition.value =
                                            Offset(firstRect.left.toFloat(), firstRect.bottom.toFloat())
                                        words.endHandleContentPosition.value =
                                            Offset(lastRect.right.toFloat(), lastRect.bottom.toFloat())
                                        val text = selection.text
                                        if (!text.isNullOrBlank()) {
                                            val combinedRect = Rect(firstRect)
                                            selection.screenRects.forEach { combinedRect.union(it) }
                                            words.customMenuState = CustomPdfMenuState(
                                                selectedText = text,
                                                anchorRect = combinedRect,
                                                charRange = selection.range
                                            )
                                            pdfiumSelectionSuccessful = true
                                            Timber.d(
                                                "Long press: PDFIUM selection successful. Menu: ${words.customMenuState?.anchorRect}"
                                            )
                                        }
                                    } else {
                                        words.startHandleContentPosition.value = null
                                        words.endHandleContentPosition.value = null
                                    }
                                }
                            }

                            if (!pdfiumSelectionSuccessful) {
                                words.customMenuState = null
                                words.selectionCharRange.value = null
                                words.selectedWordScreenRects = emptyList()
                            }
                        } catch (e: Exception) {
                            Timber.e(
                                e,
                                "Error during long press text selection on page $pageIndex"
                            )
                            raster.pageErrorMessage = context.getString(
                                R.string.error_selection,
                                e.readablePdfErrorDetail()
                            )
                            words.customMenuState = null
                            words.selectionCharRange.value = null
                            words.selectedWordScreenRects = emptyList()
                        } finally {
                            withContext(NonCancellable) {
                                withContext(Dispatchers.IO) {
                                    try {
                                        tempTextPage?.close()
                                    } catch (_: Exception) {
                                    }
                                    try {
                                        tempPage?.close()
                                    } catch (_: Exception) {
                                    }
                                }
                            }
                        }
                    }
                    val longPressInteractionEndEvent = waitForUpOrCancellation()
                    longPressInteractionEndEvent?.consume()
                    Timber.d(
                        "PointerInput: Long press interaction's 'up' event consumed."
                    )
                }
            }
        }
    }
}
