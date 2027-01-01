package io.github.fpqc.doxa.pdf

import android.graphics.Rect
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import io.github.fpqc.doxa.ml.SpeechBubble
import kotlinx.coroutines.Job

@Stable
internal class PdfPageRaster(targetPageId: String) {
    @Composable
    fun rememberInputScope() = key(this) { rememberCoroutineScope() }

    var highlightedTextScreenRects by mutableStateOf<List<Rect>>(emptyList())
    var bitmapState by mutableStateOf(PdfThumbnailCache.get(targetPageId))
    var currentRenderedPageId by mutableStateOf<String?>(null)
    var isLoadingPage by mutableStateOf(true)
    var pageErrorMessage by mutableStateOf<String?>(null)
    var tiles by mutableStateOf<List<PdfTile>>(emptyList())
    var actualBitmapWidthPx by mutableIntStateOf(0)
    var actualBitmapHeightPx by mutableIntStateOf(0)
    var currentPageRotation by mutableIntStateOf(0)
}

@Stable
internal class PdfPageCamera(initialCamera: Pair<Float, Offset>) {
    var hasAppliedLockedPaginationState by mutableStateOf(initialCamera.second != Offset.Zero || initialCamera.first != 1f)
    var keyboardAdjustmentOriginalOffset by mutableStateOf<Float?>(null)
    var scale by mutableFloatStateOf(initialCamera.first)
    var offset by mutableStateOf(initialCamera.second)
    var isOneHandZooming by mutableStateOf(false)
}

@Stable
internal class PdfPageWordSelection {
    val selectionCharRange = mutableStateOf<Pair<Int, Int>?>(null)
    var activeDraggingHandle by mutableStateOf<Handle?>(null)
        private set
    var selectedWordScreenRects by mutableStateOf<List<Rect>>(emptyList())
        private set
    val startHandleContentPosition = mutableStateOf<Offset?>(null)
    val endHandleContentPosition = mutableStateOf<Offset?>(null)
    var customMenuState by mutableStateOf<CustomPdfMenuState?>(null)

    private var revision = 0L

    fun beginDrag(handle: Handle): Long {
        revision++
        customMenuState = null
        activeDraggingHandle = handle
        return revision
    }

    fun applyDrag(request: Long, previous: Pair<Int, Int>, update: PdfDragSelectionUpdate) {
        if (request != revision || selectionCharRange.value !== previous) return
        activeDraggingHandle = update.activeHandle
        selectionCharRange.value = update.range
        setGeometry(update.screenRects)
    }

    fun finishDrag(request: Long, menu: PdfDragMenu?) {
        if (request != revision) return
        revision++
        activeDraggingHandle = null
        menu?.let { (range, text) -> showMenu(range, text) }
    }

    fun clear() {
        revision++
        activeDraggingHandle = null
        customMenuState = null
        selectionCharRange.value = null
        setGeometry(emptyList())
    }

    fun beginLongPress(): Long {
        clear()
        return revision
    }

    fun finishLongPress(request: Long, selection: PdfLongPressSelection?) {
        if (request != revision || customMenuState != null) return
        if (selection == null || selection.text.isNullOrBlank() || selection.screenRects.isEmpty()) return
        selectionCharRange.value = selection.range
        setGeometry(selection.screenRects)
        showMenu(selection.range, selection.text)
    }

    fun setGeometry(rects: List<Rect>) {
        selectedWordScreenRects = rects
        startHandleContentPosition.value = rects.firstOrNull()?.let { Offset(it.left.toFloat(), it.bottom.toFloat()) }
        endHandleContentPosition.value = rects.lastOrNull()?.let { Offset(it.right.toFloat(), it.bottom.toFloat()) }
    }

    fun magnifierTarget(handle: Handle): Offset? {
        val rect = when (handle) {
            Handle.START -> selectedWordScreenRects.firstOrNull()
            Handle.END -> selectedWordScreenRects.lastOrNull()
        } ?: return null
        val x = if (handle == Handle.START) rect.left else rect.right
        return Offset(x.toFloat(), rect.exactCenterY())
    }

    // An async read can finish after dismissal and even after reselecting the same text.
    fun showMenu(range: Pair<Int, Int>, text: String?) {
        if (selectionCharRange.value !== range) return
        if (text.isNullOrBlank() || selectedWordScreenRects.isEmpty()) {
            customMenuState = null
            return
        }
        val anchor = Rect(selectedWordScreenRects.first())
        selectedWordScreenRects.forEach { anchor.union(it) }
        customMenuState = CustomPdfMenuState(selectedText = text, anchorRect = anchor, charRange = range)
    }
}

@Stable
internal class PdfPageBubbles {
    var detectedBubbles by mutableStateOf<List<SpeechBubble>>(emptyList())
    var expandedBubbleIndex by mutableIntStateOf(-1)
    var animatingBubbleIndex by mutableIntStateOf(-1)
    val bubbleExpansionProgress = Animatable(0f)
    var isDetectingBubbles by mutableStateOf(false)
    var expandedBubbleRender by mutableStateOf<ExpandedBubbleRender?>(null)
    var previousBubbleMode by mutableStateOf(false)
}

@Stable
internal class PdfPageMotion(slotCoordinates: MutableState<LayoutCoordinates?>) {
    var isStylusEraserOverride by mutableStateOf(false)
    var layoutCoordinates by slotCoordinates
    var isTransforming by mutableStateOf(false)
    var isPaginationPageGestureActive by mutableStateOf(false)
    var isPageTileRenderIdleCooldownActive by mutableStateOf(false)
    var paginationPanFlingJob by mutableStateOf<Job?>(null)
        private set

    fun cancelFling() {
        paginationPanFlingJob?.cancel()
        paginationPanFlingJob = null
    }

    fun trackFling(job: Job) {
        paginationPanFlingJob = job
        job.invokeOnCompletion {
            // A cancelled fling can finish after the next gesture launches its own.
            if (paginationPanFlingJob === job) paginationPanFlingJob = null
        }
    }

    var eraserPosition by mutableStateOf<Offset?>(null)
}

@Stable
internal class PdfPageStroke {
    var resumeStrokeTiles by mutableStateOf<kotlinx.coroutines.Job?>(null)
    var isDrawingStroke by mutableStateOf(false)
}
