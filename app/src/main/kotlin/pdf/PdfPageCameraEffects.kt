package io.github.fpqc.doxa.pdf

import androidx.compose.ui.unit.Density
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import timber.log.Timber
import kotlin.math.abs

@Composable
internal fun BoxWithConstraintsScope.PdfPageCameraEffects(
    pageIndex: Int,
    onScaleChanged: (Float) -> Unit,
    externalScale: Float,
    isZoomEnabled: Boolean,
    zoomResetViewport: Pair<Dp, Dp>?,
    isVerticalScroll: Boolean,
    isEditMode: Boolean,
    selectedTool: InkType,
    richTextController: RichTextController?,
    isScrollLocked: Boolean,
    lockedState: Triple<Float, Float, Float>?,
    density: Density,
    camera: PdfPageCamera,
    raster: PdfPageRaster
) {
    val imeInsets = WindowInsets.ime
    val screenHeight = constraints.maxHeight.toFloat()

    val imeBottom = imeInsets.getBottom(density)
    LaunchedEffect(
        raster, richTextController?.cursorPageIndex, richTextController?.cursorRectInPage,
        imeBottom, pageIndex, screenHeight, isEditMode, selectedTool, density,
    ) {
        adjustKeyboardOffset(
            pageIndex, externalScale, isZoomEnabled, isVerticalScroll, isEditMode, selectedTool,
            richTextController, density, camera, raster, imeBottom, screenHeight,
        )
    }

    ObserveZoomReset(
        pageIndex, onScaleChanged, zoomResetViewport, isVerticalScroll, isScrollLocked, lockedState,
        camera, raster,
    )
}

private fun adjustKeyboardOffset(
    pageIndex: Int,
    externalScale: Float,
    isZoomEnabled: Boolean,
    isVerticalScroll: Boolean,
    isEditMode: Boolean,
    selectedTool: InkType,
    richTextController: RichTextController?,
    density: Density,
    camera: PdfPageCamera,
    raster: PdfPageRaster,
    imeBottom: Int,
    screenHeight: Float,
) {
    val controller = richTextController ?: return


    if (imeBottom == 0 || !isEditMode || selectedTool != InkType.TEXT) {
        if (camera.keyboardAdjustmentOriginalOffset != null) {
            Timber.tag("KeyboardAdjust")
                .i("Restoring original offset: ${camera.keyboardAdjustmentOriginalOffset}")
            if (isZoomEnabled && !isVerticalScroll) {
                camera.offset = camera.offset.copy(y = camera.keyboardAdjustmentOriginalOffset!!)
            }
            camera.keyboardAdjustmentOriginalOffset = null
        }
        return
    }

    val cursorPage = controller.cursorPageIndex
    val cursorRect = controller.cursorRectInPage

    if (cursorPage == pageIndex && cursorRect != null) {
        if (camera.keyboardAdjustmentOriginalOffset == null) {
            camera.keyboardAdjustmentOriginalOffset = camera.offset.y
            Timber.tag("KeyboardAdjust").i("Snapshot original offset: ${camera.offset.y}")
        }

        val baseOffsetY = camera.keyboardAdjustmentOriginalOffset!!

        val currentScale = if (isZoomEnabled && !isVerticalScroll) camera.scale else externalScale
        val currentOffset =
            if (isZoomEnabled && !isVerticalScroll) camera.offset.copy(y = baseOffsetY)
            else Offset.Zero

        val contentHeight = raster.actualBitmapHeightPx * currentScale
        val centeringY = (screenHeight - contentHeight) / 2f

        val cursorTopInPage = cursorRect.top * currentScale
        val cursorBottomInPage = cursorRect.bottom * currentScale

        val cursorScreenTop = centeringY + currentOffset.y + cursorTopInPage
        val cursorScreenBottom = centeringY + currentOffset.y + cursorBottomInPage

        val topSafeBuffer = with(density) { 80.dp.toPx() }

        val visibleBottom = screenHeight - imeBottom

        var targetAdjustment = 0f

        if (cursorScreenBottom > visibleBottom) {
            targetAdjustment = visibleBottom - cursorScreenBottom
        } else if (cursorScreenTop < topSafeBuffer) {
            targetAdjustment = topSafeBuffer - cursorScreenTop
        }


        if (kotlin.math.abs(targetAdjustment) > 1f && isZoomEnabled && !isVerticalScroll) {
            val finalTargetY = baseOffsetY + targetAdjustment

            if (camera.offset.y != finalTargetY) {
                        camera.offset = camera.offset.copy(y = finalTargetY)
            }
        } else if (kotlin.math.abs(targetAdjustment) <= 1f && camera.offset.y != baseOffsetY) {
            Timber.tag("KeyboardAdjust")
                .i("Cursor visible, restoring base. NewY=$baseOffsetY")
            camera.offset = camera.offset.copy(y = baseOffsetY)
        }
    }
}

@Composable
private fun BoxWithConstraintsScope.ObserveZoomReset(
    pageIndex: Int,
    onScaleChanged: (Float) -> Unit,
    zoomResetViewport: Pair<Dp, Dp>?,
    isVerticalScroll: Boolean,
    isScrollLocked: Boolean,
    lockedState: Triple<Float, Float, Float>?,
    camera: PdfPageCamera,
    raster: PdfPageRaster,
) {
    var previousZoomResetViewport by remember { mutableStateOf<Pair<Dp, Dp>?>(null) }
    val currentZoomResetViewport = resolvePdfPageZoomResetViewport(
        stableHostViewport = zoomResetViewport,
        pageViewport = this.maxWidth to this.maxHeight,
    )

    LaunchedEffect(
        raster,
        pageIndex, currentZoomResetViewport, isScrollLocked, lockedState
    ) {
        val currentViewportSize = currentZoomResetViewport
        val previousViewportSize = previousZoomResetViewport
        val orientationChanged = previousViewportSize != null &&
            (previousViewportSize.first > previousViewportSize.second) !=
            (currentViewportSize.first > currentViewportSize.second)
        previousZoomResetViewport = currentViewportSize

        if (isScrollLocked && !isVerticalScroll) {
            if (orientationChanged) {
                camera.scale = 1f
                camera.offset = Offset.Zero
                camera.hasAppliedLockedPaginationState = true
                Timber.tag("PdfLockDiagnostic").i(
                    "Orientation changed while locked; reset paginated zoom to fit on page $pageIndex"
                )
                pdfSplitZoomDiag(
                    "page.lockedOrientationReset page=$pageIndex viewport=$previousViewportSize" +
                        "-> $currentViewportSize scale=1f"
                )
            } else if (lockedState != null) {
                camera.scale = lockedState.first
                camera.offset = Offset(lockedState.second, lockedState.third)
                camera.hasAppliedLockedPaginationState = true
                pdfSplitZoomDiag(
                    "page.lockedApply page=$pageIndex scale=${camera.scale.diagF()} " +
                        "viewport=$currentViewportSize"
                )
            } else {
                camera.hasAppliedLockedPaginationState = true
            }
            onScaleChanged(camera.scale)
        } else if (!isScrollLocked && !isVerticalScroll) {
            camera.hasAppliedLockedPaginationState = false
            pdfSplitZoomDiag(
                "page.viewportReset page=$pageIndex wasScale=${camera.scale.diagF()} " +
                    "viewport=$previousViewportSize -> $currentViewportSize resetTo=1f"
            )
            camera.scale = 1f
            camera.offset = Offset.Zero
            onScaleChanged(1f)
        }
    }
}
