package io.github.fpqc.doxa

import android.content.Context
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties.KEY_ALGORITHM_EC
import android.security.keystore.KeyProperties.ORIGIN_GENERATED
import android.security.keystore.KeyProperties.PURPOSE_SIGN
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.*
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private fun readerAlias(keyId: String): String {
    val id = UUID.fromString(keyId)
    require(id.version() == 4 && id.variant() == 2 && id.toString() == keyId)
    return "doxa.reader.v4.$keyId"
}

/** Public fields only. The alias is derived locally, never supplied by the invitation. */
@Serializable
internal data class ReaderRecord(
    val request: ReaderRequest,
    val device: ReaderDevice? = null,
    val verified: Boolean = false,
    val keyId: String,
) {
    init {
        readerAlias(keyId)
        require(device == null || request.publicData == device.publicData)
        require(!verified || device != null)
    }

    val alias get() = readerAlias(keyId)

    fun refreshed(live: ReaderDevice): ReaderRecord {
        val old = requireNotNull(device)
        if (live == old) return this
        if (live.accessRevision <= old.accessRevision ||
            old.copy(role = live.role, accessRevision = live.accessRevision) != live)
            throw SetupFailure("The reader grant or permission history changed unexpectedly. Check the library and device with the owner.")
        return copy(device = live)
    }

    fun bind(approval: ReaderDevice): ReaderRecord {
        if (request.publicData != approval.publicData || device != null && device != approval)
            throw SetupFailure("This device key does not match the invitation. Ask for a fresh code.")
        return copy(device = approval)
    }
}

internal class ReaderCredentials(context: Context) {
    private val prefs = context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun read(): ReaderRecord? = synchronized(lock) {
        prefs.getString(READER, null)?.let { Json.decodeFromString<ReaderRecord>(it) }
    }

    private fun persist(record: ReaderRecord): ReaderRecord {
        check(prefs.edit().putString(READER, Json.encodeToString(record)).remove(CREATING).commit())
        return record
    }

    fun create(label: String, link: OwnerJoin? = null): ReaderRecord = synchronized(lock) {
        if (read() != null) throw SetupFailure("A reader key already exists. Finish linking or forget it before starting again.")
        if (label.isBlank() || label.any(Char::isISOControl) ||
            runCatching { label.encodeToByteArray(throwOnInvalidSequence = true).size }.getOrDefault(65) > 64)
            throw SetupFailure("Enter a device name of up to 64 UTF-8 bytes without control characters.")
        val keys = store()
        // Persist the record before submitting the key. Resume the same
        // unpublished key after process death without overwriting an existing alias.
        val id = prefs.getString(CREATING, null) ?: UUID.randomUUID().toString().also {
            check(!keys.containsAlias(readerAlias(it)))
            check(prefs.edit().putString(CREATING, it).commit())
        }
        val alias = readerAlias(id)
        if (!keys.containsAlias(alias)) generateEnrollmentKey(keys, alias)
        val publicData = Base64.getEncoder().encodeToString(blob(keys, alias))
        val record = ReaderRecord(ReaderRequest(publicData, label), keyId = id)
        privateHandle(keys, alias)
        if (link == null) persist(record)
        else {
            check(link.singleScan && !link.ownerProfile && link.role in setOf("guest", "friend", "manager"))
            val candidate = OwnerDevice(link.binding, link.profileId, link.rootId, UUID.randomUUID().toString(), publicData)
            persist(record.bind(link.readerDevice(candidate)))
        }
    }

    fun refreshAccess(before: ReaderRecord, live: ReaderDevice): ReaderRecord = synchronized(lock) {
        val current = requireCurrent(before)
        val after = current.refreshed(live)
        if (current == after) current else persist(after)
    }

    fun accept(before: ReaderRecord, device: ReaderDevice): ReaderRecord = synchronized(lock) {
        val current = requireCurrent(before)
        val after = current.bind(device)
        if (current == after) current else persist(after)
    }

    fun security(device: OwnerDevice): String = synchronized(lock) {
        val record = requireNotNull(read())
        check(record.device?.linkIdentity() == device)
        deviceKeySecurity(store(), record.alias, device.publicData)
    }

    fun enrollment(record: ReaderRecord): ReaderEnrollment = synchronized(lock) {
        val device = record.device ?: throw SetupFailure("Forget the unfinished reader key and scan a fresh invitation.")
        val keys = store()
        requireCurrent(record)
        val publicKey = checkedBlob(keys, record)
        val handle = privateHandle(keys, record.alias)
        ReaderEnrollment(device, SshSigner(handle, publicKey) {
            synchronized(lock) {
                // A verified connection may reconnect with this signer. A forgotten
                // or replaced grant must never sign using a previously opened handle.
                requireCurrent(record)
                checkedBlob(store(), record)
                Unit
            }
        })
    }

    fun markVerified(before: ReaderRecord): ReaderRecord = synchronized(lock) {
        requireNotNull(before.device)
        val current = requireCurrent(before)
        if (current.verified) current else persist(current.copy(verified = true))
    }

    fun forget() = synchronized(lock) {
        val record = read() ?: return@synchronized
        val keys = store()
        if (keys.containsAlias(record.alias)) {
            checkedBlob(keys, record)
            keys.deleteEntry(record.alias)
        }
        check(prefs.edit().remove(READER).remove("reader.invite/" + record.device?.grantId).commit())
    }

    private fun requireCurrent(before: ReaderRecord): ReaderRecord {
        val current = read()
        if (current == null || current != before && !(current.verified && current.copy(verified = false) == before))
            throw SetupFailure("The saved reader key or approval changed. Reopen Cloud Library before retrying.")
        return current
    }

    private fun blob(keys: KeyStore, alias: String): ByteArray {
        val certificate = keys.getCertificate(alias) ?: throw SetupFailure(
            "Android cannot find this reader key. Forget it and ask the owner to send a fresh invitation.")
        return publicBlob(certificate.publicKey)
    }

    private fun checkedBlob(keys: KeyStore, record: ReaderRecord) = blob(keys, record.alias).also {
        if (Base64.getEncoder().encodeToString(it) != record.request.publicData)
            throw SetupFailure("This phone’s key changed. Ask the owner for a new invitation.")
    }

    private fun privateHandle(keys: KeyStore, alias: String): PrivateKey {
        val key = keys.getKey(alias, null) as? PrivateKey ?: throw SetupFailure(
            "Android cannot open this reader key. Forget it and ask the owner to send a fresh invitation.")
        val info = KeyFactory.getInstance(KEY_ALGORITHM_EC, "AndroidKeyStore").getKeySpec(key, KeyInfo::class.java)
        check(key.encoded == null && !info.isUserAuthenticationRequired && info.keystoreAlias == alias &&
            info.origin == ORIGIN_GENERATED && info.purposes == PURPOSE_SIGN)
        return key
    }

    private companion object {
        const val READER = "reader"
        const val CREATING = "reader.creating"
        val lock = Any()
    }
}

internal fun ReaderDevice.linkIdentity() = OwnerDevice(binding, profileId, rootId, grantId, publicData)

/** Issuance only. Never save a reader device in the owner slot or allow a new key via this adapter. */
internal class ReaderInvitationKeys(context: Context, private val credentials: ReaderCredentials) : EnrollmentKeys {
    private val prefs = context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)

    override fun read(): EnrollmentRecord? {
        val current = credentials.read() ?: return null
        val device = current.device ?: return null
        if (!current.verified || device.role !in setOf("friend", "manager")) return null
        return EnrollmentRecord(device.linkIdentity(), verified = true,
            invitationId = prefs.getString("reader.invite/" + device.grantId, null))
    }

    override fun owner(device: OwnerDevice): OwnerEnrollment {
        val current = requireNotNull(credentials.read())
        check(current.verified && current.device?.linkIdentity() == device && read()?.device == device)
        return credentials.enrollment(current).links()
    }

    override fun save(before: EnrollmentRecord, after: EnrollmentRecord) {
        check(before == read() && before.copy(invitationId = after.invitationId) == after)
        check(prefs.edit().putString("reader.invite/" + before.device.grantId, after.invitationId).commit())
    }

    override fun create(binding: io.github.fpqc.doxa.cloudlibrary.v3.Binding, profileId: String, rootId: String,
                        claimId: String?, claimLabel: String?): Nothing = error("Issue only")
    override fun forget(record: EnrollmentRecord): Nothing = error("Forget through Reader access")
}
