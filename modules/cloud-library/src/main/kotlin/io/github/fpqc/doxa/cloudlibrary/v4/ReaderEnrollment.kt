package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.nio.ByteBuffer
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.*

/** Only the new phone's public key and display name cross the first QR. No requested permissions. */
@Serializable
data class ReaderRequest(val publicData: String, val label: String) {
    init { checkDeviceLabel(label) }
    @Transient val fingerprint = deviceFingerprint(publicData)

    private fun header() = buildJsonObject {
        put("schema", 4)
        put("kind", "readerRequest")
        put("label", label)
    }

    fun render(draw: (ByteArray) -> Unit) = drawReaderFrame(header(), publicData, draw)

    companion object {
        fun parse(frame: ByteArray): ReaderRequest = scanReaderFrame(frame,
            "Invalid reader request. Scan the code on the new phone.") { header, key ->
            ReaderRequest(key, header.text("label")).also { require(it.header() == header) }
        }
    }
}

/**
 * Create a new user or recover a device on one explicitly reviewed existing user.
 * Persist this public plan across reconnects. Never generate replacement IDs on a retry.
 */
@Serializable
data class ReaderAssignment private constructor(
    val expected: OwnerStatus, val request: ReaderRequest, val role: String,
    val profileId: String, val grantId: String, val displayName: String = request.label,
    val existing: LibraryUser? = null,
) {
    init {
        checkDeviceLabel(displayName)
        require(expected.gated && expected.revision >= 0 && expected.revision % 2L == 0L)
        validateOwnerEndpoint(expected.binding, expected.profileId, expected.rootId)
        require(profileId != expected.profileId && grantId != expected.profileId)
        if (existing != null) {
            require(existing.binding == expected.binding && existing.rootId == expected.rootId)
            require(!existing.isOwner && existing.status == "active" && existing.profileId == profileId)
            require(existing.role == role && existing.displayName == displayName)
        }
    }

    @Transient internal val device =
        ReaderDevice(expected.binding, profileId, expected.rootId, grantId, role, request.publicData,
            existing?.accessRevision ?: 1)

    companion object {
        fun create(expected: OwnerStatus, request: ReaderRequest, role: String, displayName: String = request.label) =
            ReaderAssignment(expected, request, role, UUID.randomUUID().toString(), UUID.randomUUID().toString(), displayName)

        fun recovery(expected: OwnerStatus, request: ReaderRequest, user: LibraryUser) =
            ReaderAssignment(expected, request, user.role, user.profileId, UUID.randomUUID().toString(), user.displayName, user)
    }
}

/** Public binding returned to the new phone. Compare the endpoint and role before verifying. */
@Serializable
data class ReaderDevice(
    val binding: Binding, val profileId: String, val rootId: String,
    val grantId: String, val role: String, val publicData: String, val accessRevision: Long = 1,
) {
    init {
        binding.checkLinkEndpoint()
        require(role in setOf("guest", "friend", "manager") && grantId != binding.libraryId)
        // Do not create a grant on a server whose endpoint cannot fit in the return QR.
        require(header().canonical().size <= MAX_READER_HEADER)
    }

    @Transient internal val grant = GateGrant(OwnerIdentity(binding, profileId), rootId, publicData, grantId, role, accessRevision)
    val fingerprint get() = grant.fingerprint

    /** Reconnect only the exact saved grant. A matching cache never proves the grant is still live. */
    fun matches(state: ConnectionState): Boolean {
        val observedRole = state.readerRole ?: return false
        val observedRevision = state.accessRevision ?: return false
        if (observedRole !in libraryRoles || observedRevision < 1) return false
        return state.mode == Mode.RESTRICTED && state.binding == binding && state.rootId == rootId &&
            state.profileId == profileId && state.grantId == grantId && state.grantFingerprint == fingerprint &&
            state.profileKey == ProfileReader.key(grant.access.copy(role = observedRole, accessRevision = observedRevision))
    }

    private fun header() = buildJsonObject {
        put("schema", 4)
        put("kind", "readerGrant")
        put("host", binding.host)
        put("port", binding.port)
        put("account", binding.account)
        put("hostFingerprint", binding.fingerprint)
        put("root", binding.root)
        put("libraryId", binding.libraryId)
        put("profileId", profileId)
        put("rootId", rootId)
        put("grantId", grantId)
        put("role", role)
        put("accessRevision", accessRevision)
    }

    fun render(draw: (ByteArray) -> Unit) = drawReaderFrame(header(), publicData, draw)

    companion object {
        fun parse(frame: ByteArray, request: ReaderRequest): ReaderDevice = scanReaderFrame(frame,
            "This approval does not match your reader request. Scan the approval for this phone.") { h, key ->
            require(request.publicData == key)
            val binding = Binding(h.text("host"), h.long("port").toInt(), h.text("account"),
                h.text("hostFingerprint"), h.text("root"), h.text("libraryId"))
            ReaderDevice(binding, h.text("profileId"), h.text("rootId"), h.text("grantId"), h.text("role"), key, h.long("accessRevision"))
                .also { require(it.header() == h) }
        }
    }
}

/** Same-user devices share one role, always resolved by the helper on a fresh connection. */
class ReaderEnrollment(val device: ReaderDevice, private val signer: SshSigner) {
    fun links() = OwnerEnrollment(device, signer)

    fun openProvider(queue: TransferQueue = TransferQueue()): ProfileProvider {
        val b = device.binding
        if (queue.snapshot().any { it.libraryId != b.libraryId })
            throw SetupFailure("Use the transfer queue for this library and reader grant before connecting.")
        if (!signer.identity().publicKeyBlob.contentEquals(Base64.getDecoder().decode(device.publicData)))
            throw SetupFailure("The saved key does not match this reader. Use the original phone or request access again.")
        val client = SftpLibrary(b.host, b.port, b.account, b.root, b.fingerprint, "", signer = signer)
        return client.prepareRemote(HelperBundle { error("Reader access cannot install a helper") },
            queue, libraryId = b.libraryId, requireCredential = true).use { it.openGate(device.grant) }
    }

    fun verify(): ReaderDevice = openProvider().use {
        device.copy(role = requireNotNull(it.state.readerRole), accessRevision = requireNotNull(it.state.accessRevision))
    }
}

// Same binary QR envelope as the owner scanner. Both reader frames carry a public SSH blob only.
private const val MAX_READER_HEADER = 2048
private const val P256_BLOB = 104

private fun drawReaderFrame(header: JsonObject, key: String, draw: (ByteArray) -> Unit) {
    val bytes = header.canonical()
    require(bytes.size in 1..MAX_READER_HEADER)
    val frame = ByteBuffer.allocate(4 + bytes.size + P256_BLOB)
        .putInt(bytes.size).put(bytes).put(Base64.getDecoder().decode(key)).array()
    try { draw(frame) } finally { frame.fill(0) }
}

private inline fun <T> scanReaderFrame(
    frame: ByteArray, message: String, read: (JsonObject, String) -> T,
): T = try {
    val input = ByteBuffer.wrap(frame)
    val length = input.int
    require(length in 1..MAX_READER_HEADER && input.remaining() == length + P256_BLOB)
    val header = decode(ByteArray(length).also { input.get(it) })
    val key = ByteArray(P256_BLOB).also { input.get(it) }
    read(header, Base64.getEncoder().encodeToString(key))
} catch (_: Exception) {
    throw SetupFailure(message)
} finally {
    frame.fill(0)
}
