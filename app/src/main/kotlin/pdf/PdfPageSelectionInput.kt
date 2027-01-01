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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import io.github.fpqc.doxa.R
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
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
            val handleTouchWidthPx = handleTouchWidthPxState.value
            val handleTouchHeightPx = handleTouchHeightPxState.value

            fun touchesHandle(position: Offset?): Boolean {
                val center = position?.let(contentToScreenCoordinates) ?: return false
                return Rect(
                    (center.x - handleTouchWidthPx / 2).toInt(),
                    center.y.toInt(),
                    (center.x + handleTouchWidthPx / 2).toInt(),
                    (center.y + handleTouchHeightPx).toInt()
                ).contains(down.position.x.toInt(), down.position.y.toInt())
            }

            val pressedHandle = when {
                touchesHandle(words.startHandleContentPosition.value) -> Handle.START
                touchesHandle(words.endHandleContentPosition.value) -> Handle.END
                else -> null
            }
            if (pressedHandle != null) {
                val request = words.beginDrag(pressedHandle)
                down.consume()
                val positions = Channel<Offset>(Channel.CONFLATED)
                val worker = coroutineScope.launch {
                    if (isPdfPage) {
                        words.followDrag(request, positions, raster, pdfDocumentItem, pdfPageIndex)
                    } else {
                        words.finishDrag(request, null)
                    }
                }

                var released = false
                try {
                    released = drag(down.id) { change ->
                        positions.trySend(screenToContentCoordinates(change.position))
                        change.consume()
                    }
                } finally {
                    positions.close()
                    if (!released) {
                        worker.cancel()
                        words.finishDrag(request, null)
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
                    val request = words.beginLongPress()
                    if (isPdfPage) {
                        val touch = screenToContentCoordinates(down.position)
                        coroutineScope.launch {
                            try {
                                val selection = raster.lookupWord(pdfDocumentItem, pdfPageIndex, touch)
                                words.finishLongPress(request, selection)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Timber.e(
                                    e,
                                    "Error during long press text selection on page $pageIndex"
                                )
                                raster.pageErrorMessage = context.getString(
                                    R.string.error_selection,
                                    e.readablePdfErrorDetail()
                                )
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
