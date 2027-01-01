package io.github.fpqc.doxa.pdf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp
import io.github.fpqc.doxa.shared.pdf.PDF_MAX_ZOOM_SCALE
import io.github.fpqc.doxa.shared.pdf.pdfDoubleTapTargetScale

// Split-pane cameras use their reader origin, not the window origin.
internal fun PdfPageMotion.readerPivot(reader: LayoutCoordinates?, tap: Offset): Offset {
    val page = layoutCoordinates?.takeIf { it.isAttached } ?: return tap
    return if (reader?.isAttached == true) reader.localPositionOf(page, tap) else page.localToRoot(tap)
}

internal suspend fun PdfPageCamera.zoomAtTap(
    motion: PdfPageMotion,
    raster: PdfPageRaster,
    viewport: IntSize,
    tap: Offset,
    onScaleChanged: (Float) -> Unit
) {
    val startScale = scale
    val startOffset = offset
    val targetScale = pdfDoubleTapTargetScale(startScale)
    val targetOffset = if (targetScale <= 1.1f) Offset.Zero else raster.zoomOffset(
        viewport, startScale, targetScale, startOffset, tap
    )
    try {
        motion.isTransforming = true
        Animatable(0f).animateTo(1f, animationSpec = tween(durationMillis = 300)) {
            scale = lerp(startScale, targetScale, value)
            offset = lerp(startOffset, targetOffset, value)
            onScaleChanged(scale)
        }
        if (scale <= 1.05f) {
            scale = 1f
            offset = Offset.Zero
            onScaleChanged(scale)
        }
    } finally {
        motion.isTransforming = false
    }
}

internal fun PdfPageCamera.dragZoom(
    raster: PdfPageRaster,
    viewport: IntSize,
    startScale: Float,
    startOffset: Offset,
    drag: Float,
    distance: Float
) {
    val pivot = Offset(viewport.width / 2f, viewport.height / 2f)
    scale = pdfOneHandZoomScale(startScale, drag, distance, 1f, PDF_MAX_ZOOM_SCALE)
    offset = raster.zoomOffset(viewport, startScale, scale, startOffset, pivot)
}

private fun PdfPageRaster.zoomOffset(
    viewport: IntSize,
    startScale: Float,
    targetScale: Float,
    startOffset: Offset,
    pivot: Offset
) = centeredPdfCameraOffsetForScaleChange(
    previousScale = startScale,
    nextScale = targetScale,
    previousOffset = startOffset,
    pivot = pivot,
    viewportSize = Size(viewport.width.toFloat(), viewport.height.toFloat()),
    contentSize = Size(actualBitmapWidthPx.toFloat(), actualBitmapHeightPx.toFloat())
)
