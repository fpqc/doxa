package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

/** Android sees a capability, never a writable path or a caller-selected profile. */
class ProfileReader internal constructor(private val store: ProfileStore) {
    internal companion object {
        fun key(access: ProfileAccess) = Json.encodeToJsonElement(access).canonical().sha()
    }
    val accessKey = key(store.access)
    val profileId = store.access.owner.profileId
    val managesLibrary get() = store.access.managesLibrary
    val canWriteReading get() = store.access.canWrite(ProfileKind.NOTES)

    /**
     * Local file lookup only. Keep the grant, profile and pinned store fixed. An access
     * revision still owns its own queue, checkpoints and permissions. Older clients did
     * not remember the last connected revision, so bound the one-time lookback.
     */
    fun previousBookKeys(lastConnected: Long?): Map<String, String> {
        val current = store.access
        if (current.isOwner || current.accessRevision <= 1) return emptyMap()
        val latest = current.accessRevision - 1
        val revisions: Iterable<Long> = if (lastConnected != null && lastConnected in 1..latest)
            listOf(lastConnected)
        else latest downTo maxOf(1L, latest - 7)
        return buildMap {
            for (revision in revisions) for (role in libraryRoles) {
                put(key(current.copy(role = role, accessRevision = revision)), role)
            }
        }
    }

    private val catalog = ProfileSync(store.access) {}
    fun catalog(rebuild: Boolean = false, inspectDamage: Boolean = false): Inventory {
        val data = catalog.catalog(store, rebuild, inspectDamage)
        // Room's cached projection stores either an effective view or evidence of no metadata.
        // Preserve the last verified view if a previously observed metadata file disappears.
        val absent = data.withoutSidecars - data.problems.keys
        return data.copy(views = data.views - absent, withoutSidecars = absent)
    }

    fun book(scope: BookGeneration, saved: String? = null) = ProfileBook(store, scope, saved)
    fun shelves(saved: String? = null) = ProfileShelves(store, saved)
}

@Serializable
private data class LocalProfileArchive(
    val key: String, val book: BookGeneration?, val rows: List<ProfileCheckpoint>
)

/** One local atomic checkpoint contains the prior verified data and the exact pending events. */
private class Checkpoint(
    private val store: ProfileStore, private val scope: BookGeneration?, saved: String?
) {
    private val key = ProfileReader.key(store.access)
    private val rows = linkedMapOf<ProfileFile, ProfileCheckpoint>()
    private val warnings = linkedMapOf<ProfileFile, String>()
    val sync: ProfileSync

    init {
        require(scope == null || scope.libraryId == store.access.owner.binding.libraryId)
        if (saved != null) {
            val old = Json.decodeFromString<LocalProfileArchive>(saved)
            require(old.key == key && old.book == scope)
            old.rows.forEach { require(it.file.book == scope && rows.put(it.file, it) == null) }
        }
        sync = ProfileSync(store.access, rows.values.toList()) { rows[it.file] = it }
    }

    fun encode(): String = Json.encodeToString(LocalProfileArchive(key, scope, rows.values.toList()))
    // An explicit refresh may revalidate a failed file. Delivery in the same pass must
    // leave it alone, even when other edits can go through.
    fun refresh(files: Collection<ProfileFile>, inventory: Inventory? = null) {
        for (result in sync.sync(store, files, inventory)) {
            if (result.warning == null) warnings.remove(result.file)
            else warnings[result.file] = result.warning
        }
    }
    fun deliver() = refresh(sync.pending().filterNot { it in warnings })
    val warning get() = warnings.values.firstOrNull()
    fun blocked(kind: ProfileKind) = ProfileFile(kind, scope) in warnings
}

class ProfileBook internal constructor(
    store: ProfileStore, private val scope: BookGeneration, saved: String?
) {
    private val state = Checkpoint(store, scope, saved)
    private val kinds = listOf(ProfileKind.NOTES, ProfileKind.INK, ProfileKind.VISIBILITY, ProfileKind.METADATA)
    private fun file(kind: ProfileKind) = ProfileFile(kind, scope)
    private fun rows(kind: ProfileKind) = state.sync.local(file(kind))
    val warning get() = state.warning
    val progressAvailable get() = !state.blocked(ProfileKind.PROGRESS)
    val annotationsAvailable get() = !state.blocked(ProfileKind.NOTES) && !state.blocked(ProfileKind.INK)
    val metadataAvailable get() = !state.blocked(ProfileKind.METADATA)
    val metadataPending get() = file(ProfileKind.METADATA) in state.sync.pending()
    val hasPending get() = state.sync.pending().isNotEmpty()

    fun checkpoint() = state.encode()
    fun positions(): List<JsonObject> = rows(ProfileKind.PROGRESS).map { it.jsonObject }
    fun history() = EventHistory(scope, kinds.flatMap { kind -> rows(kind).map { LibraryEvent.mint(it.jsonObject) } })

    /** A previously saved checkpoint can retry after a process death, including a lost final reply. */
    fun pull() = state.refresh((kinds + ProfileKind.PROGRESS).map(::file))
    fun queuePosition(position: JsonObject) = state.sync.enqueue(file(ProfileKind.PROGRESS), position)

    fun queue(events: List<LibraryEvent>) {
        if (events.isEmpty()) return
        val ink = rows(ProfileKind.INK).mapTo(hashSetOf()) { it.jsonObject.text("itemId") }
        for (event in events) {
            require(event.scope == scope)
            if (event.kind == "annotation" && event.fields?.get("kind") == JsonPrimitive("INK")) ink.add(event.item)
        }
        // Edits and deletes do not repeat the annotation's drawing kind.
        val groups = events.groupBy { event ->
            when (event.kind) {
                "annotation" -> if (event.item in ink) ProfileKind.INK else ProfileKind.NOTES
                "bookmark", "highlight", "note" -> ProfileKind.NOTES
                "metadata" -> ProfileKind.METADATA
                "visibility" -> ProfileKind.VISIBILITY
                else -> error("Unsupported profile event")
            }
        }
        for ((kind, changes) in groups) {
            val rows = changes.map { decode(it.row()).getValue("event").jsonObject }
            state.sync.enqueueBatch(file(kind), JsonArray(rows))
        }
    }

    /** Persist checkpoint() after queueing and before this call. */
    fun deliver() = state.deliver()
}

data class ProfileShelf(val id: String, val name: String, val order: Long, val members: Set<BookGeneration>)

/** The Android Room adapter assigns a stable cloud UUID before creating a shelf. */
class ProfileShelves internal constructor(private val store: ProfileStore, saved: String?) {
    private val state = Checkpoint(store, null, saved)
    private val file = ProfileFile(ProfileKind.BOOKSHELVES)
    private val library = store.access.owner.binding.libraryId
    val warning get() = state.warning
    fun checkpoint() = state.encode()
    fun sync(inventory: Inventory? = null) = state.refresh(listOf(file), inventory)
    fun view(live: Set<BookGeneration>) = state.sync.shelves(live).map {
        ProfileShelf(it.shelfId, it.name, it.order, it.members)
    }

    /** Compare explicit local edits to the last applied projection. Absence alone never deletes a shelf. */
    fun queue(
        device: String, clock: EventClock, live: Set<BookGeneration>,
        before: List<ProfileShelf>, after: List<ProfileShelf>, deleted: Set<String>
    ) {
        val prior = before.associateBy { it.id }
        var seq = state.sync.local(file).filter { it.jsonObject.text("deviceId") == device }
            .maxOfOrNull { it.jsonObject.long("sequence") } ?: 0L
        val events = mutableListOf<JsonObject>()
        fun draft(id: String, change: Shelves.Change) {
            events += Shelves.draft(library, device, ++seq, clock, id, change, live)
                ?: throw SetupFailure("Check the device clock. Shelf changes are saved locally.")
        }
        for (id in deleted) if (id in prior) draft(id, Shelves.Delete)
        for (shelf in after) {
            val old = prior[shelf.id]
            if (old == null) draft(shelf.id, Shelves.Create(shelf.name, shelf.order))
            else {
                if (old.name != shelf.name) draft(shelf.id, Shelves.Rename(shelf.name))
                if (old.order != shelf.order) draft(shelf.id, Shelves.Move(shelf.order))
            }
            val previous = old?.members.orEmpty()
            for (member in shelf.members - previous) draft(shelf.id, Shelves.Add(member))
            for (member in previous - shelf.members) if (member in live) draft(shelf.id, Shelves.Remove(member))
        }
        if (events.isNotEmpty()) state.sync.enqueueBatch(file, JsonArray(events))
    }
}
