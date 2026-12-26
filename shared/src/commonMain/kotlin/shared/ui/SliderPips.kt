package io.github.fpqc.doxa.shared.ui

import kotlin.math.abs

/** Merge overlapping runs around their current mean, then check both neighbors again. */
internal fun spacedSliderCenters(fractions: List<Float>, width: Float, spacing: Float): List<Float> {
    if (fractions.isEmpty()) return emptyList()
    val end = width.toInt().coerceAtLeast(0)
    val gap = minOf(spacing.toInt(), end / fractions.lastIndex.coerceAtLeast(1))
    return spacedMarkerCenters(fractions, end, List(fractions.size) { gap })
}

private fun markerGap(a: Int, b: Int) = (a + b + 1) / 2

/** Keep recent bookmarks first. A hidden return never consumes a place in this row. */
internal fun visibleMarkerSteps(
    bookmarks: Set<Int>, preview: Int?, track: Int, ribbonWidth: Int, previewWidth: Int,
): List<Int> {
    fun width(step: Int) = if (step == preview) previewWidth else ribbonWidth
    val priority = (listOfNotNull(preview) + bookmarks).distinct()
    for (count in priority.size downTo 1) {
        val steps = priority.take(count).sorted()
        if (steps.zipWithNext { a, b -> markerGap(width(a), width(b)) }.sum() <= track) return steps
    }
    return emptyList()
}

/** Each footprint includes half the visual clearance on each side. Callers fit the row first. */
internal fun spacedMarkerCenters(fractions: List<Float>, end: Int, footprints: List<Int>): List<Float> {
    val centers = fractions.map { (it * end).toInt().coerceIn(0, end) }.toMutableList()
    val offsets = IntArray(centers.size)
    for (index in 1 until centers.size) {
        offsets[index] = offsets[index - 1] + markerGap(footprints[index - 1], footprints[index])
    }
    val runs = centers.indices.map { it..it }.toMutableList()
    var i = 0
    while (i < runs.lastIndex) {
        val left = runs[i]
        val right = runs[i + 1]
        if (centers[right.first] - centers[left.last] >= offsets[right.first] - offsets[left.last]) {
            i++
            continue
        }
        val merged = left.first..right.last
        val span = offsets[merged.last] - offsets[merged.first]
        val mean = merged.sumOf { centers[it] } / (merged.last - merged.first + 1)
        val meanOffset = merged.sumOf { offsets[it] - offsets[merged.first] } / (merged.last - merged.first + 1)
        val start = (mean - meanOffset).coerceIn(0, end - span)
        for (index in merged) centers[index] = start + offsets[index] - offsets[merged.first]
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
