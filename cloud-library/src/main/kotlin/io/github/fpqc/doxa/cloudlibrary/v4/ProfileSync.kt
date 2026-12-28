package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.util.concurrent.CancellationException

/** Persist one row atomically per (access, file). A failed save must leave the previous row intact. */
@Serializable
internal data class ProfileCheckpoint(
    val access: ProfileAccess, val file: ProfileFile, val lastGood: ProfileValue?, val pending: JsonArray,
    val localOnly: JsonArray = emptyPayload
)

internal data class FileSyncResult(val file: ProfileFile, val warning: String? = null)

/** One serial queue per authenticated scope. Local saves precede delivery, including offline. */
internal class ProfileSync(
    private val access: ProfileAccess,
    restored: List<ProfileCheckpoint> = emptyList(),
    private val persist: (ProfileCheckpoint) -> Unit
) {
    private val library = access.owner.binding.libraryId
    private val cache = mutableMapOf<ProfileFile, ProfileCheckpoint>()

    init {
        for (row in restored) {
            require(row.access == access && row.file !in cache)
            checkFile(row.file)
            require(row.lastGood == null || access.canRead(row.file.kind))
            require(row.pending.isEmpty() || access.canWrite(row.file.kind))
            require(row.localOnly.isEmpty() || !access.canRead(row.file.kind))
            require(row.file.merge(library, emptyPayload, row.localOnly) == row.localOnly)
            row.lastGood?.let {
                val bytes = row.file.encode(library, access.owner.profileId, it.revision, it.payload)
                require(row.file.decode(library, access.owner.profileId, bytes) == it)
                row.file.validate(library, it)
            }
            require(row.file.merge(library, emptyPayload, row.pending) == row.pending)
            cache[row.file] = row
        }
    }

    private fun checkFile(file: ProfileFile) {
        require(file.book == null || file.book.libraryId == library)
    }

    private fun row(file: ProfileFile): ProfileCheckpoint {
        checkFile(file)
        return cache[file] ?: ProfileCheckpoint(access, file, null, emptyPayload)
    }

    private fun save(value: ProfileCheckpoint) {
        if (row(value.file) == value) return
        persist(value)
        cache[value.file] = value
    }

    @Synchronized fun export(file: ProfileFile): ByteArray = Json.encodeToString(row(file)).encodeToByteArray()

    @Synchronized fun pending() = cache.values.filter { it.pending.isNotEmpty() }.map { it.file }

    @Synchronized fun local(file: ProfileFile): JsonArray {
        val state = row(file)
        if (!access.canRead(file.kind)) return state.localOnly
        return file.merge(library, state.lastGood?.payload?.jsonArray ?: emptyPayload, state.pending)
    }

    @Synchronized fun enqueue(file: ProfileFile, change: JsonObject) {
        val state = row(file)
        if (file.kind == ProfileKind.METADATA && !access.managesLibrary) throw SetupFailure("DENIED")
        val current = local(file)
        val delta = JsonArray(listOf(change))
        val combined = if (file.kind == ProfileKind.PROGRESS)
            ReadingData.movement(file.book!!, current, change)
        else file.merge(library, current, delta)
        if (combined == current) return
        // Guest data never enters the outbox, even while offline or after a restart.
        if (!access.canRead(file.kind)) save(state.copy(localOnly = combined))
        else save(state.copy(pending = file.merge(library, state.pending, delta)))
    }

    @Synchronized fun reading(book: BookGeneration): BookProjection = ReadingData.project(
        book, local(ProfileFile(ProfileKind.NOTES, book)), local(ProfileFile(ProfileKind.INK, book)),
        local(ProfileFile(ProfileKind.VISIBILITY, book))
    )

    @Synchronized fun shelves(live: Set<BookGeneration>) =
        Shelves.project(library, local(ProfileFile(ProfileKind.BOOKSHELVES)), live)

    private fun checkJoined(file: ProfileFile, payload: JsonArray) {
        if (file.kind != ProfileKind.NOTES && file.kind != ProfileKind.INK) return
        val book = requireNotNull(file.book)
        fun facts(kind: ProfileKind) = if (kind == file.kind) payload
            else row(ProfileFile(kind, book)).lastGood?.payload?.jsonArray ?: emptyPayload
        val view = ReadingData.project(book, facts(ProfileKind.NOTES), facts(ProfileKind.INK), emptyPayload)
        require(view.quarantined.isEmpty()) { "Conflicting annotation history" }
    }

    private fun reconcile(store: ProfileStore, file: ProfileFile, upload: Boolean, required: Boolean) {
        val state = row(file)
        repeat(3) {
            val remote = store.read(file)
            val prior = state.lastGood
            if (remote == null) {
                require(!required && prior == null) { "Previously saved data is missing" }
            } else {
                if (prior != null) require(remote.revision > prior.revision || remote == prior)
                file.validate(library, remote, prior)
            }
            if (!upload || state.pending.isEmpty()) {
                remote?.let { checkJoined(file, it.payload.jsonArray) }
                save(state.copy(lastGood = remote))
                return
            }
            val rows = remote?.payload?.jsonArray ?: emptyPayload
            val merged = file.merge(library, rows, state.pending)
            checkJoined(file, merged)
            // A reply may have been lost after the server accepted the exact edit.
            val confirmed = if (merged == rows) remote else try {
                store.replace(file, remote, merged)
            } catch (error: SetupFailure) {
                if (error.reason == "STALE") return@repeat
                throw error
            }
            save(state.copy(lastGood = confirmed, pending = emptyPayload))
            return
        }
        throw SetupFailure("STALE")
    }

    private fun one(store: ProfileStore, file: ProfileFile, upload: Boolean, required: Boolean = false): FileSyncResult {
        val problem = try {
            reconcile(store, file, upload, required)
            null
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            val action = when {
                e is SetupFailure && e.reason == "STALE" -> "Another device is editing this file. Retry shortly."
                e is SetupFailure && e.reason == "DENIED" -> "Access denied. Check this device’s grant."
                e is CloudConnectionLost -> "Connection lost. Reconnect to retry."
                e is ProfileOverflow || e is SetupFailure && e.reason == "LIMIT" ->
                    "File size limit reached. Export the local edits."
                e is java.io.IOException -> "Could not sync. Check access and retry. Local edits are preserved."
                else -> "Could not verify the history. Check the server copy or export local edits."
            }
            "${file.kind.wire} · $action"
        }
        return FileSyncResult(file, problem)
    }

    @Synchronized fun sync(store: ProfileStore, files: Collection<ProfileFile> = pending()): List<FileSyncResult> {
        require(store.access == access)
        files.forEach(::checkFile)
        return files.distinct().filter { access.canRead(it.kind) }
            .map { one(store, it, upload = access.canWrite(it.kind)) }
    }

    /** Never serve a previous projection just because the bundle revision matches. */
    @Synchronized fun catalog(store: ProfileStore, rebuild: Boolean = false): Inventory {
        require(store.access == access)
        val base = store.recordsForCatalog(rebuild)
        require(base.library == library)
        val problems = base.problems.toMutableMap()
        val views = base.books.mapValues { (hash, record) ->
            val file = ProfileFile(ProfileKind.METADATA, record.scope)
            val present = hash !in base.withoutSidecars
            if (present || row(file).lastGood != null) {
                one(store, file, upload = false, required = present).warning?.let { problems[hash] = it }
            }
            // Public views never include private visibility or unconfirmed local overrides.
            val events = row(file).lastGood?.payload?.jsonArray ?: emptyPayload
            CatalogView(ReadingData.effectiveMetadata(record, events), hidden = false)
        }
        check(store.sharedRevision() == base.revision)
        val result = base.copy(views = views, projected = true, problems = problems)
        if (rebuild && store is OwnerLibrary) store.publishRecords(result)
        return result
    }
}
