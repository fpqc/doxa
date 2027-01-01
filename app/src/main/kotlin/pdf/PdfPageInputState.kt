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
    var selectedWordScreenRects by mutableStateOf<List<Rect>>(emptyList())
    val startHandleContentPosition = mutableStateOf<Offset?>(null)
    val endHandleContentPosition = mutableStateOf<Offset?>(null)
    var customMenuState by mutableStateOf<CustomPdfMenuState?>(null)

    fun clear() {
        customMenuState = null
        selectionCharRange.value = null
        selectedWordScreenRects = emptyList()
        startHandleContentPosition.value = null
        endHandleContentPosition.value = null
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
    var eraserPosition by mutableStateOf<Offset?>(null)
    var showMagnifier by mutableStateOf(false)
    var magnifierBitmapCenterTarget by mutableStateOf(Offset.Zero)
}

@Stable
internal class PdfPageStroke {
    var resumeStrokeTiles by mutableStateOf<kotlinx.coroutines.Job?>(null)
    var isDrawingStroke by mutableStateOf(false)
}
