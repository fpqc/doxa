package io.github.fpqc.doxa.shared.ui

import kotlin.math.abs

/** Merge overlapping runs around their current mean, then check both neighbors again. */
internal fun spacedSliderCenters(fractions: List<Float>, width: Float, spacing: Float): List<Float> {
    if (fractions.isEmpty()) return emptyList()
    val end = width.toInt().coerceAtLeast(0)
    val gap = minOf(spacing.toInt(), end / fractions.lastIndex.coerceAtLeast(1))
    val centers = fractions.map { (it * end).toInt().coerceIn(0, end) }.toMutableList()
    val runs = centers.indices.map { it..it }.toMutableList()
    var i = 0
    while (i < runs.lastIndex) {
        val left = runs[i]
        val right = runs[i + 1]
        if (centers[right.first] - centers[left.last] >= gap) {
            i++
            continue
        }
        val merged = left.first..right.last
        val span = (merged.last - merged.first) * gap
        val mean = merged.sumOf { centers[it] } / (merged.last - merged.first + 1)
        val start = (mean - span / 2).coerceIn(0, end - span)
        for (index in merged) centers[index] = start + (index - merged.first) * gap
        runs[i] = merged
        runs.removeAt(i + 1)
        i = (i - 1).coerceAtLeast(0)
    }
    return centers.map { it.toFloat() }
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
