package io.github.fpqc.doxa

import android.util.AtomicFile
import androidx.room.withTransaction
import io.github.fpqc.doxa.cloudlibrary.v3.BookGeneration
import io.github.fpqc.doxa.cloudlibrary.v3.EventClock
import io.github.fpqc.doxa.cloudlibrary.v3.Inventory
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileShelf
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.BookShelfCrossRef
import io.github.fpqc.doxa.data.ShelfEntity
import io.github.fpqc.doxa.data.toRecentFileEntity
import io.github.fpqc.doxa.shared.AnnotationIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Inside the shelf write transaction, give just the requested, live catalog books a
 * foreign-key parent. Reuse the detached download representation so a later download
 * restores the same row. IGNORE preserves any existing local copy and reading state.
 */
internal suspend fun AppDatabase.materializeShelfBooks(ids: Collection<String>, catalog: SftpCatalog): Set<String> {
    val rows = ids.mapNotNull { id -> catalog.books[id]?.row(id)?.toRecentFileEntity() }
    if (rows.isEmpty()) return emptySet()
    val inserted = recentFileDao().insertDownloads(rows)
    return rows.indices.filter { inserted[it] != -1L }.mapTo(hashSetOf()) { rows[it].bookId }
}

/** The Room id and the protocol UUID are independent. Only materialized memberships can be edited here. */
@Serializable
internal data class AppliedShelf(
    val id: String, val name: String, val order: Long, val members: Set<BookGeneration>
) {
    fun row() = ProfileShelf(id, name, order, members)
}

// A hash can have a historical tombstone even when the current generation is live.
internal fun Inventory.retires(scope: BookGeneration): Boolean =
    scope.libraryId == library && scope.bookHash in retired && scope.bookHash !in problems &&
        scope.bookHash !in recoverable && books[scope.bookHash]?.scope != scope

// Forget connection clears the catalog. The same profile's shelf checkpoint still
// identifies the old generations. Resolve only IDs still owned by those generations.
internal fun Inventory.retiredShelfIds(
    shelves: Collection<AppliedShelf>,
    liveIds: Set<String>,
    ownedId: (BookGeneration) -> String?,
): Map<BookGeneration, String> {
    if (retired.isEmpty() || incomplete || !projected || revision < 0 || revision % 2L != 0L) return emptyMap()
    return shelves.asSequence().flatMap { it.members }.distinct().filter { retires(it) }
        .mapNotNull { scope -> ownedId(scope)?.takeUnless { it in liveIds }?.let { scope to it } }.toMap()
}

@Serializable
private data class ShelfCheckpoint(
    val profile: String? = null, val applied: Map<String, AppliedShelf> = emptyMap(),
    val retired: Set<String> = emptySet()
)

internal data class ShelfInput(
    val rows: Map<String, ShelfEntity>,
    val members: Map<String, Set<String>>,
    val books: Map<String, BookGeneration>
) {
    /** Only reuse a Room identity. No previous profile history or queue crosses this boundary. */
    fun reusableIds(
        previous: Map<String, AppliedShelf>, oldKey: String, exclude: Set<String>,
        retiredMembers: Set<BookGeneration> = emptySet(),
        claim: (String) -> String?
    ): Map<String, String> {
        val counts = previous.values.groupingBy { it.id }.eachCount()
        return buildMap {
            for ((id, prior) in previous) {
                if (id in exclude || counts[prior.id] != 1) continue
                val owner = claim(id)
                if (owner != oldKey && !(owner == null && id == "profile-$oldKey-${prior.id}")) continue
                val row = rows[id] ?: continue
                if (row.isSmart || row.isDeleted || row.name.trim() != prior.name) continue
                val known = members[id].orEmpty().mapNotNullTo(mutableSetOf()) { books[it] }
                if (known == prior.members - retiredMembers) put(prior.id, id)
            }
        }
    }

    fun localChanges(
        old: Map<String, AppliedShelf>, accepts: (String) -> Boolean,
        newId: () -> String = { AnnotationIds.next() }
    ): Map<String, AppliedShelf> = buildMap {
        for ((id, shelf) in rows) {
            if (shelf.isDeleted || shelf.isSmart || shelf.name.isBlank()) continue
            val previous = old[id]
            val known = members[id].orEmpty().mapNotNullTo(mutableSetOf()) { books[it] }
            if (previous == null && !accepts(id)) continue
            put(id, AppliedShelf(previous?.id ?: newId(), shelf.name.trim(), previous?.order ?: shelf.createdAt, known))
        }
    }
}

// Only the immediately preceding, same-grant permission revision is eligible. Never
// look back through a Guest interval to find an older personal checkpoint.
internal fun previousShelfKey(
    currentRole: String?, keys: Map<String, String>, exists: (String) -> Boolean, pending: (String) -> Boolean
): String? {
    val previousRole = when (currentRole) {
        "friend" -> "manager"
        "manager" -> "friend"
        else -> return null
    }
    val old = keys.keys.filter(exists).singleOrNull() ?: return null
    return old.takeIf { keys[it] == previousRole && !pending(it) }
}

/** The PrimaryLibrary mutex serializes snapshots, network operations and local projection. */
internal class CloudShelves(private val desk: PrimaryLibrary) {
    private val db by lazy { AppDatabase.getDatabase(desk.context) }
    private val dao get() = db.shelfDao()
    private val prefs get() = desk.prefs
    private fun claim(id: String) = "shelf-owner/$id"

    // A confirmed tombstone ends membership even if this device keeps an independent
    // local copy. Losing connectivity or merely dropping the catalog never comes here.
    suspend fun retire(ids: List<String>) {
        if (ids.isEmpty()) return
        db.withTransaction {
            for (batch in ids.chunked(400)) dao.removeBooksFromAllShelves(batch)
        }
    }

    private var observation: Job? = null

    @OptIn(FlowPreview::class)
    @Synchronized fun watch() {
        if (desk.manager.state?.profileKey == null || observation?.isActive == true) return
        observation = desk.scope.launch(Dispatchers.IO) {
            var previous: Set<String>? = null
            combine(dao.getAllActiveShelves(), dao.getAllBookShelfCrossRefs()) { shelves, links ->
                shelves.filterNot { it.isSmart }.associateBy { it.id } to links.toSet()
            }.distinctUntilChanged().onEach { (shelves, _) ->
                val old = previous
                previous = shelves.keys
                val key = desk.manager.state?.profileKey ?: return@onEach
                if (old == null) return@onEach
                val added = shelves.keys - old
                if (added.isNotEmpty()) {
                    val edit = prefs.edit()
                    for (id in added) if (!id.startsWith("profile-") && !prefs.contains(claim(id)))
                        edit.putString(claim(id), key)
                    edit.apply()
                }
            }.drop(1).debounce(350).collect {
                if (desk.canSyncReading && desk.manager.provider?.profileReader != null) desk.shelvesChanged()
            }
        }
    }

    private suspend fun input(live: Map<String, BookGeneration>): ShelfInput {
        val shelves = dao.getAllUserShelvesForSync().associateBy { it.id }
        val parents = db.recentFileDao().getAllBookIds().toSet()
        val refs = shelves.keys.associateWith { id ->
            dao.getCrossRefsForShelf(id).mapTo(mutableSetOf()) { it.bookId }
        }
        return ShelfInput(shelves, refs, live.filterKeys { it in parents })
    }

    /** Keep Room → remote UUID associations during owner activation, never a previous grant's outbox. */
    fun rebind(from: String, to: String) {
        require(listOf(from,to).all { it.matches(Regex("[a-f0-9]{64}")) })
        val before = AtomicFile(File(desk.context.noBackupFilesDir, "reading/profiles/$from/shelves"))
        if (!before.baseFile.exists() && !File(before.baseFile.path + ".bak").exists()) return
        val previous = Json.decodeFromString<ShelfCheckpoint>(before.readFully().decodeToString())
        val destination = AtomicFile(File(desk.context.noBackupFilesDir, "reading/profiles/$to/shelves"))
        val stream = destination.startWrite()
        try {
            stream.write(Json.encodeToString(previous.copy(profile = null)).encodeToByteArray())
            destination.finishWrite(stream)
        } catch (error: Throwable) {
            destination.failWrite(stream)
            throw error
        }
        val edit = prefs.edit()
        for (id in previous.applied.keys) edit.putString(claim(id), to)
        check(edit.commit())
    }

    suspend fun sync() {
        val server = desk.manager.provider ?: return
        val reader = server.profileReader ?: return
        val inventory = desk.index ?: return
        if (!desk.canSyncReading || !reader.canWriteReading) return
        watch()
        val key = reader.accessKey
        val state = server.state
        check(desk.manager.state?.profileKey == key && state.binding.libraryId == inventory.library)
        fun checkpoint(access: String) = AtomicFile(File(desk.context.noBackupFilesDir, "reading/profiles/$access/shelves"))
        fun AtomicFile.hasSnapshot() = baseFile.exists() || File(baseFile.path + ".bak").exists()
        fun AtomicFile.load() = Json.decodeFromString<ShelfCheckpoint>(readFully().decodeToString())
        val disk = checkpoint(key)
        fun save(value: ShelfCheckpoint) {
            val output = disk.startWrite()
            try {
                output.write(Json.encodeToString(value).encodeToByteArray())
                disk.finishWrite(output)
            } catch (error: Throwable) {
                disk.failWrite(output)
                throw error
            }
        }
        val saved = if (disk.hasSnapshot()) disk.load() else ShelfCheckpoint()
        val revision = state.accessRevision
        val previousKey = if (revision != null && revision > 1 && state.grantId != null &&
            state.profileId == reader.profileId && (saved.profile == null || prefs.getBoolean(desk.pref("shelfPending"), false)))
            previousShelfKey(state.readerRole, reader.previousBookKeys(revision - 1),
                exists = { checkpoint(it).hasSnapshot() },
                pending = { prefs.getBoolean("${inventory.library}/$it/shelfPending", false) })
        else null
        val priorBindings = previousKey?.let { checkpoint(it).load().applied }.orEmpty()
        val remote = reader.shelves(saved.profile)
        val liveIds = hashSetOf<String>()
        val books = buildMap {
            for (book in inventory.books.values) {
                val id = desk.localId(book)
                liveIds.add(id)
                if (desk.reading.owns(id, book)) put(id, book.scope)
            }
        }
        val live = books.values.toSet()
        // A book can be deleted while this reader changes roles. The new checkpoint
        // starts empty, so also check the same clean prior grant used for shelf aliases.
        fun retiredIds(access: String, shelves: Collection<AppliedShelf>) =
            inventory.retiredShelfIds(shelves, liveIds) { scope ->
                val path = "${scope.bookHash}/${scope.generationId}"
                val id = prefs.getString("${inventory.library}/$access/id/$path", null)
                    ?: "cloud-$access-${scope.bookHash}-${scope.generationId}"
                id.takeIf { desk.reading.owns(it, scope, access) }
            }
        val priorRetired = previousKey?.let { retiredIds(it, priorBindings.values) }.orEmpty()
        retire((retiredIds(key, saved.applied.values).values + priorRetired.values).distinct())
        val local = db.withTransaction { input(books) }
        val materialized = local.books.values.toSet()
        val applied = saved.applied.mapValues { (_, shelf) ->
            shelf.copy(members = shelf.members.intersect(materialized))
        }
        val edits = local.localChanges(applied, accepts = { id ->
            if (id.startsWith("profile-") || id in saved.retired || id in priorBindings) false
            else prefs.getString(claim(id), null)?.let { it == key }
                ?: local.members[id].orEmpty().any { it in local.books }
        })
        val deleted = applied.filterKeys { local.rows[it]?.isDeleted == true }.values.mapTo(hashSetOf()) { it.id }
        val claims = prefs.edit()
        for (id in edits.keys - applied.keys) claims.putString(claim(id), key)
        check(claims.commit())
        val clock = EventClock(System.currentTimeMillis(), android.os.SystemClock.elapsedRealtime())
        remote.queue(AnnotationIds.device, clock, live, applied.values.map { it.row() },
            edits.values.map { it.row() }, deleted)
        // Never infer deletion from a missing Room row. A missing parent may be a removed download.
        val queued = applied.filterValues { it.id !in deleted } + edits
        check(prefs.edit().putBoolean(desk.pref("shelfPending"), true).commit())
        save(ShelfCheckpoint(remote.checkpoint(), queued, saved.retired))
        remote.sync(inventory)
        remote.warning?.let { throw SetupFailure(it) }
        check(server === desk.manager.provider && key == desk.manager.state?.profileKey)
        // Only a live UUID returned by the current reader can adopt an old Room id.
        // Do this after queueing, so missing or edited old rows cannot generate changes.
        val aliases = if (previousKey == null) emptyMap() else local.reusableIds(
            priorBindings, previousKey, queued.keys + saved.retired, priorRetired.keys
        ) { prefs.getString(claim(it), null) }
        val ids = aliases + queued.entries.associate { it.value.id to it.key }
        val view = remote.view(live)
        val bindings = books.entries.associate { it.value to it.key }
        val missing = view.flatMapTo(hashSetOf()) { it.members }
            .mapNotNull { bindings[it] }.filterNot { it in local.books }
        val (projected, retired) = db.withTransaction {
            if (input(books) != local) throw SetupFailure(cloudText(R.string.cl_lib_shelves_changed_during_refresh_refresh_again_to_merge))
            val catalog = desk.ui.catalog.value
            check(catalog.libraryId == inventory.library && key == desk.manager.state?.profileKey)
            val added = db.materializeShelfBooks(missing, catalog)
            val present = bindings.filterValues { it in local.books || it in added }
            val incoming = view.associate { shelf ->
                val id = ids[shelf.id] ?: "profile-$key-${shelf.id}"
                id to AppliedShelf(shelf.id, shelf.name, shelf.order, shelf.members.intersect(present.keys))
            }
            val removed = queued.keys - incoming.keys
            val now = System.currentTimeMillis()
            for ((id, shelf) in incoming) {
                val row = local.rows[id]
                if (row == null) dao.insertShelf(ShelfEntity(id, shelf.name, createdAt = now, updatedAt = now))
                else if (row.name != shelf.name) dao.updateShelfName(id, shelf.name, now)
                val previous = local.members[id].orEmpty().intersect(local.books.keys)
                val members = shelf.members.mapTo(mutableSetOf()) { present.getValue(it) }
                for (batch in (previous - members).chunked(400)) dao.removeBooksFromShelf(id, batch)
                val additions = (members - previous).map { BookShelfCrossRef(it, id, now) }
                if (additions.isNotEmpty()) dao.insertBookShelfCrossRefs(additions)
            }
            for (id in removed) {
                val existing = local.members[id].orEmpty()
                val tracked = existing.intersect(local.books.keys)
                for (batch in tracked.chunked(400)) dao.removeBooksFromShelf(id, batch)
                // A local shelf containing independent books survives a remote deletion.
                if (existing == tracked) dao.markShelfAsDeleted(id, now)
            }
            incoming to removed
        }
        save(ShelfCheckpoint(remote.checkpoint(), projected, saved.retired + retired))
        val finish = prefs.edit().remove(desk.pref("shelfPending"))
        for (id in aliases.values) if (id in projected) finish.putString(claim(id), key)
        check(finish.commit())
    }
}
