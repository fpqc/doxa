package io.github.fpqc.doxa.cloudlibrary.v3

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

private fun String.uuid(version: Char) = apply { require(uuidName.matches(this) && this[14] == version) }

@Serializable
data class BookGeneration(val libraryId: String, val bookHash: String, val generationId: String) {
    init {
        require(uuidName.matches(libraryId) && hashName.matches(bookHash))
        generationId.uuid('7')
    }
}

/** A trusted sample belongs to this boot. Callers discard stale samples on restart. */
data class ClockSample(val utc: Long, val elapsed: Long)

data class EventClock(val deviceTime: Long, val elapsed: Long, val trusted: ClockSample? = null,
                      val lastSane: Long? = null) {
    companion object {
        private val civil = 946684800000L..4133980799999L
        private const val tolerance = 300_000L
    }
    val estimate = trusted?.takeIf { it.utc in civil && it.elapsed in 0..elapsed }
        ?.let { it.utc + (elapsed - it.elapsed) }?.takeIf { it in civil }
    val suspect = deviceTime !in civil || trusted != null && estimate == null ||
        estimate != null && kotlin.math.abs(estimate - deviceTime) > tolerance ||
        lastSane != null && lastSane in civil && deviceTime < lastSane - tolerance

    // Null leaves the local draft pending. Receiving and replaying an event never calls this.
    fun accepted(created: Long = 0): Long? {
        if (trusted != null && estimate == null) return null
        val time = if (suspect) estimate ?: return null else minOf(deviceTime, estimate ?: deviceTime)
        return time.takeIf { it >= created }
    }
}

private fun JsonObject.only(vararg names: String) = require(keys.all { it in names })
private fun JsonElement.stringValue() = jsonPrimitive.also { require(it.isString) }.content
internal val itemKinds = setOf("bookmark", "highlight", "annotation")

/** Only canonical, digest-checked rows reach the reducer. Never use a lenient reader decoder here. */
class LibraryEvent private constructor(val scope: BookGeneration, val digest: String, body: JsonObject) {
    val item = body.text("itemId").uuid('7')
    val id = body.text("eventId").uuid('7')
    val device = body.text("deviceId").uuid('4')
    val sequence = body.long("sequence")
    val created = body.long("createdAtMillis")
    val updated = body.long("updatedAtMillis")
    val kind = body.text("kind")
    val payload = body.getValue("payload").jsonObject
    internal val action = payload["action"]?.stringValue()
    internal val fields = payload["fields"]?.jsonObject
    val supersedes = payload["supersedes"]?.jsonArray?.map { it.stringValue().uuid('7') }.orEmpty()
    val noteText get() = payload["text"]?.takeUnless { it is JsonNull }?.stringValue()
    private val encoded = body.canonical()

    init {
        body.only("schema","libraryId","bookHash","generationId","deviceId","eventId","sequence",
            "kind","itemId","createdAtMillis","updatedAtMillis","payload")
        require(body.long("schema") == 3L && sequence > 0 && created in 0..updated)
        require(encoded.size <= 262144 && encoded.sha() == digest)
        when (kind) {
            in itemKinds -> when (action) {
                "create", "edit" -> {
                    payload.only("action", "fields")
                    require(!fields.isNullOrEmpty())
                    if (action == "create" || "locator" in fields)
                        require(fields.getValue("locator").jsonObject.isNotEmpty())
                }
                "delete" -> {
                    payload.only("action", "deletedAtMillis")
                    require(payload.long("deletedAtMillis") == updated)
                }
                else -> error("Unknown annotation action")
            }
            "note" -> {
                payload.only("versionId","text","supersedes","parentId","replyId")
                require(payload.text("versionId") == id && "text" in payload && "supersedes" in payload)
                require(payload["text"] == JsonNull || noteText != null)
                require(id !in supersedes && supersedes.zipWithNext().all { (a,b) -> a < b })
                for (key in listOf("parentId", "replyId")) payload[key]?.stringValue()?.uuid('7')
            }
            "metadata" -> {
                payload.only("origin","fields")
                require(payload.text("origin") in setOf("user","reextracted") && !fields.isNullOrEmpty())
                fields.only("title","authors","language","series","seriesIndex","description")
                for ((name, value) in fields) if (value != JsonNull) {
                    if (name == "authors") value.jsonArray.forEach { it.stringValue() }
                    else value.stringValue()
                }
            }
            "visibility" -> {
                payload.only("hidden")
                require(payload["hidden"] in setOf(JsonPrimitive(true), JsonPrimitive(false)))
            }
            "provenance" -> {
                payload.only("kind","id")
                for (name in listOf("kind","id")) require(payload.text(name).encodeToByteArray().size in 1..4096)
            }
            else -> error("Unknown event kind")
        }
    }

    fun row() = buildJsonObject { put("digest", digest); put("event", decode(encoded)) }.canonical()
    override fun equals(other: Any?) = other is LibraryEvent && id == other.id && digest == other.digest
    override fun hashCode() = 31 * id.hashCode() + digest.hashCode()

    companion object {
        fun read(bytes: ByteArray): LibraryEvent {
            require(bytes.size <= 262400)
            val row = decode(bytes)
            row.only("event","digest")
            val e = row.getValue("event").jsonObject
            val scope = BookGeneration(e.text("libraryId"), e.text("bookHash"), e.text("generationId"))
            return LibraryEvent(scope, row.text("digest"), e)
        }

        internal fun mint(e: JsonObject): LibraryEvent {
            val bytes = e.canonical()
            return read(buildJsonObject { put("digest", bytes.sha()); put("event", e) }.canonical())
        }
    }
}

/** Caller durably saves a successful row before attempting delivery. */
class EventWriter(val scope: BookGeneration, val device: String, val writable: Boolean) {
    init { device.uuid('4') }

    fun draft(clock: EventClock, sequence: Long, kind: String, item: String, creation: Long?,
              payload: JsonObject, id: String = Uuid.generateV7().toString()): LibraryEvent? {
        if (!writable) return null
        val time = clock.accepted(creation ?: 0L) ?: return null
        val body = buildJsonObject {
            put("schema", 3); put("libraryId", scope.libraryId); put("bookHash", scope.bookHash)
            put("generationId", scope.generationId); put("itemId", item); put("eventId", id)
            put("deviceId", device); put("sequence", sequence); put("kind", kind)
            put("createdAtMillis", creation ?: time); put("updatedAtMillis", time)
            put("payload", payload)
        }
        return LibraryEvent.mint(body)
    }

    fun delete(clock: EventClock, sequence: Long, known: ProjectedItem): LibraryEvent? {
        require(known.origin.scope == scope)
        val time = clock.accepted(known.origin.created) ?: return null
        return draft(clock, sequence, known.origin.kind, known.origin.item, known.origin.created,
            buildJsonObject { put("action","delete"); put("deletedAtMillis", time) })
    }

    fun resolve(clock: EventClock, sequence: Long, shown: NoteHeads, text: String?): LibraryEvent? {
        val first = shown.versions.first()
        require(first.scope == scope)
        val id = Uuid.generateV7().toString()
        return draft(clock, sequence, "note", first.item, first.created, buildJsonObject {
            put("versionId", id); put("text", text?.let(::JsonPrimitive) ?: JsonNull)
            put("supersedes", JsonArray(shown.versions.map { it.id }.sorted().map(::JsonPrimitive)))
            for (key in listOf("parentId","replyId")) first.payload[key]?.let { put(key, it) }
        }, id)
    }
}
