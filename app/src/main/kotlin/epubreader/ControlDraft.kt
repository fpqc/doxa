package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

// Logical speed in pixels per second, scaled to the density of the edge band.
internal fun dragScrollSpeed(area: Rect, point: Offset, edge: Float): Float {
    if (!area.contains(point)) return 0f
    val band = minOf(area.height / 2, edge)
    val distance = point.y - point.y.coerceIn(area.top + band, area.bottom - band)
    return distance * 8
}

internal data class ControlSlot(val place: Place, val item: Control? = null)
internal data class Placement(val place: Place, val index: Int, val swap: Control? = null)

internal class ControlDraft(val original: ControlLayout) {
    var layout by mutableStateOf(original)
        private set
    var selected by mutableStateOf<Control?>(null)
    var grabbed by mutableStateOf<Control?>(null)
    var point by mutableStateOf(Offset.Zero)
    var target by mutableStateOf<Placement?>(null)
    var chooser by mutableStateOf<Control?>(null)
    var addTo by mutableStateOf<Place?>(null)
    val bounds = mutableMapOf<ControlSlot, Rect>()
    private val history = mutableStateListOf<ControlLayout>()
    val canUndo get() = history.isNotEmpty()
    val changed get() = layout != original

    private fun update(next: ControlLayout) {
        if (layout == next) return
        history.add(layout)
        layout = next
    }

    fun undo() {
        if (canUndo) layout = history.removeAt(history.lastIndex)
    }

    fun restoreLayout() {
        val keys = original.groups.values.flatten().toSet()
        val defaults = ControlLayout.recommended()
        if (!defaults.groups.values.flatten().containsAll(keys)) return
        selected = null
        update(defaults.available(keys))
    }

    fun showCompactLabels(show: Boolean) = update(layout.copy(compactLabels = show))

    fun resize(c: Control) {
        if (layout.home(c) == Place.SHADE) update(layout.resize(c))
    }

    fun move(c: Control, placement: Placement, space: BarSpace) {
        update(layout.move(c, placement.place, placement.index, space))
        selected = c
        chooser = null
        addTo = null
    }

    var density = 1f
    var rtl = false

    fun locate(c: Control, pos: Offset, space: BarSpace): Placement? {
        val pad = 12f * density
        val dest = Place.entries.firstOrNull { place ->
            val area = bounds[ControlSlot(place)] ?: return@firstOrNull false
            if (place == Place.TOP || place == Place.BOTTOM) area.inflate(pad).contains(pos)
            else area.contains(pos)
        } ?: return null
        val row = layout[dest]
        val limit = space.capacity(dest)
        if (limit == 0) return null
        if (dest == Place.SHADE || dest == Place.AVAILABLE) {
            return Placement(dest, insertionIndex(c, dest, pos))
        }

        val swap = layout.home(c) != dest && row.size >= limit
        val slots = row.take(limit).mapIndexedNotNull { i, key ->
            bounds[ControlSlot(dest, key)]?.takeUnless { it.isEmpty }?.let { i to it }
        }
        val nearest = slots.minByOrNull { (_, r) -> kotlin.math.abs(pos.x - r.center.x) }
        if (swap) {
            val (index, rect) = nearest ?: return null
            // Don't replace a button when hovering over the book title.
            return if (pos.x in (rect.left - pad)..(rect.right + pad)) Placement(dest, index, row[index]) else null
        }
        if (nearest == null) return Placement(dest, 0)
        val last = slots.last().second
        val append = c !in row && row.size < limit &&
            (if (rtl) pos.x < last.left else pos.x >= last.right)
        return Placement(dest, if (append) row.size else nearest.first)
    }

    // Score the centre of the dragged tile in each possible resulting layout.
    // Only the prefix affects its position, so pack the other items just once.
    private fun insertionIndex(c: Control, place: Place, pos: Offset): Int {
        val area = bounds.getValue(ControlSlot(place))
        val row = layout[place]
        val inset = 8f * density
        val full = area.width - 2 * inset
        val single = full < 104f * density
        fun spans(key: Control) = single || (place == Place.SHADE && key in layout.wide)
        val gap = 6f * density
        val base = (if (place == Place.SHADE) 72f else 68f) * density
        fun height(key: Control) = bounds[ControlSlot(place, key)]?.height ?: base
        val halfStep = (full + inset) / 4
        var y = row.firstOrNull()?.let { bounds[ControlSlot(place, it)]?.top } ?: (area.top + inset)
        var pending = 0f
        val others = row - c
        val wide = spans(c)
        val h = height(c)
        var best = 0
        var score = Float.POSITIVE_INFINITY
        for (i in 0..others.size) {
            val second = pending > 0f
            val x = area.center.x + when {
                wide -> 0f
                second != rtl -> halfStep
                else -> -halfStep
            }
            val top = if (wide && second) y + pending + gap else y
            val distance = (pos - Offset(x, top + h / 2)).getDistanceSquared()
            if (distance < score) {
                score = distance
                best = i
            }
            val next = others.getOrNull(i) ?: break
            val nextHeight = height(next)
            if (spans(next)) {
                if (second) y += pending + gap
                y += nextHeight + gap
                pending = 0f
            } else if (second) {
                y += maxOf(pending, nextHeight) + gap
                pending = 0f
            } else pending = nextHeight
        }
        return best
    }

    // Keep hit testing on the original slots. Repacking the targets themselves
    // makes a stationary finger alternate between two insertion points.
    fun preview(place: Place, space: BarSpace): ControlLayout? {
        val c = grabbed ?: return null
        val dest = target ?: return null
        if (place != dest.place && place != layout.home(c)) return null
        return layout.move(c, dest.place, dest.index, space)
    }

    fun release(space: BarSpace) {
        val c = grabbed
        val dest = target
        if (c != null && dest != null) move(c, dest, space)
        cancel()
    }

    fun cancel() {
        grabbed = null
        target = null
    }
}
