package io.github.fpqc.doxa.pdf

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.lerp
import io.github.fpqc.doxa.shared.pdf.PDF_MAX_ZOOM_SCALE
import io.github.fpqc.doxa.shared.ui.launchScrollPhysics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

private const val PDF_PAGINATION_PAN_FLING_MIN_VELOCITY = 600f
private const val PDF_PAGINATION_PAN_FLING_MULTIPLIER = 0.72f

internal fun PdfPageRaster.panBounds(scale: Float, viewport: IntSize) = Offset(
    (actualBitmapWidthPx * scale - viewport.width).coerceAtLeast(0f) / 2f,
    (actualBitmapHeightPx * scale - viewport.height).coerceAtLeast(0f) / 2f
)

internal fun Offset.clampToPage(bounds: Offset) = Offset(
    x.coerceIn(-bounds.x, bounds.x),
    y.coerceIn(-bounds.y, bounds.y)
)

internal fun PdfPageCamera.pinch(
    raster: PdfPageRaster,
    viewport: IntSize,
    pivot: Offset,
    zoom: Float,
    pan: Offset
) {
    val next = (scale * zoom).coerceIn(1f, PDF_MAX_ZOOM_SCALE)
    val ratio = next / scale
    val center = Offset(viewport.width / 2f, viewport.height / 2f)
    val target = offset * ratio + (pivot - center) * (1 - ratio) + pan
    offset = target.clampToPage(raster.panBounds(next, viewport))
    scale = next
}

internal fun PdfPageMotion.snapToBase(
    coroutineScope: CoroutineScope,
    camera: PdfPageCamera,
    onScaleChanged: (Float) -> Unit
) {
    coroutineScope.launch {
        try {
            isTransforming = true
            val startScale = camera.scale
            val startOffset = camera.offset
            Animatable(0f).animateTo(1f) {
                camera.scale = lerp(startScale, 1f, value)
                camera.offset = lerp(startOffset, Offset.Zero, value)
                onScaleChanged(camera.scale)
            }
        } finally {
            isTransforming = false
        }
    }
}

internal fun PdfPageMotion.fling(
    scope: CoroutineScope,
    camera: PdfPageCamera,
    bounds: Offset,
    velocity: Velocity,
    isScrollLocked: Boolean,
    decay: DecayAnimationSpec<Float>
) {
    val flingX = if (!isScrollLocked && abs(velocity.x) > PDF_PAGINATION_PAN_FLING_MIN_VELOCITY) {
        velocity.x * PDF_PAGINATION_PAN_FLING_MULTIPLIER
    } else {
        0f
    }
    val flingY = if (abs(velocity.y) > PDF_PAGINATION_PAN_FLING_MIN_VELOCITY) {
        velocity.y * PDF_PAGINATION_PAN_FLING_MULTIPLIER
    } else {
        0f
    }
    if (flingX == 0f && flingY == 0f) {
        camera.offset = camera.offset.clampToPage(bounds)
        return
    }
    val start = camera.offset
    trackFling(scope.launchScrollPhysics {
        if (flingX != 0f) launch {
            Animatable(start.x).animateDecay(flingX, decay) {
                camera.offset = camera.offset.copy(x = value.coerceIn(-bounds.x, bounds.x))
            }
        }
        if (flingY != 0f) launch {
            Animatable(start.y).animateDecay(flingY, decay) {
                camera.offset = camera.offset.copy(y = value.coerceIn(-bounds.y, bounds.y))
            }
        }
    })
}
