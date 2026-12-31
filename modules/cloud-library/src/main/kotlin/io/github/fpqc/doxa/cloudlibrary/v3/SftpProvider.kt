package io.github.fpqc.doxa.cloudlibrary.v3

import io.github.fpqc.doxa.cloudlibrary.v4.OwnerIdentity
import io.github.fpqc.doxa.cloudlibrary.v4.profileBytes
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerFallback
import io.github.fpqc.doxa.cloudlibrary.v4.FallbackHost
import io.github.fpqc.doxa.cloudlibrary.v4.FallbackPublication
import kotlinx.serialization.json.*
import java.io.*
import java.security.MessageDigest
import java.util.UUID

/** No exec channel, including on errors. One writing device is a precondition of this transport. */
internal class SftpProvider(
    host: Host, state: ConnectionState, private val owner: OwnerIdentity,
    private val fallback: OwnerFallback? = null
) : BoundProvider(host, state, false), StreamingInventory {
    init {
        require(owner.binding == binding && state.mode == Mode.SFTP)
        require(fallback == null || host is FallbackHost && fallback.plan.owner == owner)
    }

    private fun recheckWriter(expectedRevision: Long) {
        checkStore()
        host.requireHelperAbsent()
        check(revision() == expectedRevision)
    }

    private fun checkStore() {
        if (fallback != null) fallback.checkStore(host)
        else owner.checkStore(host)
    }

    internal fun checkLive(book: BookGeneration): String {
        require(binding.libraryId == book.libraryId)
        val life = chain(book.bookHash)
        if (life.active != book.generationId) throw SetupFailure("Book generation changed. Refresh the library.")
        val path = "$root/objects/${book.bookHash}.${book.generationId}"
        host.checkDirectory(path)
        val data = record(path, book.bookHash, book.generationId, life.head)
        val content = requireNotNull(host.stat("$path/content"))
        require(content.regular && content.size == data.long("length"))
        return data.text("format")
    }

    private val root = binding.root
    private fun revision() = requireNotNull(host.stat("$root/revision")).also { require(it.regular) }.size

    override fun initialize() {
        check(fallback == null)
        host.requireHelperAbsent()
        check(state.sftpWarningAccepted)
        if (host.storeHeader(root) != null)
            throw SetupFailure("This folder already contains a library. Open it or choose an empty folder.")
        for (file in listOf("lock", "revision")) {
            require(host.stat("$root/$file") == null)
            host.put("$root/$file", byteArrayOf().inputStream())
        }
        for (name in requiredDirs) host.mkdir("$root/$name")
        host.mkdir("$root/profiles")
        host.mkdir(owner.directory)
        host.mkdir("${owner.directory}/books")
        host.requireHelperAbsent()
        publish("$root/library.json", buildJsonObject {
            put("schema", 4)
            put("encoding", 1)
            put("layout", "bundle1")
            put("libraryId", binding.libraryId)
            put("createdAtMillis", System.currentTimeMillis())
            put("ownerProfileId", owner.profileId)
            put("access", "personal")
        })
        checkStore()
    }

    private fun publish(path: String, value: JsonObject) {
        val bytes = value.canonical()
        val tmp = path.substringBeforeLast('/') + "/.pending-" + UUID.randomUUID()
        require(host.stat(tmp) == null)
        host.put(tmp, bytes.inputStream())
        require(host.get(tmp).use { it.bounded(bytes.size) }.contentEquals(bytes))
        require(host.stat(path) == null)
        host.publish(tmp, path)
    }

    private fun directory(path: String): String {
        host.checkDirectory(path.substringBeforeLast('/'))
        if (host.stat(path) == null) host.mkdir(path)
        require(host.stat(path)?.directory == true)
        return path
    }

    private fun part(args: JsonObject) = when (val kind = args.text("kind")) {
        "record" -> "record.json"
        "content", "cover" -> kind
        else -> throw SetupFailure("Unknown file kind")
    }

    private fun transfer(path: String, output: OutputStream?): JsonObject {
        host.checkDirectory(path.substringBeforeLast('/'))
        val file = requireNotNull(host.stat(path))
        require(file.regular)
        val hash = MessageDigest.getInstance("SHA-256")
        host.get(path).use { input ->
            val buffer = ByteArray(65536)
            var remaining = file.size
            while (remaining > 0) {
                val count = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                if (count < 0) throw EOFException()
                hash.update(buffer, 0, count)
                output?.write(buffer, 0, count)
                remaining -= count
            }
            require(input.read() == -1)
        }
        return buildJsonObject { put("length", file.size); put("sha256", hash.digest().hex()) }
    }

    private fun stage(op: String, args: JsonObject, input: InputStream): JsonObject {
        require(args.keys == setOf("kind", "length", "sha256"))
        val name = part(args)
        val length = args.long("length")
        val limit = when (name) {
            "record.json" -> 65536L
            else -> 9007199254740991L
        }
        require(length in 0..limit && hashName.matches(args.text("sha256")))
        val journal = directory("$root/operations/$op")
        require(listOf("intent.json", "receipt.json", "$name.verified").none { host.stat("$journal/$it") != null })
        val path = directory("$root/staging/$op") + "/$name"
        require(host.stat(path) == null)
        val bounded = object : InputStream() {
            var remaining = length
            override fun read(): Int = error("Bulk transfer only")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (remaining == 0L) return -1
                val n = input.read(b, off, minOf(remaining, len.toLong()).toInt())
                if (n < 0) throw EOFException()
                remaining -= n
                return n
            }
        }
        host.put(path, bounded)
        require(bounded.remaining == 0L && input.read() == -1)
        val result = transfer(path, null)
        require(result["length"] == args["length"] && result["sha256"] == args["sha256"])
        publish("$journal/$name.verified", args)
        return result
    }

    private fun json(path: String): JsonObject {
        require(host.stat(path)?.regular == true)
        return decode(host.get(path).use { it.bounded(65536) })
    }

    private fun children(path: String): List<String> {
        if (host.stat(path) == null) return emptyList()
        host.checkDirectory(path)
        return host.list(path)
    }

    private data class Chain(val removed: Set<String>, val head: JsonElement, val active: String?)

    private fun generations(): Map<String,List<String>> {
        val names=children("$root/objects")
        require(names.size<=100000 && names.distinct().size==names.size)
        return names.groupBy({ name ->
            name.substringBefore('.').also { require(hashName.matches(it)) }
        }, { name ->
            name.substringAfter('.').also { require(uuidName.matches(it)) }
        })
    }

    private fun chain(hash: String, known: List<String>?=null, history:Boolean=true): Chain {
        require(hashName.matches(hash))
        val life = "$root/lifecycle/$hash"
        val links = mutableMapOf<JsonElement, Pair<String, String>>()
        if (history) for (name in children(life)) {
            if (name.startsWith(".pending-")) continue
            val digest = name.removeSuffix(".json")
            require(name == "$digest.json" && hashName.matches(digest))
            val entry = json("$life/$name")
            require(entry.canonical().sha() == digest && entry.text("sha256") == hash &&
                entry.text("libraryId") == binding.libraryId)
            val gen = entry.text("generationId")
            require(uuidName.matches(gen))
            require(links.put(entry.getValue("predecessorTombstoneDigest"), digest to gen) == null)
        }
        val removed = mutableSetOf<String>()
        var head: JsonElement = JsonNull
        while (links.isNotEmpty()) {
            val (digest, gen) = links.remove(head) ?: throw SetupFailure("Library conflict")
            require(removed.add(gen))
            head = JsonPrimitive(digest)
        }
        val live = (known ?: generations()[hash].orEmpty()).filterNot(removed::contains)
        if (live.size > 1) throw SetupFailure("Library conflict")
        return Chain(removed, head, live.singleOrNull())
    }

    private fun record(path: String, hash: String, gen: String, head: JsonElement): JsonObject {
        host.checkDirectory(path)
        return validateRecord(json("$path/record.json"),hash,gen,head)
    }

    private fun validateRecord(r:JsonObject,hash:String,gen:String,head:JsonElement):JsonObject {
        require(r.long("schema") == 3L && r.text("libraryId") == binding.libraryId &&
            r.text("generationId") == gen && r.text("sha256") == hash &&
            r["predecessorTombstoneDigest"] == head && r.long("length") >= 0)
        require(r.text("format").isNotEmpty() && r.text("originalFilename").isNotEmpty())
        require(r.long("importedAtMillis") >= 0 && (r["metadata"] is JsonObject || r.text("extractionStatus").isNotEmpty()))
        val source = r.getValue("provenance").jsonObject
        require(source.text("kind").isNotEmpty() && source.text("id").isNotEmpty())
        return r
    }

    // Reuse the bounded remainder only for the exact next page of this clean scan.
    private var remainder: Triple<Long,String,java.util.TreeMap<String,JsonObject>>? = null
    private fun sidecarNames(): Set<String> {
        val sidecars=children("$root/sidecars").toSet()
        for (name in sidecars) {
            if (name.startsWith(".pending-")) {
                val suffix = name.removePrefix(".pending-")
                if (uuidName.matches(suffix) || suffix.matches(Regex("[0-9a-f]{32}"))) continue
            }
            val parts = name.split('.')
            if (parts.size != 3 || !hashName.matches(parts[0]) || !uuidName.matches(parts[1]) ||
                parts[1][14] != '7' || parts[2] != "json")
                throw SetupFailure("Unexpected shared data. Check the library format before refreshing.")
        }
        return sidecars
    }

    // Private to this open owner session. Never import a v3 or caller-provided projection.
    private var bundlesForRefresh: Inventory? = null

    // A restricted gate or a withdrawn gate must not consume or publish personal-mode slots.
    private fun savedRecords(rev: Long): Inventory? {
        if (fallback != null) return null
        for (slot in catalogSlots) {
            try {
                if (host.stat("$root/catalog")?.directory != true) return null
                val bytes = host.profileBytes("$root/catalog/$slot", CATALOG_LIMIT) ?: continue
                return CatalogCodec.readRecords(bytes, binding.libraryId, rev)
            } catch (e: java.util.concurrent.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Optional snapshot. Try the alternate, then authoritative discovery.
            }
        }
        return null
    }

    /** Invoked only with a freshly confirmed publication or a complete explicit rebuild. */
    @Synchronized internal fun publishRecords(snapshot: Inventory): Publication {
        if (fallback != null || !state.sftpWarningAccepted || snapshot.library != binding.libraryId ||
            snapshot.problems.isNotEmpty() || snapshot.recoverable.isNotEmpty())
            return Publication.LOCAL_ONLY
        var committing = false
        return try {
            val bytes = CatalogCodec.encodeRecords(snapshot)
            val op = UUID.randomUUID().toString()
            val rev = snapshot.revision
            withConnection {
                recheckWriter(rev)
                installRecords(op, rev, bytes) { committing = true }
                recheckWriter(rev)
                Publication.PUBLISHED
            }
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (_: Exception) {
            if (committing) Publication.UNCONFIRMED else Publication.LOCAL_ONLY
        }
    }

    @Synchronized internal fun ownerRecords(rebuild: Boolean): Inventory {
        if (!rebuild) {
            val rev = cleanRevision() // Also validates the current owner and any fallback interval.
            val prior = bundlesForRefresh ?: withConnection { savedRecords(rev) }
            if (prior == null) return scanOwnerRecords()
            if (rev < prior.revision) throw SetupFailure("Library revision decreased. Review the remote store.")
            if (rev == prior.revision) {
                // Metadata replacements do not change the bundle revision. Discover new files
                // and let ProfileSync validate their bodies, including edits at existing paths.
                val names = withConnection { sidecarNames() }
                val missing = prior.books.keys.toMutableSet()
                val matches = names.all { name ->
                    if (name.startsWith(".pending-")) return@all true
                    val hash = name.substringBefore('.')
                    val record = prior.books[hash] ?: return@all false
                    name == "$hash.${record.scope.generationId}.json" && missing.remove(hash)
                }
                if (matches) {
                    return prior.copy(withoutSidecars = missing, checked = System.currentTimeMillis())
                        .also { bundlesForRefresh = it }
                }
            }
        }
        return scanOwnerRecords()
    }

    private fun scanOwnerRecords(): Inventory {
        bundlesForRefresh = null
        return inventory().also {
            if (it.problems.isEmpty() && it.recoverable.isEmpty()) bundlesForRefresh = it
        }
    }

    // A full SFTP discovery has already read the entire bounded, sorted inventory.
    // Fence the scan once on each side before exposing rows. Explicit cursor requests
    // still use exchange() and validate the store and token for each remote call.
    @Synchronized override fun streamScan(rev: Long, accept: (JsonObject) -> Unit) {
        withConnection {
            remainder = null
            checkStore()
            check(rev >= 0 && rev % 2 == 0L && revision() == rev)
            val rows = collectInventory(records = true, cursor = "")
            checkStore()
            check(revision() == rev)
            while (rows.isNotEmpty()) accept(rows.pollFirstEntry().value)
        }
    }

    private fun inventory(args: JsonObject, rev: Long): JsonObject {
        val cursor = if ("cursor" in args) args.text("cursor").also { require(args.long("revision") == rev) } else ""
        val continuation = remainder?.takeIf { cursor.isNotEmpty() && it.first == rev && it.second == cursor && args["records"]==JsonPrimitive(true) }
        remainder = null
        val page = continuation?.third ?: collectInventory(args["records"] == JsonPrimitive(true), cursor)
        val entries = List(minOf(128,page.size)) { page.pollFirstEntry() }
        val more = page.isNotEmpty()
        if (more && args["records"]==JsonPrimitive(true)) remainder = Triple(rev,entries.last().key,page)
        return buildJsonObject {
            put("entries", JsonArray(entries.map { it.value }))
            put("cursor", if (more) JsonPrimitive(entries.last().key) else JsonNull)
            put("final", !more)
            put("revision", rev)
        }
    }

    private fun collectInventory(records: Boolean, cursor: String): java.util.TreeMap<String, JsonObject> {
        val page = java.util.TreeMap<String, JsonObject>()
        var budget = 64L * 1024 * 1024
        fun add(key: String, row: JsonObject) {
            if (key > cursor) {
                require(key.length <= 1024)
                page[key] = row
                budget -= row.canonical().size
                require(budget >= 0 && page.size <= 100000)
            }
        }
        val sidecars=sidecarNames()
        val objects=generations()
        val history=children("$root/lifecycle").toSet()
        val hashes=objects.keys + history
        for (batch in hashes.chunked(32)) {
        val paths=batch.mapNotNull { h -> objects[h]?.singleOrNull()?.let { "$root/objects/$h.$it" } }
        val reads=if(paths.isEmpty()) emptyMap() else host.bundles(paths)
        for (hash in batch) {
            val gens=objects[hash].orEmpty()
            val chain = try { chain(hash,gens,hash in history) } catch(e:SetupFailure) {
                if(e.reason!="Library conflict") throw e
                add("conflict/$hash",buildJsonObject { put("kind","conflict");put("sha256",hash) })
                continue
            }
            for (generation in chain.removed) {
                val file = "$hash.$generation.json"
                if (file in sidecars) add("sidecars/$file", buildJsonObject {
                    put("kind", "leftover"); put("sha256", hash); put("generationId", generation)
                })
            }
            if (hash in history) for (name in children("$root/lifecycle/$hash")) {
                if (name.startsWith(".pending-")) continue
                add("lifecycle/$hash/$name", buildJsonObject {
                    put("kind", "lifecycle"); put("sha256", hash); put("digest", name.removeSuffix(".json"))
                    put("head", chain.head == JsonPrimitive(name.removeSuffix(".json")))
                })
            }
            for (g in gens) {
                require(uuidName.matches(g))
                val path = "$root/objects/$hash.$g"
                val read=reads[path] ?: host.bundles(listOf(path)).getValue(path)
                var inline:JsonObject?=null
                val kind = when {
                    g in chain.removed -> if (host.list(path).isEmpty()) continue else "leftover"
                    read.length == null -> "missingContent"
                    !read.hasRecord -> "missingRecord"
                    else -> try {
                        inline=validateRecord(decode(requireNotNull(read.bytes)), hash, g, chain.head)
                        require(inline.long("length")==read.length)
                        "object"
                    } catch (_: IllegalArgumentException) { "malformedRecord" }
                      catch (_: NoSuchElementException) { "malformedRecord" }
                }
                add("objects/$hash.$g", buildJsonObject {
                    put("kind", kind); put("sha256", hash); put("generationId", g)
                    if (records) inline?.let {
                        put("record", it)
                        put("hasMetadata", "$hash.$g.json" in sidecars)
                    }
                })
            }
        }
        }
        for (stage in children("$root/staging")) {
            if (uuidName.matches(stage) && children("$root/staging/$stage").isEmpty()) continue
            add("staging/$stage", buildJsonObject {
                put("kind", "leftover"); put("entryDigest", stage.toByteArray().sha())
            })
        }
        return page
    }

    private fun advance(expected: Long) {
        recheckWriter(expected)
        host.put("$root/revision", byteArrayOf(1).inputStream(), append = true)
        check(revision() == expected + 1)
    }

    private fun publicationProof(op:String,scope:JsonObject) = buildJsonObject {
            put("libraryId", binding.libraryId); put("operationId", op)
            for (key in listOf("sha256", "generationId", "recordDigest", "length", "predecessorTombstoneDigest"))
                put(key, scope.getValue(key))
            put("scopeDigest", scope.canonical().sha()); put("state", "complete")
        }
    // Exceptional scan. A receipt alone, a stale catalog or a matching title is insufficient.
    private fun membership(k: BookGeneration, rev: Long): JsonObject {
        val h = k.bookHash
        val g = k.generationId
        val live = chain(h)
        require(live.active == g && rev % 2 == 0L)
        val dir = "$root/objects/$h.$g"
        host.checkDirectory(dir)
        if (host.stat("$dir/record.json") != null) {
            val valid = try {
                record(dir,h,g,live.head)
                true
            } catch (_: IllegalArgumentException) { false }
              catch (_: NoSuchElementException) { false }
            require(!valid)
        }
        var found: JsonObject? = null
        for (op in children("$root/operations")) {
            if (!uuidName.matches(op)) continue
            val path = "$root/operations/$op"
            host.checkDirectory(path)
            if (host.stat("$path/intent.json") == null) continue
            val intent = json("$path/intent.json")
            val s = intent.getValue("scope").jsonObject
            if (s["action"] != JsonPrimitive("publish") || s["sha256"] != JsonPrimitive(h) ||
                s["generationId"] != JsonPrimitive(g)) continue
            require(found == null && intent.size == 3 && intent.text("operationId") == op &&
                intent.text("libraryId") == binding.libraryId && s.size == 7)
            val expected = s.long("expectedRevision")
            require(expected in 0 until rev && expected % 2 == 0L &&
                s["predecessorTombstoneDigest"] == live.head && hashName.matches(s.text("recordDigest")))
            val proof = publicationProof(op,s)
            found = if (host.stat("$path/receipt.json") != null) {
                require(json("$path/receipt.json") == proof)
                proof
            } else JsonObject(proof + ("state" to JsonPrimitive("missingReceipt")))
        }
        val evidence = requireNotNull(found)
        val content = transfer("$dir/content",null)
        if (content.text("sha256") != h || content["length"] != evidence["length"])
            throw IntegrityFailure("Damaged content")
        require(chain(h) == live && revision() == rev)
        return evidence
    }

    /** Resume an exact pre-commit checkpoint after a lost SFTP session. */
    internal fun resumeFallback(pending: FallbackPublication) {
        require(fallback == pending.receipt)
        resumePublication(pending.operation, pending.args)
    }

    internal fun resumePersonal(op: String, args: JsonObject) {
        require(fallback == null && uuidName.matches(op) && args.keys == setOf("scope"))
        val scope = args.getValue("scope").jsonObject
        require(scope.keys == setOf("action", "expectedRevision", "sha256", "generationId",
            "recordDigest", "length", "predecessorTombstoneDigest"))
        BookGeneration(binding.libraryId, scope.text("sha256"), scope.text("generationId"))
        require(hashName.matches(scope.text("recordDigest")) && scope.text("action") == "publish")
        checkStore()
        host.requireHelperAbsent()
        // Before a durable intent, ordinary queue reconciliation can restage the upload.
        // Never finish an unrelated writer's transaction just because the revision is odd.
        host.checkDirectory("$root/operations")
        val journal = "$root/operations/$op"
        if (host.stat(journal) == null) return
        host.checkDirectory(journal)
        if (host.stat("$journal/intent.json") == null) return
        resumePublication(op, args)
    }

    private fun resumePublication(op: String, args: JsonObject) {
        checkStore()
        val rev = revision()
        val status = publication(op, args, true, rev)
        val result = when (status.text("state")) {
            "complete" -> status
            "published" -> publication(op, JsonObject(args + ("finalizeOnly" to JsonPrimitive(true))), false, rev)
            "staging", "indeterminate" -> publication(op, args, false, rev, resume = true)
            else -> throw SetupFailure("Could not verify the interrupted upload. Inspect the library before resuming.")
        }
        check(result.text("state") == "complete")
    }

    private fun publication(op: String, args: JsonObject, status: Boolean, rev: Long, resume: Boolean = false): JsonObject {
        val scope = args.getValue("scope").jsonObject
        require(scope.text("action") == "publish")
        val finalize = args["finalizeOnly"] == JsonPrimitive(true)
        require(!finalize || !status)
        val h = scope.text("sha256")
        val g = scope.text("generationId")
        require(uuidName.matches(g) && g[14] == '7')
        val chain = chain(h)
        require(g !in chain.removed && chain.head == scope["predecessorTombstoneDigest"])
        val expected = scope.long("expectedRevision")
        require(expected >= 0 && expected % 2 == 0L)
        val journal = "$root/operations/$op"
        val staged = "$root/staging/$op"
        val published = "$root/objects/$h.$g"
        val intent = buildJsonObject {
            put("libraryId", binding.libraryId); put("operationId", op); put("scope", scope)
        }
        val proof = publicationProof(op,scope)
        fun outcome(value: String) = buildJsonObject { put("state", value) }
        if (host.stat(journal) == null && status) return outcome("absent")
        host.checkDirectory(journal)
        if (fallback != null) require(host.stat("$journal/issuer.json") == null)
        val begun = host.stat("$journal/intent.json") != null
        if (begun) require(json("$journal/intent.json") == intent)
        val recorded = host.stat("$journal/receipt.json") != null
        if (recorded) {
            require(begun && json("$journal/receipt.json") == proof && chain.active == g)
            if (rev >= expected + 2) return proof
            require(rev == expected + 1)
        }
        if (finalize) {
            require(begun && rev == expected + 1 && chain.active == g && host.stat(staged)==null)
            val live=record(published,h,g,chain.head)
            require(live.canonical().sha()==scope.text("recordDigest") && live["length"]==scope["length"])
            val content=transfer("$published/content",null)
            require(content.text("sha256")==h && content["length"]==live["length"])
            live["cover"]?.jsonObject?.let { cover ->
                val check=transfer("$published/cover",null)
                require(check["sha256"]==cover["sha256"] && check["length"]==cover["length"])
            }
            check(revision()==rev && this.chain(h).active==g)
            if(!recorded) publish("$journal/receipt.json",proof)
            advance(rev)
            return proof
        }
        if (status) return outcome(when {
            begun && chain.active == g -> "published"
            begun -> "indeterminate"
            host.stat(staged) != null -> "staging"
            else -> "absent"
        })
        val interrupted = resume && begun
        require((rev == expected || (interrupted && rev == expected + 1)) &&
            chain.active == null && (!begun || interrupted))
        val rec = record(staged, h, g, chain.head)
        require(rec.canonical().sha() == scope.text("recordDigest") && rec["length"] == scope["length"])
        require(listOf("transform", "parentSha256", "parentGenerationId").none { it in rec })
        val parts = mutableMapOf("content" to rec, "record.json" to buildJsonObject {
            put("length", rec.canonical().size); put("sha256", rec.canonical().sha())
        })
        rec["cover"]?.let { parts["cover"] = it.jsonObject }
        require(host.list(staged).toSet() == parts.keys)
        for ((name, expectedPart) in parts) {
            val marker = json("$journal/$name.verified")
            require(part(marker) == name)
            val actual = transfer("$staged/$name", null)
            for (key in listOf("length", "sha256"))
                require(marker[key] == expectedPart[key] && actual[key] == marker[key])
        }
        val journals=children("$root/operations").map { other ->
            require(uuidName.matches(other))
            "$root/operations/$other"
        }
        for (dirs in journals.chunked(32)) {
            for (dir in host.unresolved(dirs)) {
                if (interrupted && dir == journal) continue
                require(json("$dir/intent.json").getValue("scope").jsonObject["expectedRevision"] != scope["expectedRevision"])
            }
        }
        // Verification may have taken minutes. Never start a transaction on a stale handoff.
        recheckWriter(rev)
        if (interrupted) require(json("$journal/intent.json") == intent)
        else publish("$journal/intent.json", intent)
        if (rev == expected) advance(expected)
        require(host.stat(published) == null)
        recheckWriter(expected + 1)
        host.publish(staged, published)
        require(record(published, h, g, chain.head) == rec && host.stat("$published/content")?.size == rec.long("length"))
        publish("$journal/receipt.json", proof)
        advance(expected + 1)
        return proof
    }
    private fun key(args:JsonObject) = BookGeneration(binding.libraryId,args.text("sha256"),args.text("generationId")).also {
        check(chain(it.bookHash).active==it.generationId)
    }

    private fun installRecords(op: String, rev: Long, body: ByteArray, onCommit: () -> Unit) {
        require(body.size in 1..CATALOG_LIMIT)
        val folder = directory("$root/catalog")
        val pending = "$folder/.pending-$op"
        val ready = "$folder/.ready-$op"
        val length = body.size.toLong()
        val evidence = buildJsonObject { put("length", length); put("sha256", body.sha()) }
        check(host.stat(pending) == null && host.stat(ready) == null)
        host.put(pending, body.inputStream())
        check(transfer(pending, null) == evidence)
        recheckWriter(rev)
        host.rename(pending, ready)
        recheckWriter(rev)
        onCommit()
        val temporary = host.stat(ready)
        if (temporary == null) {
            check(catalogSlots.any { slot ->
                val path = "$folder/$slot"
                host.stat(path)?.size == length && transfer(path,null) == evidence
            })
            return
        }
        require(temporary.regular && temporary.size == length && transfer(ready,null) == evidence)
        // A transport failure while inspecting either existing slot aborts publication.
        // Only a fully read, malformed cache may be treated as disposable.
        fun slotRevision(slot:String):Long {
            val path = "$folder/$slot"
            val entry = host.stat(path) ?: return -1
            require(entry.regular && entry.size in 0L..CATALOG_LIMIT.toLong())
            val bytes = host.get(path).use { it.bounded(CATALOG_LIMIT) }
            check(bytes.size.toLong() == entry.size)
            val data = try {
                CatalogCodec.readRecords(bytes, binding.libraryId)
            } catch (_: IllegalArgumentException) { return -1 }
              catch (_: NoSuchElementException) { return -1 }
            check(data.revision <= rev)
            return data.revision
        }
        val slot = if (host.atomicReplace) "current" else {
            val a = slotRevision("current")
            val b = slotRevision("alternate")
            if (a < 0 || a < b) "current" else "alternate"
        }
        val path = "$folder/$slot"
        val existing = host.stat(path)
        check(existing == null || existing.regular)
        check(revision() == rev)
        recheckWriter(rev)
        if (existing != null && !host.atomicReplace) host.remove(path,false)
        check(revision() == rev)
        recheckWriter(rev)
        host.rename(ready,path)
        check(transfer(path,null) == evidence)
    }

    override fun exchange(command: Command, args: JsonObject, operation: String?,
                          input: InputStream?, output: OutputStream?): JsonObject {
        val allowed = when (command) {
            Command.STAT, Command.LIST, Command.SCAN -> "kind" !in args
            Command.STAGE, Command.READ, Command.HASH ->
                args["kind"]?.jsonPrimitive?.content in setOf("record", "content", "cover") ||
                    command == Command.HASH && args["kind"] == JsonPrimitive("membership")
            Command.COMMIT, Command.STATUS -> "kind" !in args &&
                args["scope"]?.jsonObject?.get("action") == JsonPrimitive("publish")
            else -> false
        }
        if (!allowed) throw SetupFailure("This operation is unavailable over personal SFTP.")
        checkStore()
        if (command.writes) host.requireHelperAbsent()
        val rev = revision()
        if (command == Command.STAT) return buildJsonObject {
            put("libraryId", binding.libraryId)
            put("revision", rev)
        }
        val finalize = command == Command.COMMIT && "scope" in args && args["finalizeOnly"] == JsonPrimitive(true)
        check(rev % 2 == 0L || command == Command.STATUS || finalize)
        if (command == Command.HASH && args["kind"] == JsonPrimitive("membership"))
            return membership(key(args),rev)
        if (command == Command.COMMIT) return publication(requireNotNull(operation), args, false, rev)
        val result = when (command) {
            Command.STATUS -> publication(requireNotNull(operation), args, true, rev)
            Command.LIST, Command.SCAN -> inventory(args, rev)
            Command.STAGE -> stage(requireNotNull(operation), args, requireNotNull(input))
            Command.READ, Command.HASH -> {
                val path = if ("stageId" in args) {
                    require(command == Command.HASH)
                    val stage = args.text("stageId")
                    require(uuidName.matches(stage))
                    "$root/staging/$stage"
                } else {
                    val h = args.text("sha256")
                    val g = args.text("generationId")
                    require(uuidName.matches(g) && chain(h).active == g)
                    require(args.text("kind") in setOf("record", "cover", "content"))
                    "$root/objects/$h.$g"
                }
                transfer("$path/" + part(args), output).also {
                    if (command == Command.READ && args.text("kind") == "content" && it["sha256"] != args["sha256"])
                        throw IntegrityFailure("Digest mismatch")
                }
            }
            else -> throw SetupFailure("This operation is unavailable over personal SFTP.")
        }
        check(revision() == rev)
        return result
    }
}
