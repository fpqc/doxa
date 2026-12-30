package io.github.fpqc.doxa.cloudlibrary.v4

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.nio.ByteBuffer
import java.util.Base64

internal fun requireV4(value: String) = require(uuidName.matches(value) && value[14] == '4')

internal fun checkDeviceLabel(label: String) {
    require(label.isNotBlank() && label.none(Char::isISOControl) &&
        label.encodeToByteArray(throwOnInvalidSequence = true).size <= 64)
}

internal fun Binding.checkLinkEndpoint() {
    require(host.none { it.isWhitespace() || it.isISOControl() || it in "/@" })
    require(account.none(Char::isISOControl))
    require(sshFingerprint.matches(fingerprint))
}

internal data class LinkIdentity(
    val owner: OwnerIdentity, val rootId: String, val issuerId: String, val invitationId: String,
    val expiresAtMillis: Long, val temporaryFingerprint: String,
    val role: String = "manager", val accessRevision: Long = 1, val isOwner: Boolean = true,
    val singleScan: Boolean = false,
) {
    init {
        owner.binding.checkLinkEndpoint()
        require(role in libraryRoles && accessRevision > 0 && (!isOwner || role == "manager"))
        if (issuerId == "admin") require(singleScan && !isOwner)
        else {
            requireV4(issuerId)
            require(role != "guest")
        }
        require(sshFingerprint.matches(temporaryFingerprint))
        requireV4(invitationId)
        require(rootId.matches(Regex("[0-9]+-[0-9]+")) && expiresAtMillis > 0)
    }

    fun checkIssuer(access: ProfileAccess) {
        require(access.owner == owner && access.rootId == rootId && access.grantId == issuerId &&
            access.role == role && access.accessRevision == accessRevision && access.isOwner == isOwner)
    }
}

data class LinkCandidate(val grantId: String, val fingerprint: String, val label: String) {
    init {
        requireV4(grantId)
        require(sshFingerprint.matches(fingerprint))
        checkDeviceLabel(label)
    }
}

enum class LinkState { ISSUED, PENDING, CONFIRMED, CANCELLED, EXPIRED, DISPUTED }

internal data class LinkReceipt(val link: LinkIdentity, val state: LinkState, val candidate: LinkCandidate?) {
    companion object {
        fun parse(owner: OwnerIdentity, reply: JsonObject): LinkReceipt {
            reply.requireUserModel()
            require(reply.text("libraryId") == owner.binding.libraryId && reply.text("profileId") == owner.profileId)
            val link = LinkIdentity(owner, reply.text("rootId"), reply.text("issuerId"),
                reply.text("invitationId"), reply.long("expiresAtMillis"), reply.text("temporaryFingerprint"),
                reply.text("role"), reply.long("accessRevision"), reply.flag("isOwner"),
                "autoConfirm" in reply && reply.flag("autoConfirm"))
            val state = LinkState.entries.single { it.name.lowercase() == reply.text("state") }
            val candidate = if (listOf("grantId", "fingerprint", "label").any { it in reply })
                LinkCandidate(reply.text("grantId"), reply.text("fingerprint"), reply.text("label"))
                else null
            if (state == LinkState.ISSUED) require(candidate == null)
            if (link.singleScan) require(state != LinkState.PENDING)
            if (state == LinkState.PENDING || state == LinkState.CONFIRMED) require(candidate != null)
            return LinkReceipt(link, state, candidate)
        }
    }
}

/** All operations here stay on one eligible authenticated user. */
internal class OwnerLinks(
    private val access: ProfileAccess, private val call: (String, JsonObject) -> JsonObject
) {
    init {
        require(access.role != "guest" && access.grantId != null)
    }

    private fun checkCaller(reply: JsonObject) {
        reply.requireUserModel()
        require(reply.text("libraryId") == access.owner.binding.libraryId &&
            reply.text("profileId") == access.owner.profileId && reply.text("rootId") == access.rootId &&
            reply.text("grantId") == access.grantId && reply.flag("active") && reply.flag("isOwner") == access.isOwner)
        if (reply.long("accessRevision") != access.accessRevision || reply.text("role") != access.role)
            throw UserAccessChanged()
    }

    fun devices(): List<RosterEntry> {
        val page = accessPages("grantId") { args -> call("devices", args).also(::checkCaller) }
        require(page.entries.canonical().sha() == page.digest)
        return page.entries.map { row ->
            RosterEntry.parse(access.owner.binding, requireNotNull(access.rootId), row.jsonObject).also {
                require(it.owner == access.owner && it.role == access.role && it.isOwner == access.isOwner &&
                    it.accessRevision == access.accessRevision)
            }
        }
    }

    fun revoke(entry: RosterEntry, confirmed: Boolean) {
        require(confirmed && entry.owner == access.owner && entry.rootId == access.rootId &&
            entry.isOwner == access.isOwner && entry.grantId != access.grantId)
        require(devices().any { it == entry.copy(revoked = it.revoked) })
        val reply = call("revoke device", buildJsonObject {
            put("grantId", entry.grantId)
            put("fingerprint", entry.fingerprint)
            put("confirmed", true)
        })
        checkCaller(reply)
        require(entry.copy(revoked = true) in devices())
    }

    private fun request(command: String, id: String, extra: JsonObjectBuilder.() -> Unit = {}): LinkReceipt {
        requireV4(id)
        val args = buildJsonObject {
            put("invitationId", id)
            extra()
        }
        return LinkReceipt.parse(access.owner, call(command, args)).also {
            it.link.checkIssuer(access)
            require(it.link.invitationId == id)
        }
    }

    // Save the public invitation ID before requesting a link so a lost reply remains cancellable.
    fun invite(invitationId: String, approved: Boolean, singleScan: Boolean = false): OwnerTicket {
        require(approved)
        return OwnerTicket.issue { blob ->
            val receipt = request("invite", invitationId) {
                put("publicKey", blob)
                put("approved", true)
                if (singleScan) put("autoConfirm", true)
            }
            require(receipt.state == LinkState.ISSUED && receipt.link.singleScan == singleScan)
            receipt.link
        }
    }

    fun invitations() = invitationHistory(call("invitations", buildJsonObject {}),
        access.owner.binding.libraryId, requireNotNull(access.rootId), requireNotNull(access.grantId), access.owner.profileId)

    fun status(invitationId: String) = request("invitation", invitationId)

    fun cancel(invitationId: String) = request("cancel", invitationId).also {
        require(it.state in setOf(LinkState.CANCELLED, LinkState.EXPIRED, LinkState.DISPUTED))
    }

    fun confirm(pending: LinkReceipt, comparedFingerprint: String, confirmed: Boolean): LinkReceipt {
        require(confirmed && pending.state == LinkState.PENDING)
        pending.link.checkIssuer(access)
        val candidate = requireNotNull(pending.candidate)
        require(candidate.fingerprint == comparedFingerprint)
        return request("confirm", pending.link.invitationId) {
            put("grantId", candidate.grantId)
            put("fingerprint", comparedFingerprint)
            put("confirmed", true)
        }.also { require(it == pending.copy(state = LinkState.CONFIRMED)) }
    }
}

private fun LinkIdentity.header() = buildJsonObject {
    val binding = owner.binding
    put("schema", 4)
    put("role", role)
    put("isOwner", isOwner)
    if (singleScan) put("autoConfirm", true)
    put("accessRevision", accessRevision)
    put("accessModel", USER_ACCESS_MODEL)
    put("libraryId", binding.libraryId)
    put("profileId", owner.profileId)
    put("rootId", rootId)
    put("root", binding.root)
    put("account", binding.account)
    put("host", binding.host)
    put("port", binding.port)
    put("hostFingerprint", binding.fingerprint)
    put("issuerId", issuerId)
    put("invitationId", invitationId)
    put("expiresAtMillis", expiresAtMillis)
    put("temporaryFingerprint", temporaryFingerprint)
}.canonical()

private class KeyBuffer : ByteArrayOutputStream(512) {
    fun matches(input: ByteArray) = count == input.size && input.indices.all { buf[it] == input[it] }
    override fun close() = buf.fill(0)
}

internal data class PendingDevice(val grant: GateGrant, val receipt: LinkReceipt)

/** Only the temporary key crosses this boundary. Closing, exporting or submitting consumes it. */
internal class OwnerTicket private constructor(val link: LinkIdentity, private var key: ByteArray?) : Closeable {
    @Synchronized override fun close() {
        key?.fill(0)
        key = null
    }

    private fun <T> consume(block: (ByteArray) -> T): T {
        val bytes = synchronized(this) { checkNotNull(key).also { key = null } }
        return try { block(bytes) } finally { bytes.fill(0) }
    }

    fun render(draw: (ByteArray) -> Unit) = consume { bytes ->
        val header = link.header()
        require(header.size <= 2048)
        val frame = ByteBuffer.allocate(4 + header.size + bytes.size)
            .putInt(header.size).put(header).put(bytes).array()
        try { draw(frame) } finally { frame.fill(0) }
    }

    /** The callback creates and saves a local device key only after pinned SSH authentication. */
    fun redeem(approved: Boolean, label: String, newDevice: (LinkIdentity) -> GateGrant): PendingDevice =
        consume { bytes ->
            require(approved)
            checkDeviceLabel(label)
            val b = link.owner.binding
            val client = SftpLibrary(b.host, b.port, b.account, b.root, b.fingerprint, "", privateKey = bytes)
            client.prepareRemote(HelperBundle { error("No installation during device linking") },
                TransferQueue(), libraryId = b.libraryId).use { setup ->
                bytes.fill(0)
                setup.enroll(link, newDevice(link), label)
            }
        }

    companion object {
        private fun checkKey(link: LinkIdentity, publicKey: String) {
            val key = GateGrant(link.owner, link.rootId, publicKey, link.invitationId)
            require(key.fingerprint == link.temporaryFingerprint)
        }

        fun issue(register: (String) -> LinkIdentity): OwnerTicket {
            val pair = KeyPair.genKeyPair(JSch(), KeyPair.ECDSA, 256)
            try {
                val blob = Base64.getEncoder().encodeToString(pair.publicKeyBlob)
                val link = register(blob)
                checkKey(link, blob)
                return KeyBuffer().use { buffer ->
                    pair.writePrivateKey(buffer)
                    require(buffer.size() in 1..512)
                    OwnerTicket(link, buffer.toByteArray())
                }
            } finally {
                pair.dispose()
            }
        }

        /** Only accept our bounded binary payload. Take ownership of the scanner buffer. */
        fun scan(frame: ByteArray): OwnerTicket {
            try {
                require(frame.size in 6..2564)
                val input = ByteBuffer.wrap(frame)
                val size = input.int
                require(size in 1..2048 && input.remaining() - size in 1..512)
                val header = ByteArray(size).also { input.get(it) }
                val v = decode(header)
                val binding = Binding(v.text("host"), v.long("port").toInt(), v.text("account"),
                    v.text("hostFingerprint"), v.text("root"), v.text("libraryId"))
                val owner = OwnerIdentity(binding, v.text("profileId"))
                val link = LinkIdentity(owner, v.text("rootId"), v.text("issuerId"), v.text("invitationId"),
                    v.long("expiresAtMillis"), v.text("temporaryFingerprint"), v.text("role"),
                    v.long("accessRevision"), v.flag("isOwner"), "autoConfirm" in v && v.flag("autoConfirm"))
                require(link.header().contentEquals(header))
                val pem = ByteArray(input.remaining()).also { input.get(it) }
                try {
                    val prefix = "-----BEGIN EC PRIVATE KEY-----".encodeToByteArray()
                    require(pem.size > prefix.size && prefix.indices.all { prefix[it] == pem[it] })
                    val pair = KeyPair.load(JSch(), pem, null)
                    try {
                        require(!pair.isEncrypted && pair.keyType == KeyPair.ECDSA && pair.keySize == 256)
                        // The general SSH importer can accept extra text. A ticket carries exactly
                        // one key in the same encoding produced by issue(), with no trailing data.
                        KeyBuffer().use { output ->
                            pair.writePrivateKey(output)
                            require(output.matches(pem))
                        }
                        checkKey(link, Base64.getEncoder().encodeToString(pair.publicKeyBlob))
                        return OwnerTicket(link, pem.copyOf())
                    } finally {
                        pair.dispose()
                    }
                } catch (_: Exception) {
                    throw SetupFailure("Invalid device invitation. Request a new link.")
                } finally {
                    pem.fill(0)
                }
            } finally {
                frame.fill(0)
            }
        }
    }
}

/** Submission never invokes administration, the regular data connection or SFTP. */
internal fun claimDevice(host: Host, link: LinkIdentity, grant: GateGrant, label: String): PendingDevice {
    require(grant.owner == link.owner && grant.rootId == link.rootId && grant.access.role == link.role &&
        grant.access.accessRevision == link.accessRevision && grant.access.isOwner == link.isOwner)
    require(grant.fingerprint != link.temporaryFingerprint)
    val expected = LinkCandidate(grant.grantId, grant.fingerprint, label)
    val result = Shell.gateDevice(host).call("enroll", buildJsonObject {
        put("invitationId", link.invitationId)
        put("grantId", grant.grantId)
        put("publicKey", grant.publicData)
        put("label", label)
    }, link.owner.binding)
    val receipt = LinkReceipt.parse(link.owner, result)
    val state = if (link.singleScan) LinkState.CONFIRMED else LinkState.PENDING
    require(receipt == LinkReceipt(link, state, expected))
    return PendingDevice(grant, receipt)
}
