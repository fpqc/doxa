package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*

private const val SEAL_AT = 16 * 1024
private const val MAX_HEAD = 64 * 1024
private const val MAX_CHUNK = SEAL_AT + 256 * 1024
private const val MAX_CHUNKS = 512

private fun JsonElement.eventId() = jsonObject.text("eventId")

/** Both histories have already been checked for order, duplicate IDs and immutable predecessors. */
internal fun ProfileValue.noteAdditions(prior: ProfileValue?): JsonArray {
    if (prior == null) return payload.jsonArray
    val existing = prior.payload.jsonArray.mapTo(hashSetOf()) { it.eventId() }
    return JsonArray(payload.jsonArray.filter { it.eventId() !in existing }).also { require(it.isNotEmpty()) }
}

internal data class StoredProfile(val value: ProfileValue, val notes: NotesLayout = NotesLayout())

/** Immutable arrays plus a short inline tail. Only notes.json commits a new revision. */
internal data class NotesLayout(val chunks: List<String> = emptyList(), val tail: JsonArray = emptyPayload) {
    fun append(delta: JsonArray, seal: (String, ByteArray) -> Unit): NotesLayout {
        val result = chunks.toMutableList()
        val pending = mutableListOf<JsonElement>()
        var size = 2 // brackets
        // A late edit may sort before any sealed batch. Never repartition those events.
        for (event in (tail + delta).sortedBy { it.eventId() }) {
            size += event.canonical().size + if (pending.isEmpty()) 0 else 1
            pending.add(event)
            if (size >= SEAL_AT) {
                val bytes = JsonArray(pending).canonical()
                val digest = bytes.sha()
                require(bytes.size == size && size <= MAX_CHUNK && result.size < MAX_CHUNKS)
                seal(digest, bytes)
                result.add(digest)
                pending.clear()
                size = 2
            }
        }
        return NotesLayout(result, JsonArray(pending))
    }

    fun head(file: ProfileFile, profileId: String, revision: Long, payloadDigest: String): ByteArray {
        require(file.kind == ProfileKind.NOTES)
        val value = ProfileValue(revision, payloadDigest, tail)
        val header = file.envelope(file.book!!.libraryId, profileId, value)
        val result = if (chunks.isEmpty()) header else JsonObject(header + ("sealed" to JsonArray(chunks.map(::JsonPrimitive))))
        return result.canonical().also { require(it.size <= MAX_HEAD) }
    }

    companion object {
        fun read(file: ProfileFile, profileId: String, bytes: ByteArray,
                 chunk: (String) -> ByteArray): StoredProfile {
            require(file.kind == ProfileKind.NOTES && bytes.size in 1..file.kind.limit)
            val library = file.book!!.libraryId
            val header = decode(bytes)
            val tail = header.getValue("payload").jsonArray
            if ("sealed" !in header) {
                // Also accept an existing unpartitioned history. Its next edit seals full arrays.
                return StoredProfile(file.decode(library, profileId, bytes), NotesLayout(tail = tail))
            }
            require(bytes.size <= MAX_HEAD && tail.canonical().size < SEAL_AT)
            val refs = header.getValue("sealed").jsonArray
            require(refs.size in 1..MAX_CHUNKS)
            val chunks = refs.map { ref ->
                ref.jsonPrimitive.also { require(it.isString && hashName.matches(it.content)) }.content
            }
            require(chunks.distinct().size == chunks.size)
            val value = ProfileValue(header.long("revision"), header.text("payloadDigest"), tail)
            val inline = file.envelope(library, profileId, value)
            require(JsonObject(header - "sealed") == inline && hashName.matches(value.digest))

            // Count the logical envelope, including all commas and only one pair of brackets.
            var length = inline.canonical().size - if (tail.isEmpty()) 1 else 0
            val rows = sortedMapOf<String, JsonElement>()
            fun collect(batch: JsonArray) {
                var previous = ""
                for (row in batch) {
                    val id = row.eventId()
                    require(id > previous && rows.put(id, row) == null)
                    previous = id
                }
            }
            collect(tail)
            for (digest in chunks) {
                val raw = chunk(digest)
                require(raw.size in SEAL_AT..MAX_CHUNK && raw.sha() == digest)
                length += raw.size - 1
                if (length > file.kind.limit) throw ProfileOverflow(file.kind)
                val batch = decodeCanonicalElement(raw, enclosingDepth = 1).jsonArray
                require(batch.isNotEmpty())
                val separator = if (batch.size == 1) 0 else 1
                require(raw.size - batch.last().canonical().size - separator < SEAL_AT)
                collect(batch)
            }
            val payload = JsonArray(rows.values.toList())
            require(payload.canonical().sha() == value.digest)
            return StoredProfile(value.copy(payload = payload), NotesLayout(chunks, tail))
        }
    }
}

internal fun Host.profileBytes(path: String, limit: Int): ByteArray? {
    val entry = stat(path) ?: return null
    require(entry.regular && entry.size in 1L..limit.toLong())
    return get(path).use { it.bounded(limit) }.also { require(it.size.toLong() == entry.size) }
}

private fun chunkPath(head: String, digest: String): String {
    require(hashName.matches(digest))
    return head.substringBeforeLast('/') + "/notes-$digest.json"
}

internal fun Host.noteChunk(head: String, digest: String) =
    requireNotNull(profileBytes(chunkPath(head, digest), MAX_CHUNK))

/** A dropped connection may have published a chunk without its head. Reuse verified bytes only. */
internal fun Host.sealNotes(head: String, digest: String, bytes: ByteArray, checkWriter: () -> Unit) {
    val target = chunkPath(head, digest)
    val existing = profileBytes(target, MAX_CHUNK)
    if (existing != null) {
        require(existing.contentEquals(bytes))
        return
    }
    val stage = head.substringBeforeLast('/') + "/.pending-" + java.util.UUID.randomUUID()
    require(stat(stage) == null)
    checkWriter()
    put(stage, bytes.inputStream())
    require(profileBytes(stage, MAX_CHUNK).contentEquals(bytes))
    checkWriter()
    publish(stage, target)
}
