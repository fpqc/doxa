package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Doxa's book and delta, recoloured to the current reader theme. */
@Composable
fun AppIcon(
    contentDescription: String,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(percent = LAUNCHER_CORNER_PERCENT),
    plateColor: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(plateColor),
        contentAlignment = Alignment.Center,
    ) {
        val primary = MaterialTheme.colorScheme.primary
        val layers = remember(primary) {
            AppIconArtwork.layers.map { (data, colour) ->
                PathParser().parsePathString(data).toPath() to colour.inHueOf(primary)
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth(MARK_WIDTH_FRACTION)
                .aspectRatio(AppIconArtwork.viewportWidth / AppIconArtwork.viewportHeight)
                .semantics { this.contentDescription = contentDescription },
        ) {
            val unit = this.size.width / AppIconArtwork.viewportWidth
            withTransform({ scale(unit, unit, pivot = Offset.Zero) }) {
                layers.forEach { (path, colour) -> drawPath(path, colour) }
            }
        }
    }
}

internal fun Color.inHueOf(primary: Color, alpha: Float = this.alpha): Color {
    val (hue, saturation) = primary.hueAndSaturation()
    return Color.hsl(hue, saturation, hslLightness(), alpha)
}

/** The HSL lightness of a colour, in 0..1. */
internal fun Color.hslLightness(): Float =
    (maxOf(red, green, blue) + minOf(red, green, blue)) / 2f

/** The HSL hue in degrees and the HSL saturation of a colour. */
internal fun Color.hueAndSaturation(): Pair<Float, Float> {
    val max = maxOf(red, green, blue)
    val min = minOf(red, green, blue)
    val delta = max - min
    if (delta == 0f) return 0f to 0f
    val lightness = (max + min) / 2f
    val saturation = delta / (1f - abs(2f * lightness - 1f))
    val hue = when (max) {
        red -> ((green - blue) / delta) % 6f
        green -> (blue - red) / delta + 2f
        else -> (red - green) / delta + 4f
    } * 60f
    // Saturation is a ratio of channel distances, so it can only leave 0..1 by
    // a rounding step rather than by intent -- and it does: on a colour with a
    // channel at 0 or 255 the numerator and the denominator above are
    // mathematically equal (saturation is exactly one), and Float can still
    // make them differ in the last bit, which puts the quotient a hair over
    // one. `Color.hsl` rejects that outright, so such colours -- Material You
    // primaries among them, since its tone-40 shades and tone-80 tints clip a
    // channel -- are pulled back to the value the formula already claims.
    return ((hue + 360f) % 360f) to saturation.coerceIn(0f, 1f)
}

private const val MARK_WIDTH_FRACTION = 0.68f

/** The launcher's own mask, so an in-app plate reads as the icon rather than a rounded box. */
private const val LAUNCHER_CORNER_PERCENT = 31
