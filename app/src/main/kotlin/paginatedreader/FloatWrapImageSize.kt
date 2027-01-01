package io.github.fpqc.doxa.paginatedreader

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import io.github.fpqc.doxa.shared.reader.sharedNativeImageBaseWidthPx

internal fun computeImageRenderSizePx(
    block: ImageBlock,
    density: Density,
    maxWidthPx: Float,
    imageSizeMultiplier: Float,
    maxHeightPx: Float = Float.MAX_VALUE
): Pair<Float, Float> {
    val intrinsicWidth = block.intrinsicWidth
    val intrinsicHeight = block.intrinsicHeight
    if (intrinsicWidth == null || intrinsicHeight == null || intrinsicWidth <= 0f || intrinsicHeight <= 0f) {
        return 0f to 0f
    }

    val aspectRatio = intrinsicHeight / intrinsicWidth
    // Same base width the paginator measures with (`sharedNativeImageBaseWidthPx`):
    // a width the book declared for this image is its size, otherwise the image's
    // own size capped at the measure. Keep the two in lockstep or an image is
    // measured into one box and drawn into another.
    val baseWidth = sharedNativeImageBaseWidthPx(intrinsicWidth, block.style, density, maxWidthPx)

    var scaledWidth = baseWidth * imageSizeMultiplier
    if (block.style.maxWidth.isSpecified && block.style.maxWidth > 0.dp) {
        scaledWidth = scaledWidth.coerceAtMost(with(density) { block.style.maxWidth.toPx() } * imageSizeMultiplier)
    }
    scaledWidth = scaledWidth.coerceAtMost(maxWidthPx)

    // Contain-fit: mirror the paginator so render matches measurement.
    var scaledHeight = scaledWidth * aspectRatio
    if (scaledHeight > maxHeightPx) {
        scaledWidth = (maxHeightPx / aspectRatio).coerceAtLeast(0f)
        scaledHeight = scaledWidth * aspectRatio
    }

    return scaledWidth to scaledHeight
}
