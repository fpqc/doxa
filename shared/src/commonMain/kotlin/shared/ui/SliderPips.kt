package io.github.fpqc.doxa.shared.ui

import kotlin.math.abs

/**
 * Fit ordered anchors into a single row. Remove the required gaps, pool adjacent
 * out-of-order centers, then put the gaps back. This centers crowded groups
 * without pushing isolated marks away from their actual locations.
 */
internal fun spacedSliderCenters(fractions: List<Float>, width: Float, spacing: Float): List<Float> {
    if (fractions.isEmpty()) return emptyList()
    val gap = minOf(spacing, width / (fractions.size - 1).coerceAtLeast(1))
    val available = (width - gap * fractions.lastIndex).coerceAtLeast(0f)
    val centers = FloatArray(fractions.size)
    val counts = IntArray(fractions.size)
    var groups = 0
    fractions.forEachIndexed { index, fraction ->
        var mean = fraction * width - index * gap
        var count = 1
        while (groups > 0 && centers[groups - 1] > mean) {
            groups--
            val previous = counts[groups]
            mean = (mean * count + centers[groups] * previous) / (count + previous)
            count += previous
        }
        centers[groups] = mean
        counts[groups++] = count
    }
    return buildList {
        for (group in 0 until groups) {
            val start = centers[group].coerceIn(0f, available)
            repeat(counts[group]) { add(start + size * gap) }
        }
    }
}

/** Physical positions can move apart, but always map back to the original page fractions. */
internal class SliderPips(val fractions: List<Float>, val width: Float, spacing: Float) {
    val centers = spacedSliderCenters(fractions, width, spacing)

    fun fractionAt(x: Float, radius: Float): Float {
        val closest = centers.indices.minByOrNull { abs(centers[it] - x) }
        if (closest != null && abs(centers[closest] - x) <= radius) return fractions[closest]
        return if (width > 0f) (x / width).coerceIn(0f, 1f) else 0f
    }

    fun centerFor(fraction: Float): Float {
        val index = fractions.indexOf(fraction)
        return if (index >= 0) centers[index] else fraction * width
    }
}
