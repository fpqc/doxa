package io.github.fpqc.doxa.epubreader

import android.content.Context
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.shared.ReaderToolbarPreferences

internal data class Control(val id: String) {
    init { require(id.isNotBlank() && ',' !in id && '|' !in id) }
}

internal val ReaderTool.control get() = Control(id)
internal val spreadControl = Control("page_spread")
internal val gesturesControl = Control("gestures")
internal val rsvpControl = Control("rsvp")
internal enum class Place { TOP, BOTTOM, SHADE, AVAILABLE }

// Mode changes affect the action, never its saved slot or the space available to other controls.
internal fun Control.switchTarget(paged: Boolean): RenderMode? = when {
    paged && id == ReaderTool.AUTO_SCROLL.id -> RenderMode.VERTICAL_SCROLL
    !paged && this == spreadControl -> RenderMode.PAGINATED
    else -> null
}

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
            // The first placed gesture shortcut wins, even if the other was hidden.
            val rows = fields.map { field -> field.split(',').mapNotNull { id ->
                ids[id] ?: when (id) {
                    ReaderTool.TAP_TO_TURN.id, ReaderTool.VOLUME_SCROLL.id -> ids[gesturesControl.id]
                    ReaderTool.TTS_REPLACEMENTS.id -> ids[ReaderTool.BOOK_REPLACEMENTS.id]
                    else -> null
                }
            } }
            val seen = mutableSetOf<Control>()
            val groups = Place.entries.associateWith { p -> rows[p.ordinal].filter(seen::add) }.toMutableMap()
            if (seen.isEmpty()) return null
            groups[Place.AVAILABLE] = groups.getValue(Place.AVAILABLE) + (catalogue - seen)
            return ControlLayout(groups, rows.last().toSet())
        }

        fun recommended(): ControlLayout {
            val top = listOf(ReaderTool.SEARCH, ReaderTool.FORMAT, ReaderTool.TTS_CONTROLS).map { it.control }
            val shade = listOf(
                ReaderTool.BRIGHTNESS.control, ReaderTool.SCREEN_ORIENTATION.control, spreadControl,
                ReaderTool.READING_MODE.control, ReaderTool.BOOKMARK.control, ReaderTool.KEEP_SCREEN_ON.control,
                ReaderTool.AUTO_SCROLL.control, rsvpControl,
            )
            return ControlLayout(
                mapOf(Place.TOP to top, Place.BOTTOM to emptyList(), Place.SHADE to shade,
                    Place.AVAILABLE to readerControls - top.toSet() - shade.toSet()),
                setOf(ReaderTool.VISUAL_OPTIONS.control, ReaderTool.READING_MODE.control,
                    ReaderTool.AUTO_SCROLL.control, ReaderTool.BRIGHTNESS.control),
                compactLabels = true,
            )
        }

        fun fromLegacy(prefs: ReaderToolbarPreferences): ControlLayout {
            val order = prefs.toolOrder.map { it.control }.filter { it in readerControls }
            val groups = Place.entries.associateWith { mutableListOf<Control>() }
            for (c in order) {
                val place = when {
                    c.id in prefs.hiddenToolIds && ReaderTool.fromId(c.id) !in epubToolbarTools -> Place.AVAILABLE
                    c.id in prefs.hiddenToolIds || ReaderTool.fromId(c.id) !in epubToolbarTools -> Place.SHADE
                    c.id in prefs.bottomToolIds -> Place.BOTTOM
                    else -> Place.TOP
                }
                val group = groups.getValue(place)
                if (place == Place.SHADE && c == ReaderTool.VISUAL_OPTIONS.control) group.add(0, c)
                else group.add(c)
            }
            groups.getValue(Place.SHADE).apply {
                add(gesturesControl)
                add(rsvpControl)
            }
            groups.getValue(Place.AVAILABLE).add(spreadControl)
            return ControlLayout(groups, setOf(ReaderTool.READING_MODE.control,
                ReaderTool.AUTO_SCROLL.control, ReaderTool.BOOK_REPLACEMENTS.control, ReaderTool.VISUAL_OPTIONS.control))
        }
    }
}

internal class ControlStore(context: Context) {
    private val prefs = context.getSharedPreferences("reader_prefs", Context.MODE_PRIVATE)
    fun loadReaderLayout(legacy: ReaderToolbarPreferences?): ControlLayout {
        if (legacy != null || prefs.contains("epub_controls_v1")) {
            return load { legacy ?: ReaderToolbarPreferences() }
        }
        return ControlLayout.recommended().copy(compactLabels = prefs.getBoolean("epub_compact_labels", true))
    }

    fun load(legacy: () -> ReaderToolbarPreferences) =
        (prefs.getString("epub_controls_v1", null)?.let(ControlLayout::decode) ?: ControlLayout.fromLegacy(legacy()))
            .copy(compactLabels = prefs.getBoolean("epub_compact_labels", false))

    fun observe(refresh: () -> Unit): () -> Unit {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "epub_controls_v1" || key == "epub_compact_labels" || key == null) refresh()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun save(layout: ControlLayout) {
        prefs.edit().putString("epub_controls_v1", layout.encode())
            .putBoolean("epub_compact_labels", layout.compactLabels).apply()
    }
}
