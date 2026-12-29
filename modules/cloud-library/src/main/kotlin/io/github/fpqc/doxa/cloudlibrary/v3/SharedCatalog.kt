package io.github.fpqc.doxa.cloudlibrary.v3

import io.github.fpqc.doxa.cloudlibrary.v4.GateProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException
import kotlin.uuid.Uuid

internal const val CATALOG_LIMIT = 32 * 1024 * 1024
internal val catalogSlots = listOf("current", "alternate")

@Serializable
data class CatalogView(val metadata: JsonObject, val hidden: Boolean)

enum class Discovery { LOCAL, SHARED, SCAN, REPAIRED }
enum class Publication { PUBLISHED, LOCAL_ONLY, UNCONFIRMED }
data class DiscoveryResult(val inventory: Inventory, val source: Discovery)

/** Only remote facts enter the manifest. Never serialize local overrides or pending events. */
fun RemoteProvider.discover(previous: Inventory? = null, rebuild: Boolean = false, inspectDamage:Boolean=false,
                            checkpoint: () -> Unit = {}): DiscoveryResult {
    profileReader?.let { reader ->
        checkpoint()
        if (previous != null && previous.library == state.binding.libraryId && previous.revision > cleanRevision())
            throw SetupFailure("Library revision decreased. Review the remote store.")
        val data = reader.catalog(rebuild, inspectDamage)
        if (previous?.library == data.library && previous.revision > data.revision)
            throw SetupFailure("Library revision decreased. Review the remote store.")
        checkpoint()
        return DiscoveryResult(data, Discovery.SCAN)
    }
    // The v3 catalog includes personal visibility. Never even probe those slots for a v4 store.
    if (this is GateProvider || (this is SftpProvider && personal))
        return DiscoveryResult(inventory(inspectDamage = inspectDamage), Discovery.SCAN)
    val rev = cleanRevision()
    val id = state.binding.libraryId
    if (previous?.library == id) {
        if (previous.revision > rev) throw SetupFailure("Library revision decreased. Review the remote store.")
        if (!rebuild && previous.revision == rev && previous.projected)
            return DiscoveryResult(previous, Discovery.LOCAL)
    }
    if (!rebuild) for (slot in catalogSlots) {
        checkpoint()
        val snapshot = try {
            val bytes = readSmall(catalogRead(slot, rev), CATALOG_LIMIT)
            CatalogCodec.read(bytes, id, rev)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            continue
        }
        check(cleanRevision() == rev)
        return DiscoveryResult(snapshot, Discovery.SHARED)
    }
    checkpoint()
    if (!rebuild && !inspectDamage && previous!=null && this is SftpProvider) {
        val repaired=try { repair(previous,rev,checkpoint) }
        catch (cancel:CancellationException) { throw cancel }
        catch (_:Exception) { null }
        if (repaired!=null) return DiscoveryResult(repaired,Discovery.REPAIRED)
        check(cleanRevision()==rev)
    }
    val scan = inventory(inspectDamage=inspectDamage,hints=previous)
    check(scan.revision == rev)
    val views = linkedMapOf<String,CatalogView>()
    for ((hash, record) in scan.books) {
        if (hash in scan.withoutSidecars) continue
        checkpoint()
        val result = pull(record.scope).history().project(record.metadata)
        check(result.pending.isEmpty() && result.quarantined.isEmpty())
        views[hash] = CatalogView(result.metadata, result.hidden == true)
    }
    check(cleanRevision() == rev)
    return DiscoveryResult(scan.copy(views = views, projected = true), Discovery.SCAN)
}

private fun catalogRead(slot: String, rev: Long) = buildJsonObject {
    put("kind", "catalog"); put("slot", slot); put("expectedRevision", rev)
}

/** A failed cache write can never roll back a successful local rebuild. */
fun RemoteProvider.publishCatalog(snapshot: Inventory, checkpoint: () -> Unit = {}): Publication {
    if (readOnly || !snapshot.projected || snapshot.library != state.binding.libraryId ||
        snapshot.problems.isNotEmpty() || snapshot.books.values.any { it.damage!=null }) return Publication.LOCAL_ONLY
    var committing = false
    try {
        checkpoint()
        if (cleanRevision() != snapshot.revision) return Publication.LOCAL_ONLY
        val bytes = CatalogCodec.encode(snapshot)
        val op = UUID.randomUUID().toString()
        val digest = bytes.sha()
        val args = buildJsonObject {
            put("kind", "catalog"); put("length", bytes.size); put("sha256", digest)
            put("expectedRevision", snapshot.revision)
        }
        stage(op, "catalog", bytes)
        checkpoint()
        if (cleanRevision() != snapshot.revision) return Publication.LOCAL_ONLY
        committing = true
        try {
            val result = request(Command.COMMIT, args, op)
            require(result.text("sha256") == digest && result.long("length") == bytes.size.toLong() &&
                result.long("revision") == snapshot.revision)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Reconcile the exact bytes, never create another generation on a lost reply.
            val present = catalogSlots.any { slot ->
                try { readSmall(catalogRead(slot, snapshot.revision), CATALOG_LIMIT).sha() == digest }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { false }
            }
            if (!present) return Publication.UNCONFIRMED
        }
        return if (cleanRevision() == snapshot.revision) Publication.PUBLISHED else Publication.UNCONFIRMED
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        return if (committing) Publication.UNCONFIRMED else Publication.LOCAL_ONLY
    }
}

/** Canonical, individually bounded rows avoid parsing a multi-megabyte JSON tree at once. */
internal object CatalogCodec {
    private const val MAX_ROWS = 100_000
    private const val MAX_ROW = 256 * 1024

    fun encode(data: Inventory): ByteArray = encode(data, 3)

    // The schema 4 cache contains only immutable records and lifecycle flags.
    // Never serialize effective metadata or visibility, even from a projected source.
    fun encodeRecords(data: Inventory): ByteArray {
        require(data.recoverable.isEmpty() && data.books.values.none { it.damage != null })
        return encode(data.copy(views = emptyMap(), projected = true, withoutSidecars = data.books.keys), 4)
    }

    private fun encode(data: Inventory, schema: Int): ByteArray {
        require(data.projected && data.problems.isEmpty() && data.revision >= 0 && data.revision % 2 == 0L)
        val keys = (data.books.keys + data.retired).sorted()
        require(keys.size <= MAX_ROWS)
        val body = ByteArrayOutputStream()
        for (hash in keys) {
            val record = data.books[hash]
            val view = data.views[hash]
            require(hashName.matches(hash))
            if (record != null) {
                require(record.scope.bookHash == hash && record.scope.libraryId == data.library)
                require((view == null) == (hash in data.withoutSidecars))
            }
            val line = buildJsonObject {
                put("hash", hash)
                put("retired", hash in data.retired)
                if (record != null) put("record", record.data)
                if (view != null) {
                    put("metadata", view.metadata); put("hidden", view.hidden)
                }
            }.canonical()
            require(line.size <= MAX_ROW && body.size() + line.size + 1 <= CATALOG_LIMIT - 1024)
            body.write(line); body.write(10)
        }
        val payload = body.toByteArray()
        val header = buildJsonObject {
            put("schema", schema); put("projection", 1); put("libraryId", data.library)
            put("revision", data.revision); put("generation", Uuid.generateV7().toString())
            put("count", keys.size); put("sourceManifestDigest", payload.sha())
        }.canonical()
        val result = header + byteArrayOf(10) + payload
        return result + result.sha().encodeToByteArray()
    }

    fun read(bytes: ByteArray, id: String, revision: Long? = null): Inventory =
        decodeCatalog(bytes, id, revision, 3)

    fun readRecords(bytes: ByteArray, id: String, revision: Long? = null): Inventory =
        decodeCatalog(bytes, id, revision, 4)

    private fun decodeCatalog(bytes: ByteArray, id: String, revision: Long?, schema: Long): Inventory {
        require(bytes.size in 65..CATALOG_LIMIT)
        val end = bytes.size - 64
        fun digest(start: Int) = MessageDigest.getInstance("SHA-256").apply {
            update(bytes, start, end - start)
        }.digest().hex()
        require(digest(0) == bytes.decodeToString(end))
        var cursor = 0
        fun line(limit: Int): JsonObject {
            val start = cursor
            while (cursor < end && bytes[cursor] != 10.toByte()) cursor++
            require(cursor < end && cursor - start in 1..limit)
            return decode(bytes.copyOfRange(start, cursor++))
        }
        val header = line(960)
        require(header.keys == setOf("schema","projection","libraryId","revision","generation","count","sourceManifestDigest"))
        val rev = header.long("revision")
        require(rev >= 0 && rev % 2 == 0L && (revision == null || rev == revision))
        require(header.long("schema") == schema && header.long("projection") == 1L && header.text("libraryId") == id)
        val generation = header.text("generation")
        require(uuidName.matches(generation) && generation[14] == '7')
        require(header.text("sourceManifestDigest") == digest(cursor))
        val count = header.long("count").also { require(it in 0L..MAX_ROWS.toLong()) }
        val books = linkedMapOf<String,EntryRecord>()
        val retired = mutableSetOf<String>()
        val views = mutableMapOf<String,CatalogView>()
        val empty = mutableSetOf<String>()
        var previous = ""
        repeat(count.toInt()) {
            val row = line(MAX_ROW)
            val hash = row.text("hash")
            require(hashName.matches(hash) && hash > previous)
            previous = hash
            require(row["retired"] == JsonPrimitive(true) || row["retired"] == JsonPrimitive(false))
            if (row.getValue("retired").jsonPrimitive.boolean) retired.add(hash)
            if ("record" !in row) {
                require(hash in retired && row.size == 2)
            } else {
                val data = row.getValue("record").jsonObject
                val key = BookGeneration(id, hash, data.text("generationId"))
                val record = EntryRecord(key, data)
                require((data["predecessorTombstoneDigest"] != JsonNull) == (hash in retired))
                books[hash] = record
                if ("metadata" in row) {
                    require(schema == 3L && row.size == 5 && row["hidden"] in setOf(JsonPrimitive(true), JsonPrimitive(false)))
                    val fields = row.getValue("metadata").jsonObject
                    for ((name,value) in fields) if (value != JsonNull) {
                        if (name == "authors") value.jsonArray.forEach { require(it.jsonPrimitive.isString) }
                        else if (name in setOf("title","series","seriesIndex","language","description"))
                            require(value.jsonPrimitive.isString)
                    }
                    views[hash] = CatalogView(fields, row.getValue("hidden").jsonPrimitive.boolean)
                } else {
                    require(row.size == 3)
                    empty.add(hash)
                }
            }
        }
        require(cursor == end)
        return Inventory(id,rev,books,emptyMap(),retired,System.currentTimeMillis(),empty,views,schema == 3L)
    }
}
