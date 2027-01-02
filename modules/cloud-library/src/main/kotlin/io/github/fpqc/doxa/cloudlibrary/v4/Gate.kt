package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import org.bouncycastle.asn1.sec.SECNamedCurves
import java.io.*
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

// Pre-discovery users-v1 releases already implement these operations.
// A present feature list is authoritative. New features must never be inferred.
private val legacyFeatures = setOf("library-v4", "profiles-v1", "owner-recovery-v1", "owner-handoff-v1")

internal fun JsonObject.requireFeature(feature: String) {
    val advertised = this["features"]?.jsonArray?.map { it.jsonPrimitive.also { v -> require(v.isString) }.content }
    if (feature !in (advertised ?: legacyFeatures))
        throw SetupFailure("Cloud Librarian does not support this action. Ask the owner to update it.")
}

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
    role: String? = null, accessRevision: Long = 1,
) {
    // The enrollment snapshot is a precondition, never part of the SSH command.
    val access = ProfileAccess(owner, role ?: "manager", grantId, rootId,
        accessRevision = accessRevision, isOwner = role == null)
    val fingerprint: String

    init {
        commandPath(owner.binding.root)
        fingerprint = deviceFingerprint(publicData)
    }

    fun line(home: String): String {
        val gate = commandPath(home + "/.local/lib/doxa-remote/gate")
        val forced = "$gate --root ${owner.binding.root} --profile ${owner.profileId} " +
            "--grant $grantId --fingerprint $fingerprint"
        return "restrict,command=\"$forced\" $P256 $publicData doxa-device-$grantId"
            .also { require(it.length < 8192) }
    }

    fun verify(reply: JsonObject, active: Boolean, refresh: Boolean = false): ProfileAccess {
        reply.requireUserModel()
        require(reply.text("profileId") == owner.profileId && reply.text("grantId") == grantId &&
            reply.flag("isOwner") == access.isOwner && reply.text("fingerprint") == fingerprint &&
            reply.flag("active") == active)
        val observed = access.copy(role = reply.text("role"), accessRevision = reply.long("accessRevision"))
        require(observed == access || (refresh && observed.accessRevision > access.accessRevision))
        return observed
    }
}

internal data class GateStatus(
    val owner: OwnerIdentity, val rootId: String, val revision: Long, val gated: Boolean, val fallback: Boolean = false
) {
    companion object {
        fun parse(binding: Binding, result: JsonObject): GateStatus {
            result.requireUserModel()
            result.requireFeature("library-v4")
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

/** Call only in an interactive Full-access session. Never fall back to administrative signing. */
internal class GateAdmin(
    private val host: Host, private val binding: Binding,
    private val keyTool: () -> String = { throw SetupFailure("Reconnect to set up the SSH key utility.") },
) : Closeable {
    private val shell = Shell.gateAdmin(host)

    fun inspect(feature: String? = null): GateStatus {
        val reply = shell.call("inspect", binding = binding)
        val status = GateStatus.parse(binding, reply)
        if (feature != null) reply.requireFeature(feature)
        return status
    }

    fun installOwnerKey(status: OwnerStatus, reply: OwnerKeyReply, recheck: () -> Unit) {
        require(status.binding == binding)
        host.installOwnerKey(keyTool(), status, reply, recheck)
    }

    fun installAdministrator(status: OwnerStatus, request: AdministratorRequest, recheck: () -> Unit) {
        require(status.binding == binding)
        host.installAdministrator(keyTool(), status, request, recheck)
    }

    fun installCompanion(status: OwnerStatus, device: OwnerDevice, home: String, recheck: () -> Unit) {
        require(status.binding == binding)
        host.installCompanion(keyTool(), status, device, home, recheck)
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

    private fun pages(command: String, id: String, initial: GateStatus): RosterPages {
        var status = initial
        return accessPages(id) { args ->
            shell.call(command, args, binding, expectedRootId = status.rootId).also { page ->
                status = status.reconcile(GateStatus.parse(binding, page))
            }
        }
    }

    private fun devices(status: GateStatus, rows: JsonArray) = rows.map { row ->
        RosterEntry.parse(binding, status.rootId, row.jsonObject).also { entry ->
            require((entry.owner == status.owner) == entry.isOwner)
        }
    }

    fun roster(): List<RosterEntry> {
        val status = inspect()
        return devices(status, pages("roster", "grantId", status).entries)
    }

    fun users(): List<LibraryUser> {
        val status = inspect()
        require(status.gated || status.fallback)
        return pages("users", "profileId", status).entries.map { LibraryUser.parse(status, it.jsonObject) }
            .also { rows -> require(rows.single { it.isOwner }.status == "active") }
    }

    fun changeUser(user: LibraryUser, role: String?, operationId: String, confirmed: Boolean): GateStatus {
        require(confirmed && !user.isOwner && user.binding == binding && user.status == "active")
        require(uuidName.matches(operationId) && operationId[14] == '4')
        require(role == null || (role in libraryRoles && role != user.role))
        val status = inspect()
        require(status.gated && user.profileId != status.owner.profileId && status.rootId == user.rootId)
        val cmd = if (role == null) "revoke user" else "change permission"
        val result = shell.call(cmd, buildJsonObject {
            put("profileId", user.profileId)
            put("expectedAccessRevision", user.accessRevision)
            put("operationId", operationId)
            put("confirmed", true)
            role?.let { put("role", it) }
        }, binding, expectedRootId = status.rootId)
        return status.reconcile(GateStatus.parse(binding, result))
    }

    /** Handoff binds both tables, including revoked users with no remaining active grants. */
    internal fun reviewedDigest(status: GateStatus, reviewed: List<RosterEntry>, reviewedUsers: List<LibraryUser>? = null): String {
        val grants = pages("roster", "grantId", status)
        val users = pages("users", "profileId", status)
        require(devices(status, grants.entries) == reviewed && grants.digest == users.digest)
        val people = users.entries.map { LibraryUser.parse(status, it.jsonObject) }
        require(people.single { it.isOwner }.status == "active" && (reviewedUsers == null || people == reviewedUsers))
        val computed = buildJsonObject {
            put("users", users.entries)
            put("devices", grants.entries)
        }.canonical().sha()
        return computed.also { require(it == grants.digest) }
    }

    fun planWithdrawal(devices: List<RosterEntry>): Withdrawal {
        val current = inspect()
        require(current.gated && current.revision % 2L == 0L)
        return Withdrawal(current.owner, current.rootId, current.revision, UUID.randomUUID().toString(),
            reviewedDigest(current, devices))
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
        require(reviewedDigest(current, devices) == plan.rosterDigest)
        val reply = shell.call("reactivate", plan.args(cleanRevision), binding, expectedRootId = plan.rootId)
        return GateStatus.parse(binding, reply).also {
            require(it == GateStatus(plan.owner, plan.rootId, cleanRevision, gated = true))
        }
    }

    fun grant(grant: GateGrant): GateStatus {
        require(grant.access.isOwner)
        return change(RosterEntry(grant.owner, grant.rootId, grant.grantId, grant.fingerprint, false), false)
    }

    private fun readerLink(
        status: GateStatus, invitationId: String, command: String, fields: JsonObjectBuilder.() -> Unit = {},
    ): LinkReceipt {
        require(status.gated && status.owner.binding == binding)
        requireV4(invitationId)
        val reply = shell.call(command, buildJsonObject {
            put("invitationId", invitationId)
            fields()
        }, binding, expectedRootId = status.rootId)
        val user = OwnerIdentity(binding, reply.text("profileId"))
        require(user != status.owner)
        val receipt = LinkReceipt.parse(user, reply)
        val link = receipt.link
        require(link.rootId == status.rootId && link.invitationId == invitationId &&
            link.issuerId == "admin" && link.singleScan && !link.isOwner)
        return receipt
    }

    /** The QR can add one device to this exact reader, never grant a shell login. */
    fun inviteReader(
        status: GateStatus, invitationId: String, displayName: String, role: String, existing: LibraryUser?,
    ): OwnerTicket {
        checkDeviceLabel(displayName)
        require(role in libraryRoles)
        if (existing != null) {
            require(existing.binding == binding && existing.rootId == status.rootId)
            require(!existing.isOwner && existing.status == "active" && existing.profileId != status.owner.profileId)
            require(existing.displayName == displayName && existing.role == role)
        }
        val profileId = existing?.profileId ?: UUID.randomUUID().toString()
        return OwnerTicket.issue { blob ->
            val receipt = readerLink(status, invitationId, "invite reader") {
                put("approved", true)
                put("publicKey", blob)
                put("profileId", profileId)
                put("role", role)
                put("displayName", displayName)
                put("createProfile", existing == null)
                existing?.let { put("expectedAccessRevision", it.accessRevision) }
            }
            val link = receipt.link
            require(receipt.state == LinkState.ISSUED && link.owner.profileId == profileId &&
                link.role == role && link.accessRevision == (existing?.accessRevision ?: 1L))
            link
        }
    }

    fun readerInvitations(status: GateStatus): List<InvitationSummary> {
        require(status.gated && status.owner.binding == binding)
        val reply = shell.call("reader invitations", buildJsonObject {}, binding, expectedRootId = status.rootId)
        return invitationHistory(reply, binding.libraryId, status.rootId, "admin", status.owner.profileId)
    }

    fun readerInvitation(status: GateStatus, invitationId: String) =
        readerLink(status, invitationId, "reader invitation")

    fun cancelReaderInvitation(status: GateStatus, invitationId: String) =
        readerLink(status, invitationId, "cancel reader").also {
            require(it.state in setOf(LinkState.CANCELLED, LinkState.EXPIRED, LinkState.DISPUTED))
        }

    /** One new user and first device, never a role change on an existing user. */
    fun assign(grant: GateGrant, label: String, createProfile: Boolean, confirmed: Boolean,
               displayName: String = label): GateStatus {
        require(confirmed && createProfile && !grant.access.isOwner && grant.owner.binding == binding)
        checkDeviceLabel(label)
        checkDeviceLabel(displayName)
        val current = inspect()
        require(current.gated && current.owner != grant.owner && current.rootId == grant.rootId)
        require(current.revision % 2L == 0L)
        val result = shell.call("assign", buildJsonObject {
            put("profileId", grant.owner.profileId)
            put("role", grant.access.role)
            put("displayName", displayName)
            put("grantId", grant.grantId)
            put("publicKey", grant.publicData)
            put("fingerprint", grant.fingerprint)
            put("label", label)
            put("confirmed", true)
            put("createProfile", true)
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
        require((current.owner == entry.owner) == entry.isOwner && current.rootId == entry.rootId)
        val result = shell.call(if (revoke) "revoke" else "grant", buildJsonObject {
            put("grantId", entry.grantId)
            put("fingerprint", entry.fingerprint)
            if (!revoke) {
                put("profileId", entry.owner.profileId)
            }
        }, binding, expectedRootId = entry.rootId)
        val confirmed = GateStatus.parse(binding, result)
        require(result.text("grantId") == entry.grantId && result.text("role") == entry.role &&
            result.flag("isOwner") == entry.isOwner && result.long("accessRevision") == entry.accessRevision &&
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

    /** Recovery reuses the existing user profile. Verify a new connection before revoking old keys. */
    fun recover(grant: GateGrant, label: String, confirmed: Boolean): GateStatus {
        require(confirmed && grant.owner.binding == binding)
        checkDeviceLabel(label)
        val current = inspect("owner-recovery-v1")
        require(current.gated && (current.owner == grant.owner) == grant.access.isOwner && current.rootId == grant.rootId)
        require(current.revision % 2L == 0L)
        val result = shell.call("recover", buildJsonObject {
            put("profileId", grant.owner.profileId)
            if (!grant.access.isOwner) put("expectedAccessRevision", grant.access.accessRevision)
            put("grantId", grant.grantId)
            put("publicKey", grant.publicData)
            put("fingerprint", grant.fingerprint)
            put("label", label)
            put("confirmed", true)
        }, binding, expectedRootId = grant.rootId)
        grant.verify(result, active = true)
        return current.reconcile(GateStatus.parse(binding, result), grant.owner)
    }

    fun activate(expected: GateStatus, grant: GateGrant, exclusive: Boolean): GateStatus {
        require(grant.access.isOwner && expected.owner == grant.owner && expected.rootId == grant.rootId)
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

class UserAccessChanged : IllegalStateException("Library access changed. Reconnect to review your current permissions.")

/** A session may still be connected when the owner changes a user's access. */
fun RemoteProvider.checkUserAccess() {
    if (this is GateProvider) verifyAccess()
}

/** Shared writes and private profile writes are separate capabilities on the same restricted key. */
internal class GateProvider private constructor(
    host: Host, state: ConnectionState, private val shell: Shell, private val grant: GateGrant,
    override val access: ProfileAccess,
) : BoundProvider(host, state, readOnly = !access.managesLibrary), ProfileProvider, ProfileStore, StreamingInventory {
    override val profileReader = ProfileReader(this)
    init {
        this.state = state.copy(profileKey = profileReader.accessKey, profileId = profileReader.profileId,
            readerRole = access.role.takeUnless { access.isOwner }, accessRevision = access.accessRevision,
            grantId = grant.grantId, grantFingerprint = grant.fingerprint)
    }

    @Synchronized internal fun verifyAccess() = withConnection {
        val caps = shell.call("capabilities", binding = binding)
        val status = GateStatus.parse(binding, caps)
        require(status.gated && status.rootId == grant.rootId && status.owner == grant.owner)
        if (grant.verify(caps, active = true, refresh = true) != access) throw UserAccessChanged()
    }

    fun checkPending(entries: List<Pending>) {
        if (entries.any { grant.access != access || it.libraryId != binding.libraryId ||
                it.profileKey != profileReader.accessKey ||
                (it.work != Work.DOWNLOAD && (it.work != Work.UPLOAD || !access.managesLibrary)) })
            throw UserAccessChanged()
    }
    val links get() = OwnerLinks(access) { command, args ->
        synchronized(this) {
            if (closed || !host.connected) throw CloudConnectionLost()
            shell.call(command, args, binding, expectedAccessRevision = access.accessRevision.takeUnless { command == "devices" })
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
        val reply = shell.call("replace", args, binding, input = body.inputStream(),
            expectedAccessRevision = access.accessRevision)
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
            val live = grant.verify(caps, active = true, refresh = true)
            return GateProvider(host, ConnectionState(binding, Mode.RESTRICTED, rootId = status.rootId), shell, grant, live)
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
        }
        if (!allowed) throw SetupFailure("This operation is unavailable on the current Cloud Librarian.")
        val result = shell.call(command.wire, args, binding, operation, input, output,
            expectedAccessRevision = access.accessRevision.takeIf { command.writes })
        if (command == Command.STAT) {
            result.requireUserModel()
            result.requireFeature("library-v4")
            require(result.text("libraryId") == binding.libraryId && result.text("rootId") == state.rootId &&
                result.flag("isOwner") == access.isOwner)
            if (result.long("accessRevision") != access.accessRevision || result.text("role") != access.role)
                throw UserAccessChanged()
        }
        return result
    }
}
