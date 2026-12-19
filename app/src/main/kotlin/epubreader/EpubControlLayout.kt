package io.github.fpqc.doxa.epubreader

import android.content.Context
import io.github.fpqc.doxa.shared.ReaderToolbarPreferences

internal data class Control(val id: String) {
    init { require(id.isNotBlank() && ',' !in id && '|' !in id) }
}

internal val ReaderTool.control get() = Control(id)
internal val exportControl = Control("export_annotations")
internal val readerControls = ReaderTool.entries.map { it.control } + exportControl

internal enum class Place { TOP, BOTTOM, SHADE, AVAILABLE }

internal data class BarSpace(val top: Int, val bottom: Int) {
    fun capacity(place: Place) = when (place) {
        Place.TOP -> top
        Place.BOTTOM -> bottom
        else -> Int.MAX_VALUE
    }

    companion object {
        fun measured(width: Int, narration: Boolean) = BarSpace(
            ((width - 8 - 96 - 120 - if (narration) 48 else 0) / 48).coerceAtLeast(0),
            ((width - 8) / 48).coerceAtLeast(0)
        )
    }
}

internal data class ControlLayout(
    val groups: Map<Place, List<Control>>,
    val wide: Set<Control>,
    val compactLabels: Boolean = false,
) {
    operator fun get(p: Place) = groups.getValue(p)
    fun home(c: Control) = Place.entries.first { c in get(it) }

    fun resize(c: Control) = copy(wide = if (c in wide) wide - c else wide + c)

    // Index is the final position in the destination. A full foreign bar requires an explicit swap.
    fun move(c: Control, to: Place, index: Int, space: BarSpace): ControlLayout {
        val from = home(c)
        val dest = get(to).toMutableList()
        val src = get(from).toMutableList()
        if (from != to && dest.size >= space.capacity(to)) {
            if (index !in dest.indices || index >= space.capacity(to)) return this
            src[src.indexOf(c)] = dest.set(index, c)
        } else {
            src.remove(c)
            dest.remove(c)
            dest.add(index.coerceIn(0, dest.size), c)
        }
        return copy(groups = groups + (from to src) + (to to dest))
    }

    // Keep temporarily unavailable actions in storage, outside the live capacity calculation.
    fun available(keys: Set<Control>) = copy(groups = groups.mapValues { (_, row) -> row.filter { it in keys } })

    fun withEdits(draft: ControlLayout): ControlLayout {
        val visible = draft.groups.values.flatten().toSet()
        return draft.copy(groups = groups.mapValues { (place, original) ->
            val result = draft[place].toMutableList()
            original.forEachIndexed { i, c ->
                if (c !in visible) result.add(i.coerceAtMost(result.size), c)
            }
            result
        })
    }

    // Narrow windows borrow space from the shade without touching the stored order.
    fun fit(space: BarSpace): ControlLayout {
        val overflow = get(Place.TOP).drop(space.top) + get(Place.BOTTOM).drop(space.bottom)
        if (overflow.isEmpty()) return this
        return copy(groups = groups + mapOf(
            Place.TOP to get(Place.TOP).take(space.top),
            Place.BOTTOM to get(Place.BOTTOM).take(space.bottom),
            Place.SHADE to get(Place.SHADE) + overflow
        ))
    }

    fun encode() = (Place.entries.map { get(it) } + listOf(wide.toList()))
        .joinToString("|") { row -> row.joinToString(",") { it.id } }

    companion object {
        fun decode(value: String, catalogue: List<Control> = readerControls): ControlLayout? {
            val fields = value.split('|')
            if (fields.size != 5) return null
            val ids = catalogue.associateBy { it.id }
            val rows = fields.map { field -> field.split(',').mapNotNull(ids::get) }
            val seen = mutableSetOf<Control>()
            val groups = Place.entries.associateWith { p -> rows[p.ordinal].filter(seen::add) }.toMutableMap()
            if (seen.isEmpty()) return null
            groups[Place.AVAILABLE] = groups.getValue(Place.AVAILABLE) + (catalogue - seen)
            return ControlLayout(groups, rows.last().toSet())
        }

        fun fromLegacy(prefs: ReaderToolbarPreferences): ControlLayout {
            val order = prefs.toolOrder.map { it.control } + exportControl
            val groups = Place.entries.associateWith { mutableListOf<Control>() }
            for (c in order) {
                val place = when {
                    c.id in prefs.hiddenToolIds && ReaderTool.fromId(c.id) !in epubToolbarTools -> Place.AVAILABLE
                    c.id in prefs.hiddenToolIds || ReaderTool.fromId(c.id) !in epubToolbarTools -> Place.SHADE
                    c.id in prefs.bottomToolIds -> Place.BOTTOM
                    else -> Place.TOP
                }
                groups.getValue(place).add(c)
            }
            return ControlLayout(groups, setOf(ReaderTool.READING_MODE.control, ReaderTool.TAP_TO_TURN.control,
                ReaderTool.VOLUME_SCROLL.control, ReaderTool.PAGE_TURN_ANIM.control, ReaderTool.AUTO_SCROLL.control, ReaderTool.BOOK_REPLACEMENTS.control))
        }
    }
}

internal class ControlStore(context: Context) {
    private val prefs = context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)
    fun load(legacy: () -> ReaderToolbarPreferences) =
        (prefs.getString("epub_controls_v1", null)?.let(ControlLayout::decode) ?: ControlLayout.fromLegacy(legacy()))
            .copy(compactLabels = prefs.getBoolean("epub_compact_labels", false))

    fun save(layout: ControlLayout) {
        prefs.edit().putString("epub_controls_v1", layout.encode())
            .putBoolean("epub_compact_labels", layout.compactLabels).apply()
    }
}
