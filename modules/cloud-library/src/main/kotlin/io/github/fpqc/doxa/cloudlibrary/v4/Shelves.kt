package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

/** The profile envelope binds the history to its library and reader. Only the projection filters retired books. */
internal object Shelves {
    sealed interface Change
    data class Create(val name: String, val order: Long) : Change
    data class Rename(val name: String) : Change
    data class Move(val order: Long) : Change
    data object Delete : Change
    sealed interface Membership : Change { val book: BookGeneration }
    data class Add(override val book: BookGeneration) : Membership
    data class Remove(override val book: BookGeneration) : Membership

    data class Shelf(val shelfId: String, val name: String, val order: Long, val members: Set<BookGeneration>)

    /** Mint once and persist before sending. A suspect clock leaves the draft local. */
    fun draft(
        libraryId: String, deviceId: String, sequence: Long, clock: EventClock,
        shelfId: String, change: Change, live: Set<BookGeneration> = emptySet(),
        eventId: String = Uuid.generateV7().toString()
    ): JsonObject? {
        val time = clock.accepted() ?: return null
        val row = buildJsonObject {
            put("eventId", eventId)
            put("deviceId", deviceId)
            put("sequence", sequence)
            put("acceptedAtMillis", time)
            put("shelfId", shelfId)
            when (change) {
                is Create -> {
                    put("action", "create")
                    put("name", change.name.trim())
                    put("order", change.order)
                }
                is Rename -> {
                    put("action", "rename")
                    put("name", change.name.trim())
                }
                is Move -> {
                    put("action", "move")
                    put("order", change.order)
                }
                Delete -> put("action", "delete")
                is Membership -> {
                    val book = change.book
                    require(book.libraryId == libraryId && book in live)
                    put("action", if (change is Add) "add" else "remove")
                    put("bookHash", book.bookHash)
                    put("generationId", book.generationId)
                }
            }
        }
        return validate(libraryId, row).row
    }

    private data class Event(
        val row: JsonObject, val id: String, val device: String, val time: Long,
        val shelf: String, val action: String, val book: BookGeneration?
    )

    private val base = setOf("eventId", "deviceId", "sequence", "acceptedAtMillis", "shelfId", "action")
    private val keys = mapOf(
        "create" to base + setOf("name", "order"), "rename" to base + "name",
        "move" to base + "order", "delete" to base,
        "add" to base + setOf("bookHash", "generationId"),
        "remove" to base + setOf("bookHash", "generationId")
    )

    private fun validate(libraryId: String, value: JsonElement): Event {
        require(uuidName.matches(libraryId))
        require(value is JsonObject && "action" in value)
        val action = value.text("action")
        require(value.keys == keys[action])
        fun uuid(field: String, version: Char) = value.text(field).also {
            require(uuidName.matches(it) && it[14] == version)
        }
        val book = if ("bookHash" in value)
            BookGeneration(libraryId, value.text("bookHash"), value.text("generationId")) else null
        if ("name" in value) require(value.text("name").isNotBlank())
        if ("order" in value) value.long("order")
        require(value.long("sequence") > 0)
        val time = value.long("acceptedAtMillis")
        require(time >= 0)
        // Enforce the shared safe integer and UTF-8 rules even on locally drafted rows.
        value.canonical()
        return Event(value, uuid("eventId", '7'), uuid("deviceId", '4'), time, uuid("shelfId", '7'), action, book)
    }

    private fun union(libraryId: String, left: JsonArray, right: JsonArray): Collection<Event> {
        require(uuidName.matches(libraryId))
        val events = sortedMapOf<String, Event>()
        val created = mutableSetOf<String>()
        for (batch in listOf(left, right)) for (row in batch) {
            val event = validate(libraryId, row)
            val prior = events.putIfAbsent(event.id, event)
            require(prior == null || prior.row == event.row) { "Conflicting shelf event ID" }
            if (prior == null && event.action == "create")
                require(created.add(event.shelf)) { "Conflicting shelf origins" }
        }
        return events.values
    }

    fun merge(libraryId: String, left: JsonArray, right: JsonArray): JsonArray =
        JsonArray(union(libraryId, left, right).map { it.row })

    // Divergent IDs were quarantined by union, so a tie on all three fields has identical bytes.
    private val winner = compareBy<Event>({ it.time }, { it.device }, { it.id })

    fun project(libraryId: String, events: JsonArray, live: Set<BookGeneration>): List<Shelf> {
        require(live.all { it.libraryId == libraryId })
        val groups = union(libraryId, events, JsonArray(emptyList())).groupBy { it.shelf }
        return groups.mapNotNull { (id, changes) ->
            if (changes.none { it.action == "create" } || changes.any { it.action == "delete" })
                return@mapNotNull null
            val name = changes.filter { "name" in it.row }.maxWith(winner).row.text("name")
            val order = changes.filter { "order" in it.row }.maxWith(winner).row.long("order")
            val members = changes.filter { it.book != null && it.book in live }.groupBy { requireNotNull(it.book) }
                .filterValues { edits ->
                    val add = edits.filter { it.action == "add" }.maxOfOrNull { it.time } ?: -1L
                    val remove = edits.filter { it.action == "remove" }.maxOfOrNull { it.time } ?: -1L
                    add > remove
                }.keys.toSet()
            Shelf(id, name, order, members)
        }.sortedWith(compareBy({ it.order }, { it.shelfId }))
    }
}
