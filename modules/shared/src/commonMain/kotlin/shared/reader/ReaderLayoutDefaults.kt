package io.github.fpqc.doxa.shared.reader

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import io.github.fpqc.doxa.paginatedreader.BlockStyle
import io.github.fpqc.doxa.paginatedreader.intrinsicImageWidthPx
import io.github.fpqc.doxa.paginatedreader.isProportionalImageWidth

internal fun SharedReaderTextAlign.toComposeTextAlign(): TextAlign {
    return when (this) {
        SharedReaderTextAlign.START -> TextAlign.Start
        SharedReaderTextAlign.LEFT -> TextAlign.Left
        SharedReaderTextAlign.RIGHT -> TextAlign.Right
        SharedReaderTextAlign.JUSTIFY -> TextAlign.Justify
        SharedReaderTextAlign.CENTER -> TextAlign.Center
    }
}

/** The reader's alignment as a paragraph override, or null where it expressed none. */
internal fun SharedReaderTextAlign.toComposeTextAlignOverride(): TextAlign? =
    takeUnless { it == SharedReaderTextAlign.START }?.toComposeTextAlign()

/**
 * The width an image lays out at before the reader's image scale, given the
 * publication's own CSS for it.
 *
 * - A CSS `width` that is a percentage (`60%`) or an absolute length is the
 *   publisher stating a size, so it wins as-is, capped at the content width.
 *   This is what makes a book's `figure img { width: 75% }` actually larger
 *   than the picture's own pixel size on a wide measure.
 * - Otherwise the image is contained: the image's own size is the base (see
 *   [intrinsicImageWidthPx]), capped at the content width.
 */
fun sharedNativeImageBaseWidthPx(
    intrinsicWidth: Float,
    style: BlockStyle,
    density: Density,
    maxWidthPx: Float
): Float {
    if (style.width.isSpecified && style.width > 0.dp) {
        val specifiedPx = with(density) { style.width.toPx() }.coerceAtMost(maxWidthPx)
        // A `width` declared for the image itself is the published size, so it beats the
        // image's own pixel size — that is what a book means by `figure img { width: 75% }`.
        // A `max-width` still contains it, exactly as the box it is resolved against does.
        if (isProportionalImageWidth(specifiedPx, maxWidthPx) || !style.maxWidth.isSpecified) {
            return specifiedPx
        }
    }
    return intrinsicImageWidthPx(intrinsicWidth, density, maxWidthPx)
}
