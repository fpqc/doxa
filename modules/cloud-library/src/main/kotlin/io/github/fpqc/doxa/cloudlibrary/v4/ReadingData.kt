package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*

/** The enclosing file verifies the payload digest. The immutable facts retain v3 identities. */
internal object ReadingData {
    fun merge(book: BookGeneration, kind: ProfileKind, left: JsonArray, right: JsonArray): JsonArray =
        when (kind) {
            ProfileKind.BOOKSHELVES -> throw IllegalArgumentException("Shelves belong to the profile")
            ProfileKind.PROGRESS -> JsonArray(positions(book, left, right).values.toList())
            else -> Facts(book).apply { add(kind, left); add(kind, right) }.payload()
        }

    fun metadata(book: BookGeneration, left: JsonArray, right: JsonArray): JsonArray =
        merge(book, ProfileKind.METADATA, left, right)

    fun effectiveMetadata(record: EntryRecord, events: JsonArray): JsonObject {
        val facts = Facts(record.scope)
        facts.add(ProfileKind.METADATA, events)
        val view = facts.history().project(record.metadata)
        require(view.quarantined.isEmpty()) { "Conflicting metadata history" }
        return view.metadata
    }

    /** Resolve note parents and ink references together, without moving either event between files. */
    fun project(book: BookGeneration, notes: JsonArray, ink: JsonArray, visibility: JsonArray): BookProjection {
        val facts = Facts(book)
        facts.add(ProfileKind.NOTES, notes)
        facts.add(ProfileKind.INK, ink)
        facts.add(ProfileKind.VISIBILITY, visibility)
        return facts.history().project()
    }

    private class Facts(val book: BookGeneration) {
        private val rows = sortedMapOf<String, Pair<LibraryEvent, JsonObject>>()
        private val annotations = mutableMapOf<String, ProfileKind>()

        // A device sequence spans files. Splitting the stream can leave gaps in any one file.
        fun add(kind: ProfileKind, events: JsonArray) {
            for (value in events) {
                require(value is JsonObject)
                val event = validated { LibraryEvent.mint(value) }
                require(event.scope == book) { "Event belongs to a different book generation" }
                val accepted = when (event.kind) {
                    "bookmark", "highlight", "note" -> kind == ProfileKind.NOTES
                    "annotation" -> {
                        // Sparse edits and tombstones omit the drawing type. Keep them even if
                        // the create has yet to arrive, but never split one PDF item across files.
                        val type = event.fields?.get("kind")
                        val allowed = when {
                            type == null && event.action != "create" ->
                                kind == ProfileKind.INK || kind == ProfileKind.NOTES
                            type == JsonPrimitive("INK") -> kind == ProfileKind.INK
                            type == JsonPrimitive("TEXT") || type == JsonPrimitive("HIGHLIGHT") ->
                                kind == ProfileKind.NOTES
                            else -> false
                        }
                        allowed && annotations.getOrPut(event.item) { kind } == kind
                    }
                    "visibility" -> kind == ProfileKind.VISIBILITY
                    "metadata" -> kind == ProfileKind.METADATA
                    else -> false
                }
                require(accepted) { "Event does not belong in ${kind.wire}" }
                val prior = rows.putIfAbsent(event.id, event to value)
                require(prior == null || prior.first.digest == event.digest) { "Divergent event ID" }
            }
        }

        fun history() = EventHistory(book, rows.values.map { it.first })
        fun payload() = JsonArray(rows.values.map { it.second })
    }

    private val positionKeys = setOf("schema", "libraryId", "bookHash", "generationId", "deviceId",
        "sequence", "updatedAtMillis", "locator", "format", "page", "fraction")
    private val fraction = Regex("0|1|0[.][0-9]+")

    private fun positions(
        book: BookGeneration, vararg batches: JsonArray, movement: JsonObject? = null
    ): Map<String, JsonObject> {
        val latest = sortedMapOf<String, JsonObject>()
        val seen = mutableMapOf<Pair<String, Long>, String>()
        fun accept(value: JsonElement, local: Boolean): Unit = validated {
            val slot = value.jsonObject
            val bytes = slot.canonical()
            require(bytes.size <= 16384 && slot.keys.all { it in positionKeys } && slot.long("schema") == 3L)
            require(BookGeneration(slot.text("libraryId"), slot.text("bookHash"), slot.text("generationId")) == book)
            val device = slot.text("deviceId")
            val sequence = slot.long("sequence")
            require(uuidName.matches(device) && device[14] == '4' && sequence > 0)
            require(slot.long("updatedAtMillis") >= 0 && slot.text("format").isNotBlank())
            require(slot.getValue("locator").jsonObject.isNotEmpty())
            if ("page" in slot) require(slot.long("page") >= 0)
            if ("fraction" in slot) require(fraction.matches(slot.text("fraction")))
            val digest = bytes.sha()
            require(seen.getOrPut(device to sequence) { digest } == digest) { "Divergent position sequence" }
            val prior = latest[device]
            if (sequence > (prior?.long("sequence") ?: 0L) && (!local || prior?.get("locator") != slot["locator"])) {
                latest[device] = slot
            }
        }
        for (batch in batches) for (value in batch) accept(value, false)
        if (movement != null) accept(movement, true)
        return latest
    }

    fun current(book: BookGeneration, progress: JsonArray): JsonObject? =
        positions(book, progress).values.maxWithOrNull(compareBy({ it.long("updatedAtMillis") }, { it.text("deviceId") }))

    /** Suppress a local no-op before enqueueing. Peer merges must always preserve the highest sequence. */
    fun movement(book: BookGeneration, progress: JsonArray, candidate: JsonObject): JsonArray =
        JsonArray(positions(book, progress, movement = candidate).values.toList())

    // Missing fields and mismatched JSON shapes must follow the same quarantine path as bad IDs.
    private inline fun <T> validated(read: () -> T): T = try {
        read()
    } catch (e: NoSuchElementException) {
        throw IllegalArgumentException("Missing reading data field", e)
    } catch (e: IllegalStateException) {
        throw IllegalArgumentException("Invalid reading data field", e)
    }
}
