package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.BookGeneration
import io.github.fpqc.doxa.cloudlibrary.v3.canonical
import io.github.fpqc.doxa.cloudlibrary.v3.decode as decodeCanonical
import io.github.fpqc.doxa.cloudlibrary.v3.long
import io.github.fpqc.doxa.cloudlibrary.v3.sha
import io.github.fpqc.doxa.cloudlibrary.v3.uuidName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

internal class ProfileOverflow(kind: ProfileKind) :
    IllegalArgumentException("${kind.wire} exceeds the file size limit")

internal enum class ProfileKind(val wire: String, val limit: Int) {
    PROGRESS("progress", 256 * 1024),
    NOTES("notes", 8 * 1024 * 1024),
    INK("ink", 32 * 1024 * 1024),
    VISIBILITY("visibility", 1024 * 1024),
    BOOKSHELVES("bookshelves", 8 * 1024 * 1024),
    METADATA("metadata", 8 * 1024 * 1024)
}

@Serializable
internal data class ProfileValue(val revision: Long, val digest: String, val payload: JsonElement)

/** A typed address. Only metadata lives outside the authenticated profile. */
@Serializable
internal data class ProfileFile(val kind: ProfileKind, val book: BookGeneration? = null) {
    init {
        require((kind == ProfileKind.BOOKSHELVES) == (book == null))
    }

    fun relativePath(): String {
        if (kind == ProfileKind.METADATA) return "${book!!.bookHash}.${book.generationId}.json"
        val name = "${kind.wire}.json"
        return if (book == null) name else "books/${book.bookHash}/${book.generationId}/$name"
    }

    internal fun envelope(libraryId: String, profileId: String, value: ProfileValue): JsonObject {
        require(uuidName.matches(libraryId) && (book == null || book.libraryId == libraryId))
        require(uuidName.matches(profileId) && profileId[14] == '4' && profileId != libraryId)
        require(value.revision in 1..9007199254740991L)
        return buildJsonObject {
            put("schema", 4)
            put("libraryId", libraryId)
            if (kind != ProfileKind.METADATA) put("profileId", profileId)
            put("kind", kind.wire)
            if (book != null) {
                put("bookHash", book.bookHash)
                put("generationId", book.generationId)
            }
            put("revision", value.revision)
            put("payload", value.payload)
            put("payloadDigest", value.digest)
        }
    }

    // Account for the envelope in the shared canonical decoder's 32-level nesting bound.
    private fun checkDepth(element: JsonElement, depth: Int = 1) {
        require(depth <= 32)
        when (element) {
            is JsonObject -> element.values.forEach { checkDepth(it, depth + 1) }
            is JsonArray -> element.forEach { checkDepth(it, depth + 1) }
            is JsonPrimitive -> return
        }
        require(depth < 32)
    }

    fun encode(libraryId: String, profileId: String, revision: Long, payload: JsonElement): ByteArray {
        checkDepth(payload)
        val value = ProfileValue(revision, payload.canonical().sha(), payload)
        return envelope(libraryId, profileId, value).canonical().also {
            if (it.size > kind.limit) throw ProfileOverflow(kind)
        }
    }

    fun decode(libraryId: String, profileId: String, bytes: ByteArray): ProfileValue {
        require(bytes.size in 1..kind.limit)
        val data = decodeCanonical(bytes)
        val payload = data.getValue("payload")
        val value = ProfileValue(data.long("revision"), payload.canonical().sha(), payload)
        // Equality also rejects unexpected fields, missing identities and digest mismatches.
        require(data == envelope(libraryId, profileId, value))
        return value
    }
}
