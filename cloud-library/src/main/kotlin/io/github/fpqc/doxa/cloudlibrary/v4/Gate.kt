package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.bouncycastle.asn1.sec.SECNamedCurves
import java.io.*
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

private val rootIdentity = Regex("[0-9]+-[0-9]+")
internal val sshFingerprint = Regex("SHA256:[A-Za-z0-9+/]{42}[AEIMQUYcgkosw048]")
private const val P256 = "ecdsa-sha2-nistp256"

private fun commandPath(path: String): String {
    require(safePath(path).matches(Regex("[a-zA-Z0-9._/-]+")))
    return path
}

/** Only the server owner installs this line. No device-provided labels or options enter it. */
internal class GateGrant(
    val owner: OwnerIdentity,
    val rootId: String,
    val publicData: String,
    val grantId: String = UUID.randomUUID().toString()
) {
    val fingerprint: String

    init {
        require(uuidName.matches(grantId) && grantId[14] == '4' && grantId != owner.profileId)
        require(rootIdentity.matches(rootId))
        commandPath(owner.binding.root)
        require(publicData.length == 140)
        val blob = Base64.getDecoder().decode(publicData)
        require(blob.size == 104 && Base64.getEncoder().encodeToString(blob) == publicData)
        val stream = DataInputStream(blob.inputStream())
        fun field(length: Int): ByteArray {
            require(stream.readInt() == length)
            return ByteArray(length).also { stream.readFully(it) }
        }
        require(field(P256.length).contentEquals(P256.encodeToByteArray()))
        require(field(8).contentEquals("nistp256".encodeToByteArray()))
        val point = field(65)
        require(point[0] == 4.toByte() && stream.read() == -1)
        SECNamedCurves.getByName("secp256r1").curve.decodePoint(point)
        val digest = MessageDigest.getInstance("SHA-256").digest(blob)
        fingerprint = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
    }

    fun line(home: String): String {
        val gate = commandPath(home + "/.local/lib/doxa-remote/gate")
        val forced = "$gate --root ${owner.binding.root} --profile ${owner.profileId} --role owner " +
            "--grant $grantId --fingerprint $fingerprint"
        return "restrict,command=\"$forced\" $P256 $publicData doxa-device-$grantId"
            .also { require(it.length < 8192) }
    }

    fun verify(reply: JsonObject, active: Boolean) {
        require(reply.text("grantId") == grantId && reply.text("role") == "owner" &&
            reply.text("fingerprint") == fingerprint && reply["active"] == JsonPrimitive(active))
    }
}

internal data class GateStatus(
    val owner: OwnerIdentity, val rootId: String, val revision: Long, val gated: Boolean
) {
    companion object {
        fun parse(binding: Binding, result: JsonObject): GateStatus {
            require(result.long("schema") == 4L && result.text("libraryId") == binding.libraryId)
            val owner = OwnerIdentity(binding, result.text("profileId"))
            val access = result.text("access")
            require(access == "personal" || access == "gated")
            val root = result.text("rootId")
            require(rootIdentity.matches(root))
            val revision = result.long("revision")
            require(revision >= 0)
            return GateStatus(owner, root, revision, access == "gated")
        }
    }
}

internal data class RosterEntry(val owner: OwnerIdentity, val rootId: String, val grantId: String,
                               val fingerprint: String, val revoked: Boolean) {
    init {
        require(uuidName.matches(grantId) && grantId[14] == '4' && rootIdentity.matches(rootId))
        require(sshFingerprint.matches(fingerprint))
    }
}

/** Call only in an interactive Full-access session. Never fall back to administrative signing. */
internal class GateAdmin(private val host: Host, private val binding: Binding) : Closeable {
    private val shell = Shell.gateAdmin(host)

    fun inspect() = GateStatus.parse(binding, shell.call("inspect", binding = binding))

    fun initialize(owner: OwnerIdentity): GateStatus {
        require(owner.binding == binding)
        val result = shell.call("init", buildJsonObject { put("profileId", owner.profileId) }, binding)
        return GateStatus.parse(binding, result).also {
            require(it.owner == owner && !it.gated && it.revision == 0L)
        }
    }

    fun roster(): List<RosterEntry> {
        val status = inspect()
        val entries = mutableListOf<RosterEntry>()
        var token: String? = null
        var cursor: String? = null
        do {
            val args = buildJsonObject {
                cursor?.let {
                    put("cursor", it)
                    put("rosterDigest", requireNotNull(token))
                }
            }
            val page = shell.call("roster", args, binding, expectedRootId = status.rootId)
            require(GateStatus.parse(binding, page) == status)
            val digest = page.text("rosterDigest")
            require(hashName.matches(digest) && (token == null || token == digest))
            token = digest
            val rows = page.getValue("entries").jsonArray
            require(rows.size <= 64)
            for (row in rows) {
                val key = row.jsonObject
                require(key.text("profileId") == status.owner.profileId && key.text("role") == "owner")
                val revoked = key.getValue("revoked").jsonPrimitive
                require(!revoked.isString)
                val entry = RosterEntry(status.owner, status.rootId, key.text("grantId"),
                    key.text("fingerprint"), revoked.boolean)
                require(entry.grantId > (entries.lastOrNull()?.grantId ?: ""))
                entries.add(entry)
            }
            cursor = if (page["cursor"] == JsonNull) null else page.text("cursor")
            require(cursor == null || (rows.isNotEmpty() && cursor == entries.last().grantId))
        } while (cursor != null)
        return entries
    }

    fun grant(grant: GateGrant) = change(RosterEntry(grant.owner, grant.rootId, grant.grantId, grant.fingerprint, false), false)

    fun revoke(entry: RosterEntry) = change(entry, true)

    private fun change(entry: RosterEntry, revoke: Boolean): GateStatus {
        require(entry.owner.binding == binding)
        val current = inspect()
        require(current.owner == entry.owner && current.rootId == entry.rootId)
        val result = shell.call(if (revoke) "revoke" else "grant", buildJsonObject {
            put("grantId", entry.grantId)
            put("fingerprint", entry.fingerprint)
            if (!revoke) {
                put("profileId", entry.owner.profileId)
                put("role", "owner")
            }
        }, binding, expectedRootId = entry.rootId)
        val confirmed = GateStatus.parse(binding, result)
        require(confirmed.owner == current.owner && confirmed.rootId == current.rootId)
        require(result.text("grantId") == entry.grantId && result.text("role") == "owner" &&
            result.text("fingerprint") == entry.fingerprint && result["active"] == JsonPrimitive(!revoke && confirmed.gated))
        return confirmed
    }

    /** The server owner confirms a dedicated account and an exclusively managed SSH file. */
    fun enableLinks(expected: GateStatus, exclusive: Boolean): GateStatus {
        require(exclusive && expected.gated && expected.owner.binding == binding)
        require(expected.revision % 2L == 0L && inspect() == expected)
        val result = shell.call("enable links", buildJsonObject {
            put("profileId", expected.owner.profileId)
            put("exclusive", true)
        }, binding, expectedRootId = expected.rootId)
        return GateStatus.parse(binding, result).also { require(it == expected) }
    }

    /** Recovery reuses the existing owner profile. Verify a new connection before revoking old keys. */
    fun recover(grant: GateGrant, label: String, confirmed: Boolean): GateStatus {
        require(confirmed && grant.owner.binding == binding)
        checkDeviceLabel(label)
        val current = inspect()
        require(current.gated && current.owner == grant.owner && current.rootId == grant.rootId)
        require(current.revision % 2L == 0L)
        val result = shell.call("recover", buildJsonObject {
            put("profileId", grant.owner.profileId)
            put("grantId", grant.grantId)
            put("publicKey", grant.publicData)
            put("fingerprint", grant.fingerprint)
            put("label", label)
            put("confirmed", true)
        }, binding, expectedRootId = grant.rootId)
        grant.verify(result, active = true)
        return GateStatus.parse(binding, result).also { require(it == current) }
    }

    fun activate(expected: GateStatus, grant: GateGrant, exclusive: Boolean): GateStatus {
        require(expected.owner == grant.owner && expected.rootId == grant.rootId)
        require(exclusive && expected.owner.binding == binding && !expected.gated && expected.revision % 2L == 0L)
        require(inspect() == expected)
        val reply = shell.call("activate", buildJsonObject {
            put("profileId", expected.owner.profileId)
            put("expectedRevision", expected.revision)
            put("grantId", grant.grantId)
            put("fingerprint", grant.fingerprint)
            put("exclusive", true)
        }, binding, expectedRootId = expected.rootId)
        return GateStatus.parse(binding, reply).also { require(it == expected.copy(gated = true)) }
    }

    override fun close() = host.close()
}

/** Restricted owner access. Profile files use a separate typed path from the v3 command interface. */
internal class GateProvider private constructor(
    host: Host, state: ConnectionState, private val shell: Shell, grant: GateGrant
) : BoundProvider(host, state, readOnly = false), ProfileStore {
    override val access = ProfileAccess(grant.owner, "owner", grant.grantId, grant.rootId)
    val links = OwnerLinks(access) { command, args ->
        synchronized(this) {
            if (closed || !host.connected) throw CloudConnectionLost()
            shell.call(command, args, binding)
        }
    }

    override fun scanShared() = inventory()
    override fun sharedRevision() = cleanRevision()

    private fun address(file: ProfileFile) = buildJsonObject {
        if (closed || !host.connected) throw CloudConnectionLost()
        put("kind", file.kind.wire)
        file.book?.let {
            require(it.libraryId == binding.libraryId)
            put("bookHash", it.bookHash)
            put("generationId", it.generationId)
        }
    }

    @Synchronized override fun read(file: ProfileFile): ProfileValue? {
        val output = ByteArrayOutputStream()
        shell.call("read", address(file), binding, output = output, maxOutput = file.kind.limit.toLong())
        if (output.size() == 0) return null
        return file.decode(binding.libraryId, access.owner.profileId, output.toByteArray()).also {
            file.validate(binding.libraryId, it)
        }
    }

    @Synchronized override fun replace(file: ProfileFile, expected: ProfileValue?, payload: JsonElement): ProfileValue {
        val revision = expected?.revision ?: 0L
        val bytes = file.encode(binding.libraryId, access.owner.profileId, revision + 1, payload)
        val next = file.decode(binding.libraryId, access.owner.profileId, bytes)
        file.validate(binding.libraryId, next, expected)
        val args = buildJsonObject {
            address(file).forEach { (key, value) -> put(key, value) }
            put("expectedRevision", revision)
            put("expectedDigest", expected?.digest?.let(::JsonPrimitive) ?: JsonNull)
            put("length", bytes.size)
            put("sha256", bytes.sha())
        }
        val reply = shell.call("replace", args, binding, input = bytes.inputStream())
        require(reply["sha256"] == args["sha256"] && reply["length"] == args["length"])
        return next
    }

    companion object {
        fun open(host: Host, grant: GateGrant): GateProvider {
            val binding = grant.owner.binding
            val shell = Shell.gateDevice(host)
            val caps = shell.call("capabilities", binding = binding)
            val status = GateStatus.parse(binding, caps)
            require(caps.text("protocol") == "1.0" && status.owner == grant.owner &&
                status.rootId == grant.rootId && status.gated)
            grant.verify(caps, active = true)
            return GateProvider(host, ConnectionState(binding, Mode.RESTRICTED, rootId = status.rootId), shell, grant)
        }
    }

    override fun initialize(): Nothing = throw SetupFailure("Use Full-access setup to create a library.")

    override fun exchange(command: Command, args: JsonObject, operation: String?,
                          input: InputStream?, output: OutputStream?): JsonObject {
        val allowed = when (command) {
            Command.STAT, Command.LIST, Command.SCAN -> "kind" !in args
            Command.READ, Command.HASH, Command.STAGE ->
                args["kind"]?.jsonPrimitive?.content in setOf("record", "content", "cover")
            Command.COMMIT, Command.STATUS ->
                "kind" !in args && args["scope"]?.jsonObject?.get("action") == JsonPrimitive("publish")
            else -> false
        }
        if (!allowed) throw SetupFailure("This operation is unavailable on the current Cloud Librarian.")
        val result = shell.call(command.wire, args, binding, operation, input, output)
        if (command == Command.STAT)
            require(result.text("libraryId") == binding.libraryId && result.text("rootId") == state.rootId)
        return result
    }
}
