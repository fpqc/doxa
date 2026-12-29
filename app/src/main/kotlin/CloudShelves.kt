package io.github.fpqc.doxa

import android.util.AtomicFile
import androidx.room.withTransaction
import io.github.fpqc.doxa.cloudlibrary.v3.BookGeneration
import io.github.fpqc.doxa.cloudlibrary.v3.EventClock
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileShelf
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.BookShelfCrossRef
import io.github.fpqc.doxa.data.ShelfEntity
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

/** The Room id and the protocol UUID are independent. Only materialized memberships can be edited here. */
@Serializable
internal data class AppliedShelf(
    val id: String, val name: String, val order: Long, val members: Set<BookGeneration>
) {
    fun row() = ProfileShelf(id, name, order, members)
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

/** The PrimaryLibrary mutex serializes snapshots, network operations and local projection. */
internal class CloudShelves(private val desk: PrimaryLibrary) {
    private val db by lazy { AppDatabase.getDatabase(desk.context) }
    private val dao get() = db.shelfDao()
    private val prefs get() = desk.prefs
    private fun claim(id: String) = "shelf-owner/$id"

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
        check(desk.manager.state?.profileKey == key && server.state.binding.libraryId == inventory.library)
        val disk = AtomicFile(File(desk.context.noBackupFilesDir, "reading/profiles/$key/shelves"))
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
        val saved = if (disk.baseFile.exists() || File(disk.baseFile.path + ".bak").exists())
            Json.decodeFromString<ShelfCheckpoint>(disk.readFully().decodeToString()) else ShelfCheckpoint()
        val remote = reader.shelves(saved.profile)
        val books = inventory.books.values.filter { desk.reading.owns(desk.localId(it), it) }
            .associate { desk.localId(it) to it.scope }
        val live = books.values.toSet()
        val local = db.withTransaction { input(books) }
        val materialized = local.books.values.toSet()
        val applied = saved.applied.mapValues { (_, shelf) ->
            shelf.copy(members = shelf.members.intersect(materialized))
        }
        val edits = local.localChanges(applied, accepts = { id ->
            if (id.startsWith("profile-") || id in saved.retired) false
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
        val ids = queued.entries.associate { it.value.id to it.key }
        val present = local.books.entries.associate { it.value to it.key }
        val incoming = remote.view(live).associate { shelf ->
            val id = ids[shelf.id] ?: "profile-$key-${shelf.id}"
            id to AppliedShelf(shelf.id, shelf.name, shelf.order, shelf.members.intersect(present.keys))
        }
        val removed = queued.keys - incoming.keys
        db.withTransaction {
            if (input(books) != local) throw SetupFailure("Shelves changed during refresh. Refresh again to merge the edits.")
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
        }
        save(ShelfCheckpoint(remote.checkpoint(), incoming, saved.retired + removed))
        check(prefs.edit().remove(desk.pref("shelfPending")).commit())
    }
}
