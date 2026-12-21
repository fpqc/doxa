package io.github.fpqc.doxa.cloudlibrary

import com.github.luben.zstd.Zstd
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.SftpException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.*
import java.security.MessageDigest
import java.util.UUID

internal const val V2 = "doxa-v2"
private const val MAX_SNAPSHOT = 32 * 1024 * 1024
private const val MAX_CHANGE = 65536
private val digest = Regex("[a-f0-9]{64}")
private fun ByteArray.hash() = MessageDigest.getInstance("SHA-256").digest(this).hexDigest()
private fun valid(ok: Boolean) { if (!ok) throw LibraryConflict() }
private fun uuid(value: String) = valid(UUID.fromString(value).toString() == value)

data class CatalogRevision(val library: String, val uuid: String, val revision: String, val book: RemoteBook?)

@Serializable internal data class Descriptor(val schema: Int, val library: String, val base: String) {
    init { uuid(library); valid(schema == 2 && digest.matches(base)) }
}

@Serializable internal data class Entry(
    val uuid: String, val revision: String, val book: RemoteBook?,
    val origin: String = requireNotNull(book).id,
) {
    init { uuid(uuid); valid(digest.matches(revision) && digest.matches(origin)) }
}

@Serializable internal data class Change(
    val library: String, val uuid: String, val previous: String?, val book: RemoteBook?,
) {
    init {
        uuid(library)
        uuid(uuid)
        valid(previous == null && book != null || previous != null && digest.matches(previous))
    }
}

@Serializable internal data class Snapshot(val library: String, val records: List<Entry>, val applied: Set<String>) {
    init {
        uuid(library)
        valid(applied.all(digest::matches))
        valid(records.all { it.revision in applied || it.book?.id == it.revision })
        valid(records.map { it.uuid }.toSet().size == records.size)
        valid(records.map { it.origin }.toSet().size == records.size)
        valid(records.mapNotNull { it.book?.id }.toSet().size == records.count { it.book != null })
    }

    fun merge(pending: Map<String, Change>): Snapshot {
        val entries = records.associateByTo(linkedMapOf()) { it.uuid }
        // Order each revision chain by its predecessor, independent of directory order.
        for ((id, changes) in pending.entries.groupBy { it.value.uuid }) {
            val chain = changes.associateBy { it.value.previous }
            valid(chain.size == changes.size)
            repeat(chain.size) {
                val (hash, change) = chain[entries[id]?.revision] ?: throw LibraryConflict()
                valid(change.library == library)
                entries[id] = Entry(id, hash, change.book, entries[id]?.origin ?: requireNotNull(change.book).id)
            }
        }
        return Snapshot(library, entries.values.toList(), applied + pending.keys)
    }

    fun compressed(): ByteArray {
        val bytes = Json { encodeDefaults = true }.encodeToString(this).encodeToByteArray()
        valid(bytes.size <= MAX_SNAPSHOT)
        return Zstd.compress(bytes)
    }
}

private fun unpack(bytes: ByteArray): Snapshot {
    val size = Zstd.getFrameContentSize(bytes)
    valid(size in 1L..MAX_SNAPSHOT.toLong())
    return Json.decodeFromString(Zstd.decompress(bytes, size.toInt()).decodeToString(throwOnInvalidSequence = true))
}

internal fun ChannelSftp.attrs(path: String) = try {
    lstat(path)
} catch (e: SftpException) {
    if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE) throw e
    null
}

internal fun ChannelSftp.directory(path: String): Boolean {
    val info = attrs(path) ?: return false
    valid(info.isDir && !info.isLink)
    return true
}

internal fun ChannelSftp.ensureDirectory(path: String) {
    if (!directory(path)) try { mkdir(path) } catch (e: SftpException) {
        if (!directory(path)) throw e
    }
}

private fun ChannelSftp.bytes(path: String, max: Int): ByteArray {
    val info = lstat(path)
    valid(info.isReg && info.size in 1L..max.toLong())
    val data = ByteArray(info.size.toInt())
    DataInputStream(get(path)).use { it.readFully(data); valid(it.read() == -1) }
    return data
}

private fun ChannelSftp.publish(path: String, data: ByteArray) {
    val tmp = path + ".tmp-" + UUID.randomUUID()
    try {
        put(tmp).use { it.write(data) }
        valid(bytes(tmp, data.size).contentEquals(data))
        try { rename(tmp, path) } catch (e: SftpException) {
            if (attrs(path) == null || !bytes(path, data.size).contentEquals(data)) throw e
            rm(tmp)
        }
    } catch (e: Exception) {
        try { rm(tmp) } catch (_: SftpException) {}
        throw e
    }
}

/** Reuse only for a single pinned destination and one connection at a time. */
class CatalogCache(expectedLibrary: String? = null) {
    internal val index = RemoteCatalog(expectedLibrary)
}

internal class RemoteCatalog(private val expectedLibrary: String?) {
    var descriptor: Descriptor? = null
        private set
    var current: Snapshot? = null
        private set
    var legacy = false
        private set
    private val snapshots = "$V2/catalog/snapshots"
    private val journal = "$V2/catalog/changes"

    fun refresh(c: ChannelSftp): Snapshot? {
        if (!c.directory(V2)) {
            valid(descriptor == null && expectedLibrary == null)
            legacy = c.directory("doxa-v1")
            return null
        }
        val head = Json.decodeFromString<Descriptor>(c.bytes("$V2/library.json", 4096).decodeToString())
        valid(expectedLibrary == null || expectedLibrary == head.library)
        valid(descriptor == null || descriptor == head)
        valid(c.directory("$V2/catalog") && c.directory(journal))
        fun listChanges(): Set<String> {
            val names = mutableSetOf<String>()
            c.ls(journal) { entry ->
                if (entry.filename.endsWith(".json")) {
                    val id = entry.filename.removeSuffix(".json")
                    valid(digest.matches(id) && entry.attrs.isReg)
                    names.add(id)
                }
                ChannelSftp.LsEntrySelector.CONTINUE
            }
            return names
        }
        val names = try {
            listChanges()
        } catch (e: SftpException) {
            // A writer can rename its temporary file between READDIR and the server's stat.
            // Discard partial results and retry once, still rejecting a missing journal.
            if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE || !c.directory(journal)) throw e
            listChanges()
        }
        val start = current ?: recover(c, head, names)
        valid(names.containsAll(start.applied))
        val missing = names - start.applied
        val next = if (missing.isEmpty()) start else start.merge(missing.associateWith { id ->
            val bytes = c.bytes("$journal/$id.json", MAX_CHANGE)
            valid(bytes.hash() == id)
            Json.decodeFromString<Change>(bytes.decodeToString(throwOnInvalidSequence = true))
        })
        legacy = false
        descriptor = head
        current = next
        return next
    }

    private fun recover(c: ChannelSftp, head: Descriptor, names: Set<String>): Snapshot {
        valid(c.directory(snapshots))
        val candidates = mutableListOf<Pair<Int, String>>()
        c.ls(snapshots) { entry ->
            val name = entry.filename
            if (name.endsWith(".json.zst") && entry.attrs.isReg) {
                val count = name.substringBefore('-').toIntOrNull()
                val hash = name.substringAfter('-').removeSuffix(".json.zst")
                if (count != null && count in 1..names.size && digest.matches(hash)) candidates.add(count to hash)
            }
            ChannelSftp.LsEntrySelector.CONTINUE
        }
        val choices = candidates.sortedByDescending { it.first }.map { (n, hash) -> "$n-$hash" } +
            listOf(head.base, "backup-" + head.base)
        for (stem in choices) {
            try {
                val bytes = c.bytes("$snapshots/$stem.json.zst", MAX_SNAPSHOT)
                valid(bytes.hash() == stem.substringAfter('-'))
                val snapshot = unpack(bytes)
                valid(snapshot.library == head.library && names.containsAll(snapshot.applied))
                valid(snapshot.applied.size == (stem.substringBefore('-').toIntOrNull() ?: 0))
                return snapshot
            } catch (e: Exception) {
                if (e !is LibraryConflict && e !is IllegalArgumentException &&
                    e !is com.github.luben.zstd.ZstdException &&
                    !(e is SftpException && e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE)) throw e
            }
        }
        throw LibraryConflict()
    }

    fun initialize(c: ChannelSftp, books: List<RemoteBook>, prepare: (String) -> Unit = {}) {
        val stage = ".doxa-init-" + UUID.randomUUID()
        val library = UUID.randomUUID().toString()
        val snapshot = Snapshot(library, books.map { Entry(key(library, it.id), it.id, it) }, emptySet())
        val packed = snapshot.compressed()
        val head = Descriptor(2, library, packed.hash())
        c.mkdir(stage)
        try {
            for (dir in listOf("catalog", "catalog/changes", "catalog/snapshots", "objects")) c.mkdir("$stage/$dir")
            for (prefix in listOf("", "backup-")) {
                c.publish("$stage/catalog/snapshots/$prefix${head.base}.json.zst", packed)
            }
            c.publish("$stage/library.json", Json.encodeToString(head).encodeToByteArray())
            prepare(stage)
            try { c.rename(stage, V2) } catch (e: SftpException) {
                if (!c.directory(V2) || legacy) throw e
                removeStage(c, stage)
            }
        } catch (e: Exception) {
            // Only clean our unpublished staging tree. Never traverse links.
            try { removeStage(c, stage) } catch (cleanup: Exception) { e.addSuppressed(cleanup) }
            throw e
        }
        refresh(c)
    }

    private fun removeStage(c: ChannelSftp, path: String, depth: Int = 0) {
        if (!c.directory(path)) return
        valid(depth <= 2)
        for (entry in c.ls(path)) {
            val name = entry.filename
            if (name == "." || name == "..") continue
            valid(name.matches(Regex("[a-zA-Z0-9.-]+")) && !entry.attrs.isLink)
            if (entry.attrs.isDir) removeStage(c, "$path/$name", depth + 1)
            else c.rm("$path/$name")
        }
        c.rmdir(path)
    }

    fun key(library: String, id: String) = UUID.nameUUIDFromBytes("$library/$id".encodeToByteArray()).toString()

    fun publish(c: ChannelSftp, change: Change) {
        val start = checkNotNull(refresh(c))
        val data = Json.encodeToString(change).encodeToByteArray()
        valid(data.size <= MAX_CHANGE)
        val id = data.hash()
        if (id in start.applied) return
        val next = start.merge(mapOf(id to change))
        c.publish("$journal/$id.json", data)
        current = next
        if (next.applied.size % 128 == 0) compact(c)
    }

    fun compact(c: ChannelSftp) {
        val state = checkNotNull(current)
        if (state.applied.isEmpty()) return
        val data = state.compressed()
        c.publish("$snapshots/${state.applied.size}-${data.hash()}.json.zst", data)
    }
}
