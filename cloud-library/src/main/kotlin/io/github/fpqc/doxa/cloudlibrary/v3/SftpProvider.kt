package io.github.fpqc.doxa.cloudlibrary.v3

import kotlinx.serialization.json.*
import java.io.*
import java.security.MessageDigest
import java.util.UUID

/** No exec channel, including on errors. One writing device is a precondition of this transport. */
internal class SftpProvider(host: Host, state: ConnectionState) : BoundProvider(host, state, false) {
    private val root = binding.root
    private fun revision() = requireNotNull(host.stat("$root/revision")).also { require(it.regular) }.size

    override fun initialize() {
        check(state.sftpWarningAccepted && host.inspect(root) == null)
        for (file in listOf("lock", "revision")) {
            require(host.stat("$root/$file") == null)
            host.put("$root/$file", byteArrayOf().inputStream())
        }
        for (name in listOf("objects", "operations", "lifecycle", "sidecars", "staging")) host.mkdir("$root/$name")
        publish("$root/library.json", buildJsonObject {
            put("schema", 3)
            put("encoding", 1)
            put("libraryId", binding.libraryId)
            put("createdAtMillis", System.currentTimeMillis())
        })
        require(host.inspect(root) == binding.libraryId)
    }

    private fun publish(path: String, value: JsonObject) {
        val bytes = value.canonical()
        val tmp = path.substringBeforeLast('/') + "/.pending-" + UUID.randomUUID()
        require(host.stat(tmp) == null)
        host.put(tmp, bytes.inputStream())
        require(host.get(tmp).use { it.bounded(bytes.size) }.contentEquals(bytes))
        require(host.stat(path) == null)
        host.rename(tmp, path)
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

    private class Chain(val removed: Set<String>, val head: JsonElement, val active: String?)

    private fun chain(hash: String): Chain {
        require(hashName.matches(hash))
        val life = "$root/lifecycle/$hash"
        val links = mutableMapOf<JsonElement, Pair<String, String>>()
        for (name in children(life)) {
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
        val live = children("$root/objects/$hash").filterNot(removed::contains)
        if (live.size > 1) throw SetupFailure("Library conflict")
        return Chain(removed, head, live.singleOrNull())
    }

    private fun record(path: String, hash: String, gen: String, head: JsonElement): JsonObject {
        host.checkDirectory(path)
        val r = json("$path/record.json")
        require(r.long("schema") == 3L && r.text("libraryId") == binding.libraryId &&
            r.text("generationId") == gen && r.text("sha256") == hash &&
            r["predecessorTombstoneDigest"] == head && r.long("length") >= 0)
        require(r.text("format").isNotEmpty() && r.text("originalFilename").isNotEmpty())
        require(r.long("importedAtMillis") >= 0 && (r["metadata"] is JsonObject || r.text("extractionStatus").isNotEmpty()))
        val source = r.getValue("provenance").jsonObject
        require(source.text("kind").isNotEmpty() && source.text("id").isNotEmpty())
        return r
    }

    private fun inventory(args: JsonObject, rev: Long): JsonObject {
        val cursor = if ("cursor" in args) args.text("cursor").also { require(args.long("revision") == rev) } else ""
        val page = java.util.TreeMap<String, JsonObject>()
        fun add(key: String, row: JsonObject) {
            if (key > cursor) page[key] = row
            if (page.size > 129) page.pollLastEntry()
        }
        val hashes = (children("$root/objects") + children("$root/lifecycle")).distinct()
        for (hash in hashes) {
            val chain = chain(hash)
            for (name in children("$root/lifecycle/$hash")) {
                if (name.startsWith(".pending-")) continue
                add("lifecycle/$hash/$name", buildJsonObject {
                    put("kind", "lifecycle"); put("sha256", hash); put("digest", name.removeSuffix(".json"))
                })
            }
            for (g in children("$root/objects/$hash")) {
                require(uuidName.matches(g))
                val path = "$root/objects/$hash/$g"
                host.checkDirectory(path)
                val kind = when {
                    g in chain.removed -> if (host.list(path).isEmpty()) continue else "leftover"
                    host.stat("$path/content") == null -> "missingContent"
                    host.stat("$path/record.json") == null -> "missingRecord"
                    else -> try {
                        record(path, hash, g, chain.head)
                        "object"
                    } catch (_: IllegalArgumentException) { "malformedRecord" }
                      catch (_: NoSuchElementException) { "malformedRecord" }
                }
                add("objects/$hash/$g", buildJsonObject {
                    put("kind", kind); put("sha256", hash); put("generationId", g)
                })
            }
        }
        for (stage in children("$root/staging")) {
            if (uuidName.matches(stage) && children("$root/staging/$stage").isEmpty()) continue
            add("staging/$stage", buildJsonObject {
                put("kind", "leftover"); put("entryDigest", stage.toByteArray().sha())
            })
        }
        val more = page.size > 128
        if (more) page.pollLastEntry()
        return buildJsonObject {
            put("entries", JsonArray(page.values.toList()))
            put("cursor", if (more) JsonPrimitive(page.lastKey()) else JsonNull)
            put("final", !more)
            put("revision", rev)
        }
    }

    private fun position(args: JsonObject, output: OutputStream?, write: Boolean): JsonObject {
        val value = if (write) args.getValue("position").jsonObject else args
        val h = value.text(if (write) "bookHash" else "sha256")
        val g = value.text("generationId")
        val device = value.text("deviceId")
        require(uuidName.matches(g) && g[14] == '7' && uuidName.matches(device) && device[14] == '4')
        val live = chain(h)
        require(live.active == g)
        val rec = record("$root/objects/$h/$g", h, g, live.head)
        fun validate(v: JsonObject): Long {
            require(v.canonical().size <= 16384 && v.long("schema") == 3L)
            require(v.text("libraryId") == binding.libraryId && v.text("bookHash") == h &&
                v.text("generationId") == g && v.text("deviceId") == device && v["format"] == rec["format"])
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
        check(revision() == expected)
        host.put("$root/revision", byteArrayOf(1).inputStream(), append = true)
        check(revision() == expected + 1)
    }

    private fun publication(op: String, args: JsonObject, status: Boolean, rev: Long): JsonObject {
        val scope = args.getValue("scope").jsonObject
        require(scope.text("action") == "publish" && "finalizeOnly" !in args)
        val h = scope.text("sha256")
        val g = scope.text("generationId")
        require(uuidName.matches(g) && g[14] == '7')
        val chain = chain(h)
        require(g !in chain.removed && chain.head == scope["predecessorTombstoneDigest"])
        val expected = scope.long("expectedRevision")
        require(expected >= 0 && expected % 2 == 0L)
        val journal = "$root/operations/$op"
        val staged = "$root/staging/$op"
        val published = "$root/objects/$h/$g"
        val intent = buildJsonObject {
            put("libraryId", binding.libraryId); put("operationId", op); put("scope", scope)
        }
        val proof = buildJsonObject {
            put("libraryId", binding.libraryId); put("operationId", op)
            for (key in listOf("sha256", "generationId", "recordDigest", "length", "predecessorTombstoneDigest"))
                put(key, scope.getValue(key))
            put("scopeDigest", scope.canonical().sha()); put("state", "complete")
        }
        fun outcome(value: String) = buildJsonObject { put("state", value) }
        if (host.stat(journal) == null && status) return outcome("absent")
        host.checkDirectory(journal)
        val begun = host.stat("$journal/intent.json") != null
        if (begun) require(json("$journal/intent.json") == intent)
        if (host.stat("$journal/receipt.json") != null) {
            require(begun && json("$journal/receipt.json") == proof && rev >= expected + 2 && chain.active == g)
            return proof
        }
        if (status) return outcome(when {
            begun && chain.active == g -> "published"
            begun -> "indeterminate"
            host.stat(staged) != null -> "staging"
            else -> "absent"
        })
        require(rev == expected && chain.active == null && !begun)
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
        for (other in children("$root/operations")) {
            require(uuidName.matches(other))
            val dir = "$root/operations/$other"
            host.checkDirectory(dir)
            if (host.stat("$dir/intent.json") != null && host.stat("$dir/receipt.json") == null)
                require(json("$dir/intent.json").getValue("scope").jsonObject["expectedRevision"] != scope["expectedRevision"])
        }
        directory("$root/objects/$h")
        publish("$journal/intent.json", intent)
        advance(expected)
        require(host.stat(published) == null)
        host.rename(staged, published)
        require(record(published, h, g, chain.head) == rec && host.stat("$published/content")?.size == rec.long("length"))
        publish("$journal/receipt.json", proof)
        advance(expected + 1)
        return proof
    }
    override fun exchange(command: Command, args: JsonObject, operation: String?,
                          input: InputStream?, output: OutputStream?): JsonObject {
        val rev = revision()
        if (command == Command.STAT) return buildJsonObject {
            put("libraryId", binding.libraryId)
            put("revision", rev)
        }
        check((rev % 2 == 0L || command == Command.STATUS) && host.inspect(root) == binding.libraryId)
        if (command == Command.COMMIT && "scope" in args)
            return publication(requireNotNull(operation), args, false, rev)
        val result = if (command in setOf(Command.READ, Command.HASH) && args["kind"] == JsonPrimitive("position"))
            position(args, output, false)
        else when (command) {
            Command.COMMIT -> position(args, null, true)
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
                    "$root/objects/$h/$g"
                }
                transfer("$path/" + part(args), output).also {
                    if (command == Command.READ && args.text("kind") == "content")
                        require(it["sha256"] == args["sha256"])
                }
            }
            else -> throw SetupFailure("This operation needs the v3 client projection and publication checks.")
        }
        check(revision() == rev)
        return result
    }
}
