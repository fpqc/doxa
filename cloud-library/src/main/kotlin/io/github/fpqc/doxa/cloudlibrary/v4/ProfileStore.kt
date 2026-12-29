package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** A persisted outbox cannot silently acquire a different writer, including after a handoff. */
@Serializable
internal data class ProfileAccess(
    val owner: OwnerIdentity, val role: String, val grantId: String?, val rootId: String?,
    val handoffId: String? = null, val accessRevision: Long = 1, val isOwner: Boolean = grantId == null
) {
    // The same profile always has a single live role. A revision change fences its old outbox.
    val managesLibrary get() = role == "manager"
    fun canRead(kind: ProfileKind) = kind == ProfileKind.METADATA || role != "guest"
    fun canWrite(kind: ProfileKind) = if (kind == ProfileKind.METADATA) managesLibrary else role != "guest"

    init {
        require(role in libraryRoles && accessRevision > 0 && (!isOwner || role == "manager"))
        require(grantId != null || isOwner)
        require(grantId == null || handoffId == null)
        val id = grantId ?: handoffId
        require((id == null) == (rootId == null))
        if (id != null) {
            require(uuidName.matches(id) && id[14] == '4' && id != owner.profileId)
            require(requireNotNull(rootId).matches(Regex("[0-9]+-[0-9]+")))
        }
    }
}

internal interface ProfileStore {
    val access: ProfileAccess
    fun read(file: ProfileFile): ProfileValue?
    fun replace(file: ProfileFile, expected: ProfileValue?, payload: JsonElement): ProfileValue
    fun scanShared(): Inventory
    fun recordsForCatalog(rebuild: Boolean): Inventory = scanShared()
    fun sharedRevision(): Long
}

internal val emptyPayload = JsonArray(emptyList())

internal fun ProfileFile.merge(library: String, prior: JsonArray, edits: JsonArray): JsonArray {
    require(book == null || book.libraryId == library)
    return when (kind) {
        ProfileKind.BOOKSHELVES -> Shelves.merge(library, prior, edits)
        ProfileKind.METADATA -> ReadingData.metadata(book!!, prior, edits)
        else -> ReadingData.merge(book!!, kind, prior, edits)
    }
}

/** Validate the entire candidate, including edits inherited from other installations. */
internal fun ProfileFile.validate(library: String, value: ProfileValue, prior: ProfileValue? = null) {
    val rows = value.payload.jsonArray
    require(rows.isNotEmpty() && rows.canonical().sha() == value.digest)
    require(merge(library, prior?.payload?.jsonArray ?: emptyPayload, rows) == rows) {
        "Invalid ${kind.wire} history or ordering"
    }
    if (kind != ProfileKind.PROGRESS && kind != ProfileKind.BOOKSHELVES) {
        val view = EventHistory(book!!, rows.map { LibraryEvent.mint(it.jsonObject) }).project()
        require(view.pending.isEmpty() && view.quarantined.isEmpty()) { "Incomplete or conflicting history" }
    }
}

internal fun ProfileFile.newMemberships(library: String, prior: ProfileValue?, value: ProfileValue): Set<BookGeneration> {
    if (kind != ProfileKind.BOOKSHELVES) return emptySet()
    val seen = prior?.payload?.jsonArray.orEmpty().mapTo(hashSetOf()) { it.jsonObject.text("eventId") }
    return value.payload.jsonArray.mapNotNullTo(mutableSetOf()) {
        val row = it.jsonObject
        if (row.text("eventId") in seen || row.text("action") !in setOf("add", "remove")) null
        else BookGeneration(library, row.text("bookHash"), row.text("generationId"))
    }
}
