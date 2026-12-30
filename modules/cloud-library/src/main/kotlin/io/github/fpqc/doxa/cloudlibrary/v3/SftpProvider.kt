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
    host: Host, state: ConnectionState, private val owner: OwnerIdentity? = null,
    private val fallback: OwnerFallback? = null
) : BoundProvider(host, state, false), StreamingInventory {
    init {
        require(owner == null || owner.binding == binding && state.mode == Mode.SFTP)
        require(fallback == null || host is FallbackHost && fallback.plan.owner == owner)
    }

    internal val personal get() = owner != null

    private fun recheckWriter(expectedRevision: Long) {
        if (owner == null) return
        checkStore()
        host.requireHelperAbsent()
        check(revision() == expectedRevision)
    }

    private fun checkStore() {
        if (fallback != null) fallback.checkStore(host)
        else if (owner != null) owner.checkStore(host)
        else check(host.inspect(root) == binding.libraryId)
    }

    internal fun checkLive(book: BookGeneration): String {
        require(owner != null && binding.libraryId == book.libraryId)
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
        if (host.storeHeader(root, profiles = personal) != null)
            throw SetupFailure("This folder already contains a library. Open it or choose an empty folder.")
        for (file in listOf("lock", "revision")) {
            require(host.stat("$root/$file") == null)
            host.put("$root/$file", byteArrayOf().inputStream())
        }
        for (name in requiredDirs) host.mkdir("$root/$name")
        if (owner != null) {
            host.mkdir("$root/profiles")
            host.mkdir(owner.directory)
            host.mkdir("${owner.directory}/books")
            host.requireHelperAbsent()
        }
        publish("$root/library.json", buildJsonObject {
            put("schema", if (owner == null) 3 else 4)
            put("encoding", 1)
            put("layout", "bundle1")
            put("libraryId", binding.libraryId)
            put("createdAtMillis", System.currentTimeMillis())
            if (owner != null) {
                put("ownerProfileId", owner.profileId)
                put("access", "personal")
            }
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
        "content", "cover", "segment", "manifest" -> kind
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
            "segment" -> 4194304L
            "manifest" -> 16777216L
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

    // Deletion leaves empty folders. Only actual late files need a leftover diagnostic.
    private fun hasRetiredFiles(path: String, depth: Int = 0): Boolean {
        require(depth < 6)
        return children(path).any { name ->
            require(name.matches(Regex("[a-z0-9.-]{1,128}")) && name != "." && name != "..")
            val child = "$path/$name"
            val entry = requireNotNull(host.stat(child))
            entry.regular || hasRetiredFiles(child, depth + 1)
        }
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

    // A directory mtime only orders candidates. Use the last valid projection
    // and require proof for every revision transition before accepting a patch.
    @Synchronized
    internal fun repair(base:Inventory, rev:Long, checkpoint:()->Unit):Inventory? {
        if (closed || !base.projected || base.library!=binding.libraryId ||
            base.revision<0 || base.revision%2!=0L || rev-base.revision !in 2..16 ||
            base.problems.isNotEmpty() || base.recoverable.isNotEmpty()) return null
        val folder="$root/operations"
        host.checkDirectory(folder)
        val names=host.recent(folder)
        val missing=(base.revision until rev step 2).toMutableSet()
        val changes=sortedMapOf<Long,Pair<JsonObject,JsonObject>>()
        for (op in names.take(32)) {
            checkpoint()
            require(uuidName.matches(op))
            val dir="$folder/$op"
            host.checkDirectory(dir)
            if(host.stat("$dir/intent.json")==null) continue
            val intent=json("$dir/intent.json")
            require(intent.size==3 && intent.text("libraryId")==binding.libraryId && intent.text("operationId")==op)
            val scope=intent.getValue("scope").jsonObject
            val before=scope.long("expectedRevision")
            if(before<base.revision) continue
            val proof=json("$dir/receipt.json")
            require(proof.text("operationId")==op && (proof.text("state")=="complete" ||
                (scope.text("action")=="delete" && proof.text("state")=="tombstoned")))
            require(missing.remove(before))
            changes[before]=scope to proof
            if(missing.isEmpty()) break
        }
        if(missing.isNotEmpty()) return null

        val books=base.books.toMutableMap()
        val retired=base.retired.toMutableSet()
        val views=base.views.toMutableMap()
        val empty=base.withoutSidecars.toMutableSet()
        val groups=generations()
        val journals=mutableMapOf<BookGeneration,Journal>()
        for ((scope,proof) in changes.values) {
            checkpoint()
            val k=BookGeneration(binding.libraryId,scope.text("sha256"),scope.text("generationId"))
            val h=k.bookHash
            val g=k.generationId
            val op=proof.text("operationId")
            val life=chain(h,groups[h].orEmpty())
            val dir="$root/objects/$h.$g"
            if (scope.text("action")=="delete") {
                val old=books.getValue(h)
                require(old.scope==k && life.active==null && g in life.removed)
                require(proof["scopeDigest"]==scope["manifestDigest"] && hashName.matches(proof.text("scopeDigest")))
                val digest=life.head.jsonPrimitive.content
                val tomb=json("$root/lifecycle/$h/$digest.json")
                require(tomb.canonical().sha()==digest && tomb.text("generationId")==g &&
                    tomb.text("operationId")==op && tomb.text("recordDigest")==old.digest &&
                    tomb["predecessorTombstoneDigest"]==old.data["predecessorTombstoneDigest"])
                require(!hasRetiredFiles(dir) && !hasRetiredFiles(streamRoot(k)))
                books.remove(h)
                views.remove(h)
                empty.remove(h)
                retired.add(h)
                continue
            }
            require(life.active==g && proof.text("scopeDigest")==scope.canonical().sha())
            val live=EntryRecord(k,record(dir,h,g,life.head))
            val content=requireNotNull(host.stat("$dir/content"))
            require(content.regular && content.size==live.length)
            when(scope.text("action")) {
                "publish" -> {
                    require(h !in books && scope==live.publication(scope.long("expectedRevision")).getValue("scope"))
                    require(proof==publicationProof(op,scope))
                    books[h]=live
                    empty.add(h)
                }
                "append" -> {
                    require(books[h]==live)
                    val journal=journals.getOrPut(k) { pull(k) }
                    require(proof["segmentDigest"]==scope["segmentDigest"] && journal.segments.any {
                        it["deviceId"]==scope["deviceId"] && it.canonical().sha()==scope.text("segmentDigest")
                    })
                    val projected=journal.history().project(live.metadata)
                    require(projected.pending.isEmpty() && projected.quarantined.isEmpty())
                    views[h]=CatalogView(projected.metadata,projected.hidden==true)
                    empty.remove(h)
                }
                else -> return null
            }
        }
        checkpoint()
        check(cleanRevision()==rev)
        return base.copy(books=books,retired=retired,views=views,withoutSidecars=empty,
            revision=rev,checked=System.currentTimeMillis())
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
        if (owner != null) for (name in sidecars) {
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
        check(personal)
        if (fallback != null || !state.sftpWarningAccepted || snapshot.library != binding.libraryId ||
            snapshot.problems.isNotEmpty() || snapshot.recoverable.isNotEmpty())
            return Publication.LOCAL_ONLY
        var committing = false
        return try {
            val bytes = CatalogCodec.encodeRecords(snapshot)
            val op = UUID.randomUUID().toString()
            val rev = snapshot.revision
            val args = buildJsonObject {
                put("length", bytes.size); put("sha256", bytes.sha()); put("expectedRevision", rev)
            }
            withConnection {
                recheckWriter(rev)
                catalog(Command.STAGE, args, op, rev, bytes.inputStream(), null)
                recheckWriter(rev)
                committing = true
                catalog(Command.COMMIT, args, op, rev, null, null)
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
        check(personal)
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
            if (personal) for (generation in chain.removed) {
                val file = "$hash.$generation.json"
                if (file in sidecars) add("sidecars/$file", buildJsonObject {
                    put("kind", "leftover"); put("sha256", hash); put("generationId", generation)
                })
            }
            if (hash in sidecars) for (generation in chain.removed) {
                require(uuidName.matches(generation))
                if (hasRetiredFiles("$root/sidecars/$hash/$generation"))
                    add("sidecars/$hash/$generation",buildJsonObject {
                        put("kind","leftover"); put("sha256",hash); put("generationId",generation)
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
                        if (personal) put("hasMetadata", "$hash.$g.json" in sidecars)
                        else put("sidecars", hash in sidecars)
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

    private fun position(args: JsonObject, output: OutputStream?, write: Boolean): JsonObject {
        val value = if (write) args.getValue("position").jsonObject else args
        val h = value.text(if (write) "bookHash" else "sha256")
        val g = value.text("generationId")
        val device = value.text("deviceId")
        require(uuidName.matches(g) && g[14] == '7' && uuidName.matches(device) && device[14] == '4')
        val live = chain(h)
        require(live.active == g)
        val rec = try {
            record("$root/objects/$h.$g",h,g,live.head)
        } catch (e:Exception) {
            if (write || e is java.util.concurrent.CancellationException) throw e
            require(membership(BookGeneration(binding.libraryId,h,g),revision()).text("state")=="complete")
            null
        }
        fun validate(v: JsonObject): Long {
            require(v.canonical().size <= 16384 && v.long("schema") == 3L)
            require(v.text("libraryId") == binding.libraryId && v.text("bookHash") == h &&
                v.text("generationId") == g && v.text("deviceId") == device && (rec==null || v["format"] == rec["format"]) && v.text("format").isNotBlank())
            require(v.long("updatedAtMillis") >= 0 && v.getValue("locator").jsonObject.isNotEmpty())
            if ("page" in v) require(v.long("page") >= 0)
            if ("fraction" in v) require(v.text("fraction").matches(Regex("0|1|0[.][0-9]+")))
            require(v.keys.all { it in setOf("schema","libraryId","bookHash","generationId","deviceId",
                "sequence","updatedAtMillis","locator","format","page","fraction") })
            return v.long("sequence").also { require(it > 0) }
        }
        val seq = if (write) validate(value) else 0L
        var dir = "$root/sidecars"
        for (component in listOf(h, g, device)) {
            dir += "/$component"
            if (write) directory(dir) else host.checkDirectory(dir)
        }
        val path = "$dir/position.json"
        val old = host.stat(path)?.let { json(path) }
        val previous = old?.let(::validate) ?: 0L
        if (!write) {
            val bytes = requireNotNull(old).canonical()
            output?.write(bytes)
            return buildJsonObject { put("length", bytes.size); put("sha256", bytes.sha()) }
        }
        val bytes = value.canonical()
        if (value != old) {
            require(previous == args.long("previousSequence") && seq > previous)
            if (old != null && !host.atomicReplace) throw SetupFailure("Atomic position replacement is unavailable")
            val tmp = "$dir/.pending-" + UUID.randomUUID()
            require(host.stat(tmp) == null)
            host.put(tmp, bytes.inputStream())
            require(json(tmp) == value && chain(h).active == g)
            require(host.stat(path)?.let { json(path) } == old)
            host.rename(tmp, path)
            require(json(path) == value && chain(h).active == g)
        }
        return buildJsonObject { put("sequence", seq); put("sha256", bytes.sha()) }
    }
    private fun advance(expected: Long) {
        if (personal) recheckWriter(expected) else check(revision() == expected)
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
        require(personal && fallback == null && uuidName.matches(op) && args.keys == setOf("scope"))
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
        val interrupted = resume && personal && begun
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

    private fun deviceId(name:String) = name.also { require(uuidName.matches(it) && it[14]=='4') }

    private fun streamRoot(k:BookGeneration) = "$root/sidecars/"+k.bookHash+"/"+k.generationId

    private fun segmentPath(base:String,info:JsonObject):String {
        val n=info.long("ordinal")
        val name=info.text("name")
        require(name.matches(Regex("[0-9]+(-[0-9]+)?-[a-f0-9]{64}[.]json")))
        return if(info.text("kind")=="sealed") "$base/sealed/$name" else "$base/tails/$n/$name"
    }

    private fun names(k:BookGeneration,dev:String):List<Triple<Long,Long,String>> {
        val base=streamRoot(k)+"/"+deviceId(dev)
        val ordered=mutableListOf<Triple<Long,Long,String>>()
        for (dir in children("$base/tails")) {
            val n=dir.toLong()
            require(n>=0 && dir==n.toString())
            for(name in children("$base/tails/$dir")) {
                require(name.matches(Regex("[0-9]+-[0-9]+-[a-f0-9]{64}[.]json")))
                ordered.add(Triple(n,name.substringBefore('-').toLong(),"$base/tails/$dir/$name"))
            }
        }
        for(name in children("$base/sealed")) {
            require(name.matches(Regex("[0-9]+-[a-f0-9]{64}[.]json")))
            ordered.add(Triple(name.substringBefore('-').toLong(),Long.MAX_VALUE,"$base/sealed/$name"))
        }
        return ordered.sortedWith(compareBy({it.first},{it.second}))
    }

    private fun stream(k:BookGeneration,dev:String):StreamState {
        val base=streamRoot(k)+"/"+deviceId(dev)
        val state=StreamState(k,dev)
        for((_,_,path) in names(k,dev)) {
            val env=segment(path)
            require(segmentPath(base,state.accept(env))==path)
        }
        return state
    }

    private fun segment(path:String):JsonObject {
        host.checkDirectory(path.substringBeforeLast('/'))
        require(host.stat(path)?.regular==true)
        return decode(host.get(path).use { it.bounded(SEGMENT_LIMIT) })
    }

    private val listedPaths = mutableMapOf<String,String>()
    @Synchronized internal fun listSegments(k:BookGeneration):List<JsonObject> {
        require(k==key(k.address()))
        listedPaths.clear()
        val base=streamRoot(k)
        val devices=children(base).sorted()
        require(devices.size<=4096)
        return buildList {
            for(dev in devices) for((ordinal,first,path) in names(k,dev)) {
                val name=path.substringAfterLast('/')
                val digest=name.substringAfterLast('-').removeSuffix(".json")
                check(size<100000 && listedPaths.put(digest,path)==null)
                add(buildJsonObject {
                    put("deviceId",dev);put("ordinal",ordinal);put("name",name);put("sha256",digest)
                    put("kind",if(first==Long.MAX_VALUE) "sealed" else "batch")
                })
            }
        }
    }

    private fun eventPage(args:JsonObject,rev:Long):JsonObject {
        val k=key(args)
        val base=streamRoot(k)
        val filter=args["deviceId"]?.let { deviceId(args.text("deviceId")) }
        val after=if("afterSequence" in args) args.long("afterSequence") else 0
        val start=if("cursor" in args) args.text("cursor").toInt().also { require(args.long("revision")==rev) } else 0
        val devices=children(base).sorted()
        require(devices.size<=4096)
        val rows=mutableListOf<JsonObject>()
        for(dev in devices) {
            deviceId(dev)
            if(filter!=null && filter!=dev) continue
            host.checkDirectory("$base/$dev")
            if(args["positions"]==JsonPrimitive(true)) {
                val file="$base/$dev/position.json"
                if(host.stat(file)==null) continue
                val value=json(file)
                val bytes=value.canonical()
                rows.add(buildJsonObject {
                    put("deviceId",dev);put("kind","position");put("lastSequence",value.long("sequence"))
                    put("sha256",bytes.sha());put("length",bytes.size)
                })
            } else rows.addAll(stream(k,dev).descriptors)
        }
        val list=rows.filter { it.long("lastSequence")>after }
        require(start in 0..list.size)
        val page=list.drop(start).take(128)
        val more=start+page.size<list.size
        return buildJsonObject {
            put("entries",JsonArray(page));put("revision",rev);put("final",!more)
            put("cursor",if(more) JsonPrimitive((start+page.size).toString()) else JsonNull)
        }
    }

    private fun appendEvents(op:String,s:JsonObject,rev:Long):JsonObject {
        val k=key(s)
        val dev=deviceId(s.text("deviceId"))
        val current=stream(k,dev)
        val journal="$root/operations/$op"
        host.checkDirectory(journal)
        val hash=s.text("segmentDigest")
        val proof=buildJsonObject {
            put("state","complete"); put("operationId",op);put("scopeDigest",s.canonical().sha());put("segmentDigest",hash)
        }
        if(current.descriptors.any { it.text("sha256")==hash }) return proof
        require(s.long("expectedRevision")==rev && json("$journal/segment.verified").text("sha256")==hash)
        val stage="$root/staging/$op/segment"
        val info=current.accept(segment(stage))
        check(info.text("sha256")==hash)
        val book=directory("$root/sidecars/"+k.bookHash)
        val base=directory(directory(book+"/"+k.generationId)+"/$dev")
        if(info.text("kind")=="sealed") directory("$base/sealed")
        else directory(directory("$base/tails")+"/"+info.long("ordinal"))
        val target=segmentPath(base,info)
        require(host.stat(target)==null)
        publish("$journal/intent.json",buildJsonObject {
            put("libraryId",binding.libraryId);put("operationId",op);put("scope",s)
        })
        advance(rev)
        require(key(s)==k && host.stat(target)==null)
        host.publish(stage,target)
        check(segment(target).canonical().sha()==hash && key(s)==k)
        publish("$journal/receipt.json",proof)
        advance(rev+1)
        return proof
    }

    private fun readSegment(args:JsonObject,output:OutputStream?):JsonObject {
        val k=key(args)
        val dev=deviceId(args.text("deviceId"))
        val hash=args.text("segmentDigest")
        listedPaths[hash]?.let { path ->
            require(path.startsWith(streamRoot(k)+"/$dev/"))
            return transfer(path,output).also { check(it.text("sha256")==hash) }
        }
        val info=stream(k,dev).descriptors.single { it["sha256"]==args["segmentDigest"] }
        return transfer(segmentPath(streamRoot(k)+"/$dev",info),output).also { check(it["sha256"]==info["sha256"]) }
    }
    private fun retirementIntent(op:String,s:JsonObject,digest:String)=buildJsonObject {
            put("operationId",op);put("libraryId",binding.libraryId)
            putJsonObject("scope") {
                for(f in listOf("action","expectedRevision","sha256","generationId")) put(f,s.getValue(f))
                put("manifestDigest",digest)
            }
    }
    /** An explicit handoff may finish a visible tombstone, never unlink another handler's files. */
    private fun reconcileRetirement(op:String,s:JsonObject,rev:Long,finalize:Boolean):JsonObject {
        val expected=s.long("expectedRevision")
        require(expected>=0 && expected%2==0L && expected<rev && s.text("operationId")==op &&
            s.text("libraryId")==binding.libraryId && s.text("rootId")==root.encodeToByteArray().sha())
        val k=BookGeneration(binding.libraryId,s.text("sha256"),s.text("generationId"))
        val digest=s.canonical().sha()
        val dir="$root/operations/$op"
        host.checkDirectory(dir)
        require(json("$dir/intent.json")==retirementIntent(op,s,digest))
        val recorded=host.stat("$dir/receipt.json")!=null
        if(rev>expected+1) {
            require(recorded)
            return json("$dir/receipt.json").also {
                require(it.text("operationId")==op && it.text("scopeDigest")==digest)
            }
        }
        val life=chain(k.bookHash)
        val tomb=s.getValue("tombstone").jsonObject
        val fence=tomb.canonical().sha()
        require(life.head==JsonPrimitive(fence) && k.generationId in life.removed && life.active==null &&
            json("$root/lifecycle/${k.bookHash}/$fence.json")==tomb)
        if(!finalize) return buildJsonObject { put("state","published");put("scopeDigest",digest) }
        for(other in children("$root/operations")) {
            if(other==op) continue
            require(uuidName.matches(other))
            val journal="$root/operations/$other"
            host.checkDirectory(journal)
            if(host.stat("$journal/intent.json")!=null && host.stat("$journal/receipt.json")==null)
                require(json("$journal/intent.json").getValue("scope").jsonObject["expectedRevision"]!=s["expectedRevision"])
        }
        val retain=s["retained"]==buildJsonArray { add("generation") }
        val result=if(recorded) json("$dir/receipt.json").also {
            require(it.text("operationId")==op && it.text("scopeDigest")==digest)
        } else buildJsonObject {
            put("state",if(retain) "retained" else "removalPending")
            put("scopeDigest",digest); put("operationId",op)
        }
        require(revision()==rev && chain(k.bookHash)==life)
        if(!recorded) publish("$dir/receipt.json",result)
        advance(rev)
        return result
    }

    private fun deleteConfirmed(op:String,args:JsonObject,rev:Long):JsonObject {
        val s=args["scope"]?.jsonObject ?: run {
            val path="$root/staging/$op"
            host.checkDirectory(path)
            require(host.stat("$path/manifest")?.regular==true)
            decode(host.get("$path/manifest").use { it.bounded(16777216) }).also {
                require(it.canonical().sha()==args.text("manifestDigest"))
            }
        }
        val digest=s.canonical().sha()
        val retain=s["retained"]==buildJsonArray { add("generation") }
        require(args.text("confirmation")==digest && s.text("libraryId")==binding.libraryId &&
            s.text("rootId")==root.encodeToByteArray().sha() && s.text("operationId")==op &&
            s.text("action")=="delete" && s.long("expectedRevision")==rev && (retain || s.getValue("retained").jsonArray.isEmpty()))
        val k=key(s)
        val h=k.bookHash
        val g=k.generationId
        val tomb=s.getValue("tombstone").jsonObject
        require(tomb.keys==setOf("operationId","libraryId","sha256","generationId","recordDigest","deviceId",
            "eventId","acceptedAtMillis","predecessorTombstoneDigest"))
        for(field in listOf("operationId","libraryId","sha256","generationId","recordDigest"))
            require(tomb[field]==s[field])
        deviceId(tomb.text("deviceId"))
        require(uuidName.matches(tomb.text("eventId")) && tomb.long("acceptedAtMillis")>=0)
        require(chain(h).head==tomb["predecessorTombstoneDigest"])
        val paths=linkedMapOf<String,String>()
        fun collect(path:String,relative:String) {
            require(relative.count { it=='/' }<=4)
            for(name in children(path)) {
                require(name.matches(Regex("[a-z0-9.-]{1,128}")) && name!="." && name!="..")
                val child="$path/$name"
                if(host.stat(child)?.directory==true) collect(child,"$relative/$name")
                else {
                    val key="$relative/$name"
                    val parts=key.split('/')
                    if(parts.first()=="objects") require(parts.size==2 && name in setOf("content","cover","record.json"))
                    else {
                        deviceId(parts[1])
                        require(parts.drop(2).joinToString("/").matches(Regex(
                            "position[.]json|sealed/[0-9]+-[a-f0-9]{64}[.]json|tails/[0-9]+/[0-9]+-[0-9]+-[a-f0-9]{64}[.]json")))
                    }
                    require(paths.size<65536)
                    paths[key]=child
                }
            }
        }
        val approved=s.getValue("files").jsonObject
        if (retain) {
            require(approved.isEmpty() && s.getValue("localEffects").jsonArray.isEmpty())
            val evidence=membership(k,rev)
            require(evidence.text("state")=="missingReceipt" && evidence["recordDigest"]==s["recordDigest"])
        } else {
            collect("$root/objects/$h.$g","objects")
            collect(streamRoot(k),"sidecars")
            require(paths.keys==approved.keys && approved.getValue("objects/content").jsonObject.text("sha256")==h &&
                approved.getValue("objects/record.json").jsonObject["sha256"]==s["recordDigest"])
            paths.forEach { (name,path)->require(transfer(path,null)==approved[name]) }
        }
        val dir=directory("$root/lifecycle/$h")
        val journal=directory("$root/operations/$op")
        publish("$journal/intent.json",retirementIntent(op,s,digest))
        check(key(s)==k)
        advance(rev)
        val fence=tomb.canonical().sha()
        publish("$dir/$fence.json",tomb)
        require(chain(h).head==JsonPrimitive(fence))
        val outcome=if(retain) "retained" else try {
            for((name,path) in paths) {
                require(revision()==rev+1 && chain(h).head==JsonPrimitive(fence) && transfer(path,null)==approved[name])
                host.remove(path,false)
            }
            "complete"
        } catch(_:Exception) { "removalPending" }
        val proof=buildJsonObject { put("operationId",op);put("state",outcome);put("scopeDigest",digest) }
        publish("$journal/receipt.json",proof)
        advance(rev+1)
        return proof
    }

    private fun catalog(command: Command, args: JsonObject, op: String?, rev: Long,
                        input: InputStream?, output: OutputStream?): JsonObject {
        val folder = "$root/catalog"
        if (command == Command.READ) {
            val slot = args.text("slot")
            require(slot in catalogSlots && args.long("expectedRevision") == rev)
            host.checkDirectory(folder)
            val path = "$folder/$slot"
            val entry = host.stat(path) ?: throw SetupFailure("Missing catalog")
            require(entry.regular && entry.size in 1L..CATALOG_LIMIT.toLong())
            return transfer(path, output)
        }
        require(command == Command.STAGE || command == Command.COMMIT)
        require(op != null && uuidName.matches(op))
        val length = args.long("length")
        val digest = args.text("sha256")
        require(length in 1L..CATALOG_LIMIT.toLong() && hashName.matches(digest))
        directory(folder)
        val pending = "$folder/.pending-$op"
        val ready = "$folder/.ready-$op"
        val evidence = buildJsonObject { put("length",length); put("sha256",digest) }
        if (command == Command.STAGE) {
            check(host.stat(pending) == null && host.stat(ready) == null)
            val body = requireNotNull(input).bounded(length.toInt())
            require(body.size.toLong() == length && body.sha() == digest)
            host.put(pending, body.inputStream())
            check(transfer(pending,null) == evidence)
            recheckWriter(rev)
            host.rename(pending,ready)
            return evidence
        }
        require(rev == args.long("expectedRevision"))
        val reply = JsonObject(evidence + ("revision" to JsonPrimitive(rev)))
        val temporary = host.stat(ready)
        if (temporary == null) {
            check(catalogSlots.any { slot ->
                val path = "$folder/$slot"
                host.stat(path)?.size == length && transfer(path,null) == evidence
            })
            return reply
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
                if (personal) CatalogCodec.readRecords(bytes,binding.libraryId)
                else CatalogCodec.read(bytes,binding.libraryId)
            }
                catch (_: IllegalArgumentException) { return -1 }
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
        return reply
    }

    override fun exchange(command: Command, args: JsonObject, operation: String?,
                          input: InputStream?, output: OutputStream?): JsonObject {
        if (owner != null) {
            // Keep mixed v3 event, position, deletion and catalog codecs out of a v4 store.
            val allowed = when (command) {
                Command.STAT, Command.LIST, Command.SCAN -> true
                Command.STAGE, Command.READ, Command.HASH ->
                    args["kind"]?.jsonPrimitive?.content in setOf("record", "content", "cover", "membership")
                Command.COMMIT, Command.STATUS -> "kind" !in args && args["scope"]?.jsonObject?.get("action") == JsonPrimitive("publish")
                else -> false
            }
            if (!allowed || args["kind"] == JsonPrimitive("catalog")) throw SetupFailure("This operation needs a profile-aware Cloud Library client.")
            checkStore()
        }
        if (command.writes) host.requireHelperAbsent()
        val rev = revision()
        if (command == Command.STAT) return buildJsonObject {
            put("libraryId", binding.libraryId)
            put("revision", rev)
        }
        val finalize = command == Command.COMMIT && "scope" in args && args["finalizeOnly"] == JsonPrimitive(true)
        check(rev % 2 == 0L || command == Command.STATUS || finalize)
        if (owner == null) checkStore()
        if(args["kind"]==JsonPrimitive("catalog")) {
            val result=catalog(command,args,operation,rev,input,output)
            check(revision()==rev)
            return result
        }
        if (command == Command.HASH && args["kind"] == JsonPrimitive("membership"))
            return membership(key(args),rev)
        if(command==Command.APPEND) return appendEvents(requireNotNull(operation),args.getValue("scope").jsonObject,rev)
        if(command==Command.DELETE) return deleteConfirmed(requireNotNull(operation),args,rev)
        if(command==Command.STATUS || command==Command.COMMIT && args["finalizeOnly"]==JsonPrimitive(true)) {
            val scope=args["scope"]?.jsonObject
            if(scope?.get("action")==JsonPrimitive("delete"))
                return reconcileRetirement(requireNotNull(operation),scope,rev,command==Command.COMMIT)
        }
        if(command==Command.COMMIT && "scope" in args)
            return publication(requireNotNull(operation), args, false, rev)
        val result = if (command in setOf(Command.READ, Command.HASH) && args["kind"] == JsonPrimitive("position"))
            position(args, output, false)
        else if (command in setOf(Command.READ,Command.HASH) && args["kind"]==JsonPrimitive("segment") && "stageId" !in args)
            readSegment(args,output)
        else when (command) {
            Command.COMMIT -> position(args, null, true)
            Command.STATUS -> publication(requireNotNull(operation), args, true, rev)
            Command.LIST, Command.SCAN -> inventory(args, rev)
            Command.EVENT_LIST -> eventPage(args,rev)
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
            else -> throw SetupFailure("This operation needs the v3 client projection and publication checks.")
        }
        check(revision() == rev)
        return result
    }
}
