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

    fun locate(c: Control, pos: Offset, space: BarSpace): Placement? {
        val dest = Place.entries.firstOrNull { bounds[ControlSlot(it)]?.contains(pos) == true } ?: return null
        val row = layout[dest]
        val item = row.firstOrNull { bounds[ControlSlot(dest, it)]?.contains(pos) == true }
        val limit = space.capacity(dest)
        if (limit == 0) return null
        if (layout.home(c) != dest && row.size >= limit) {
            return item?.let { Placement(dest, row.indexOf(it), it) }
        }
        return Placement(dest, if (item == null) row.size.coerceAtMost(limit - 1) else row.indexOf(item))
    }

    // Keep hit testing on the original slots. Repacking the targets themselves
    // makes a stationary finger alternate between two insertion points.
    fun preview(place: Place, space: BarSpace): ControlLayout? {
        val c = grabbed ?: return null
        val dest = target ?: return null
        if (place != dest.place && (dest.swap == null || place != layout.home(c))) return null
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
