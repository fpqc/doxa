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

internal fun commandPath(path: String): String {
    require(safePath(path).matches(Regex("[a-zA-Z0-9._/-]+")))
    return path
}

/** Validate the canonical P-256 SSH wire blob before displaying any device fingerprint. */
internal fun deviceFingerprint(publicData: String): String {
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
    return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
}

/** Only the server owner installs this line. No device-provided labels or options enter it. */
internal class GateGrant(
    val owner: OwnerIdentity,
    val rootId: String,
    val publicData: String,
    val grantId: String = UUID.randomUUID().toString(),
    val role: String = "owner"
) {
    val access = ProfileAccess(owner, role, grantId, rootId)
    val fingerprint: String

    init {
        commandPath(owner.binding.root)
        fingerprint = deviceFingerprint(publicData)
    }

    fun line(home: String): String {
        val gate = commandPath(home + "/.local/lib/doxa-remote/gate")
        val forced = "$gate --root ${owner.binding.root} --profile ${owner.profileId} --role $role " +
            "--grant $grantId --fingerprint $fingerprint"
        return "restrict,command=\"$forced\" $P256 $publicData doxa-device-$grantId"
            .also { require(it.length < 8192) }
    }

    fun verify(reply: JsonObject, active: Boolean) {
        require(reply.text("profileId") == owner.profileId && reply.text("grantId") == grantId &&
            reply.text("role") == role &&
            reply.text("fingerprint") == fingerprint && reply["active"] == JsonPrimitive(active))
    }
}

internal data class GateStatus(
    val owner: OwnerIdentity, val rootId: String, val revision: Long, val gated: Boolean, val fallback: Boolean = false
) {
    companion object {
        fun parse(binding: Binding, result: JsonObject): GateStatus {
            require(result.long("schema") == 4L && result.text("libraryId") == binding.libraryId)
            val owner = OwnerIdentity(binding, result.text("profileId"))
            val access = result.text("access")
            require(access == "personal" || access == "gated" || access == "fallback")
            val root = result.text("rootId")
            require(rootIdentity.matches(root))
            val revision = result.long("revision")
            require(revision >= 0)
            return GateStatus(owner, root, revision, access == "gated", access == "fallback")
        }
    }
}

internal data class RosterEntry(val owner: OwnerIdentity, val rootId: String, val grantId: String,
                               val fingerprint: String, val revoked: Boolean, val role: String = "owner") {
    init {
        ProfileAccess(owner, role, grantId, rootId)
        require(sshFingerprint.matches(fingerprint))
    }
}

/** Call only in an interactive Full-access session. Never fall back to administrative signing. */
internal class GateAdmin(private val host: Host, private val binding: Binding) : Closeable {
    private val shell = Shell.gateAdmin(host)

    fun inspect() = GateStatus.parse(binding, shell.call("inspect", binding = binding))

    fun installAdministrator(status: OwnerStatus, request: AdministratorRequest, recheck: () -> Unit) {
        require(status.binding == binding)
        host.installAdministrator(status, request, recheck)
    }

    fun initialize(owner: OwnerIdentity): GateStatus {
        require(owner.binding == binding)
        val result = shell.call("init", buildJsonObject { put("profileId", owner.profileId) }, binding)
        return GateStatus.parse(binding, result).also {
            require(it.owner == owner && !it.gated && !it.fallback && it.revision == 0L)
        }
    }

    // These commands bind expectedRootId, not expectedRevision. A concurrent book upload
    // may advance the revision between inspect and the locked reply. Preserve the new value
    // without relaxing the gate, profile, endpoint or per-command grant checks.
    private fun GateStatus.reconcile(reply: GateStatus, profile: OwnerIdentity = owner): GateStatus {
        require(reply.revision >= revision && reply == copy(owner = profile, revision = reply.revision))
        return copy(revision = reply.revision)
    }

    fun roster(): List<RosterEntry> {
        var status = inspect()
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
            status = status.reconcile(GateStatus.parse(binding, page))
            val digest = page.text("rosterDigest")
            require(hashName.matches(digest) && (token == null || token == digest))
            token = digest
            val rows = page.getValue("entries").jsonArray
            require(rows.size <= 64)
            for (row in rows) {
                val key = row.jsonObject
                val profile = OwnerIdentity(binding, key.text("profileId"))
                val role = key.text("role")
                require((profile == status.owner) == (role == "owner"))
                val revoked = key.getValue("revoked").jsonPrimitive
                require(!revoked.isString)
                val entry = RosterEntry(profile, status.rootId, key.text("grantId"),
                    key.text("fingerprint"), revoked.boolean, role)
                require(entry.grantId > (entries.lastOrNull()?.grantId ?: ""))
                entries.add(entry)
            }
            cursor = if (page["cursor"] == JsonNull) null else page.text("cursor")
            require(cursor == null || (rows.isNotEmpty() && cursor == entries.last().grantId))
        } while (cursor != null)
        require(token == entries.digest())
        return entries
    }

    private fun List<RosterEntry>.digest() = JsonArray(map { row ->
        buildJsonObject {
            put("profileId", row.owner.profileId)
            put("role", row.role)
            put("grantId", row.grantId)
            put("fingerprint", row.fingerprint)
            put("revoked", row.revoked)
        }
    }).canonical().sha()

    fun planWithdrawal(devices: List<RosterEntry>): Withdrawal {
        val current = inspect()
        require(current.gated && current.revision % 2L == 0L && devices == roster())
        return Withdrawal(current.owner, current.rootId, current.revision, UUID.randomUUID().toString(),
            devices.digest())
    }

    /** Retry the same saved plan after a lost reply. Withdraw does not uninstall the helper. */
    fun withdraw(plan: Withdrawal, confirmed: Boolean, exclusive: Boolean): OwnerFallback {
        require(plan.owner.binding == binding && confirmed && exclusive)
        val reply = shell.call("withdraw", plan.args(plan.revision), binding, expectedRootId = plan.rootId)
        require(GateStatus.parse(binding, reply) == GateStatus(plan.owner, plan.rootId, plan.revision,
            gated = false, fallback = true))
        require(reply.text("handoffId") == plan.handoffId && reply.text("rosterDigest") == plan.rosterDigest)
        return OwnerFallback(plan, reply.text("gateId"))
    }

    /** Confirm the exact roster after all owner SFTP writers have closed. */
    fun reactivate(receipt: OwnerFallback, cleanRevision: Long, devices: List<RosterEntry>,
                   confirmed: Boolean, writersClosed: Boolean): GateStatus {
        val plan = receipt.plan
        require(plan.owner.binding == binding && confirmed && writersClosed)
        val current = inspect()
        require((current.fallback || current.gated) && current.revision == cleanRevision &&
            current.owner == plan.owner && current.rootId == plan.rootId)
        require(devices.digest() == plan.rosterDigest && devices == roster())
        val reply = shell.call("reactivate", plan.args(cleanRevision), binding, expectedRootId = plan.rootId)
        return GateStatus.parse(binding, reply).also {
            require(it == GateStatus(plan.owner, plan.rootId, cleanRevision, gated = true))
        }
    }

    fun grant(grant: GateGrant): GateStatus {
        require(grant.role == "owner")
        return change(RosterEntry(grant.owner, grant.rootId, grant.grantId, grant.fingerprint, false), false)
    }

    /** The full-access handler selects either a fresh reader or a known non-owner profile. */
    fun assign(grant: GateGrant, label: String, createProfile: Boolean, confirmed: Boolean): GateStatus {
        require(confirmed && grant.role != "owner" && grant.owner.binding == binding)
        checkDeviceLabel(label)
        val current = inspect()
        require(current.gated && current.owner != grant.owner && current.rootId == grant.rootId)
        require(current.revision % 2L == 0L)
        val result = shell.call("assign", buildJsonObject {
            put("profileId", grant.owner.profileId)
            put("role", grant.role)
            put("grantId", grant.grantId)
            put("publicKey", grant.publicData)
            put("fingerprint", grant.fingerprint)
            put("label", label)
            put("confirmed", true)
            put("createProfile", createProfile)
        }, binding, expectedRootId = grant.rootId)
        grant.verify(result, active = true)
        return current.reconcile(GateStatus.parse(binding, result), grant.owner)
    }

    fun revoke(entry: RosterEntry): GateStatus {
        // A lost reply may leave an already revoked grant with a managed line still to remove.
        require(roster().any { it == entry.copy(revoked = it.revoked) })
        return change(entry, true)
    }

    private fun change(entry: RosterEntry, revoke: Boolean): GateStatus {
        require(entry.owner.binding == binding)
        val current = inspect()
        require(!current.fallback)
        require((current.owner == entry.owner) == (entry.role == "owner") && current.rootId == entry.rootId)
        val result = shell.call(if (revoke) "revoke" else "grant", buildJsonObject {
            put("grantId", entry.grantId)
            put("fingerprint", entry.fingerprint)
            if (!revoke) {
                put("profileId", entry.owner.profileId)
                put("role", "owner")
            }
        }, binding, expectedRootId = entry.rootId)
        val confirmed = GateStatus.parse(binding, result)
        require(result.text("grantId") == entry.grantId && result.text("role") == entry.role &&
            result.text("fingerprint") == entry.fingerprint && result["active"] == JsonPrimitive(!revoke && confirmed.gated))
        return current.reconcile(confirmed, entry.owner)
    }

    /** The server owner confirms a dedicated account and an exclusively managed SSH file. */
    fun enableLinks(expected: GateStatus, exclusive: Boolean): GateStatus {
        require(exclusive && expected.gated && expected.owner.binding == binding)
        val current = expected.reconcile(inspect())
        require(expected.revision % 2L == 0L && current.revision % 2L == 0L)
        val result = shell.call("enable links", buildJsonObject {
            put("profileId", expected.owner.profileId)
            put("exclusive", true)
        }, binding, expectedRootId = expected.rootId)
        return current.reconcile(GateStatus.parse(binding, result))
    }

    /** Recovery reuses the existing owner profile. Verify a new connection before revoking old keys. */
    fun recover(grant: GateGrant, label: String, confirmed: Boolean): GateStatus {
        require(confirmed && grant.role == "owner" && grant.owner.binding == binding)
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
        return current.reconcile(GateStatus.parse(binding, result))
    }

    fun activate(expected: GateStatus, grant: GateGrant, exclusive: Boolean): GateStatus {
        require(grant.role == "owner" && expected.owner == grant.owner && expected.rootId == grant.rootId)
        require(exclusive && expected.owner.binding == binding && !expected.gated && !expected.fallback && expected.revision % 2L == 0L)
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

/** Shared writes and private profile writes are separate capabilities on the same restricted key. */
internal class GateProvider private constructor(
    host: Host, state: ConnectionState, private val shell: Shell, grant: GateGrant
) : BoundProvider(host, state, readOnly = !grant.access.managesLibrary), ProfileStore, StreamingInventory {
    override val access = grant.access
    override val profileReader = ProfileReader(this)
    init {
        this.state = state.copy(profileKey = profileReader.accessKey, profileId = profileReader.profileId,
            readerRole = access.role.takeUnless { it == "owner" })
    }
    val links get() = OwnerLinks(access) { command, args ->
        synchronized(this) {
            if (closed || !host.connected) throw CloudConnectionLost()
            shell.call(command, args, binding)
        }
    }

    // Only the fixed record scan can request a stream. Keep arbitrary args out of exchange().
    @Synchronized override fun streamScan(rev: Long, accept: (JsonObject) -> Unit) {
        withConnection { shell.scanRecords(binding, rev, accept) }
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
        if (!access.canRead(file.kind)) throw SetupFailure("DENIED")
        val output = ByteArrayOutputStream()
        shell.call("read", address(file), binding, output = output, maxOutput = file.kind.limit.toLong())
        if (output.size() == 0) return null
        return file.decode(binding.libraryId, access.owner.profileId, output.toByteArray()).also {
            file.validate(binding.libraryId, it)
        }
    }

    @Synchronized override fun replace(file: ProfileFile, expected: ProfileValue?, payload: JsonElement): ProfileValue {
        if (!access.canWrite(file.kind)) throw SetupFailure("DENIED")
        val revision = expected?.revision ?: 0L
        val bytes = file.encode(binding.libraryId, access.owner.profileId, revision + 1, payload)
        val next = file.decode(binding.libraryId, access.owner.profileId, bytes)
        file.validate(binding.libraryId, next, expected)
        // Compare the acknowledged complete history even when only new events go over SSH.
        val resultDigest = bytes.sha()
        val delta = file.kind == ProfileKind.NOTES && expected != null
        val body = if (delta) file.encode(binding.libraryId, access.owner.profileId, next.revision,
            next.noteAdditions(expected)) else bytes
        val args = buildJsonObject {
            address(file).forEach { (key, value) -> put(key, value) }
            put("expectedRevision", revision)
            put("expectedDigest", expected?.digest?.let(::JsonPrimitive) ?: JsonNull)
            put("length", body.size)
            put("sha256", if (delta) body.sha() else resultDigest)
            if (delta) {
                put("delta", true)
                put("resultLength", bytes.size)
                put("resultSha256", resultDigest)
            }
        }
        val reply = shell.call("replace", args, binding, input = body.inputStream())
        require(reply["sha256"] == JsonPrimitive(resultDigest) && reply["length"] == JsonPrimitive(bytes.size))
        return next
    }

    /** Delete only shared metadata. Never enumerate profile files for this operation. */
    fun removalMetadata(book: BookGeneration): ByteArray? {
        if (!access.managesLibrary) throw SetupFailure("DENIED")
        val file = ProfileFile(ProfileKind.METADATA, book)
        val value = read(file) ?: return null
        return file.encode(binding.libraryId, access.owner.profileId, value.revision, value.payload)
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
        val kind = args["kind"]?.jsonPrimitive?.content
        val objectFile = kind in setOf("record", "content", "cover")
        val allowed = when (command) {
            Command.STAT -> args.isEmpty()
            Command.LIST, Command.SCAN -> args.keys.all { it in setOf("records", "cursor", "revision") }
            Command.READ, Command.HASH -> args.keys == setOf("kind", "sha256", "generationId") &&
                (objectFile || (command == Command.HASH && access.managesLibrary && kind == "membership"))
            Command.STAGE -> objectFile
            Command.COMMIT, Command.STATUS, Command.DELETE -> {
                val action = args["scope"]?.jsonObject?.get("action")
                access.managesLibrary && "kind" !in args && when (action) {
                    JsonPrimitive("publish") -> command != Command.DELETE
                    JsonPrimitive("delete") -> when (command) {
                        Command.DELETE -> args["confirmation"] == JsonPrimitive(args.getValue("scope").canonical().sha())
                        Command.COMMIT -> args["finalizeOnly"] == JsonPrimitive(true)
                        else -> true
                    }
                    else -> false
                }
            }
            else -> false
        }
        if (!allowed) throw SetupFailure("This operation is unavailable on the current Cloud Librarian.")
        val result = shell.call(command.wire, args, binding, operation, input, output)
        if (command == Command.STAT)
            require(result.text("libraryId") == binding.libraryId && result.text("rootId") == state.rootId)
        return result
    }
}
