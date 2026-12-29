package io.github.fpqc.doxa

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties.DIGEST_SHA256
import android.security.keystore.KeyProperties.KEY_ALGORITHM_EC
import android.security.keystore.KeyProperties.PURPOSE_SIGN
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerEnrollment
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Public binding and reconciliation information only. An invitation's temporary key is never saved. */
@Serializable
internal data class EnrollmentRecord(
    val device: OwnerDevice,
    val verified: Boolean = false,
    val invitationId: String? = null,
    val claimId: String? = null,
    val claimLabel: String? = null,
    val recoveryLabel: String? = null,
)

internal interface EnrollmentKeys {
    fun read(): EnrollmentRecord?
    fun create(binding: Binding, profileId: String, rootId: String, claimId: String?, claimLabel: String?): OwnerDevice
    fun createRecovery(binding: Binding, profileId: String, rootId: String, label: String): OwnerDevice =
        error("Owner recovery requires the owner credential store")
    fun save(before: EnrollmentRecord, after: EnrollmentRecord)
    fun owner(device: OwnerDevice): OwnerEnrollment
    fun forget(record: EnrollmentRecord)
}

private const val PREFIX = "doxa.owner.v4."
internal fun ownerAlias(binding: Binding, profile: String, root: String, grant: String) =
    PREFIX + cloudSshAlias(binding, "owner:$profile:$root:$grant")

private val OwnerDevice.alias get() = ownerAlias(binding, profileId, rootId, grantId)

/** Generate a signing handle in Android Keystore and return only the SSH public blob. */
internal fun generateEnrollmentKey(store: KeyStore, alias: String): String {
    check(!store.containsAlias(alias))
    val spec = KeyGenParameterSpec.Builder(alias, PURPOSE_SIGN)
        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
        .setDigests(DIGEST_SHA256)
        .build()
    val pair = KeyPairGenerator.getInstance(KEY_ALGORITHM_EC, "AndroidKeyStore")
        .apply { initialize(spec) }.generateKeyPair()
    val info = KeyFactory.getInstance(KEY_ALGORITHM_EC, "AndroidKeyStore")
        .getKeySpec(pair.private, KeyInfo::class.java)
    check(pair.private.encoded == null && !info.isUserAuthenticationRequired)
    return Base64.getEncoder().encodeToString(publicBlob(pair.public))
}

/** This slot can never import an administrator key or replace the phone's personal SFTP identity. */
internal class AndroidEnrollmentKeys(context: Context) : EnrollmentKeys {
    private val prefs = context.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)
    private val vault = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun stored() = prefs.getString("owner", null)?.let { Json.decodeFromString<EnrollmentRecord>(it) }

    override fun read(): EnrollmentRecord? = synchronized(lock) {
        check(!vault.getBoolean(OWNER_FORGET, false))
        stored()
    }

    /** Repeated deletion is safe, even after the alias or record was already removed. */
    fun eraseCompanion(expected: OwnerDevice) = synchronized(lock) {
        check(vault.getBoolean(OWNER_FORGET, false))
        val pair = requireNotNull(vault.getString(OWNER_PAIR, null))
        check(Json.decodeFromString<OwnerKeyPair>(pair).companion == expected)
        val record = stored()
        check(record == null || record.device == expected)
        keys().apply { if (containsAlias(expected.alias)) deleteEntry(expected.alias) }
        check(prefs.edit().remove("owner").commit())
    }

    override fun create(binding: Binding, profileId: String, rootId: String, claimId: String?, claimLabel: String?) =
        createKey(binding, profileId, rootId, claimId, claimLabel, null)

    override fun createRecovery(binding: Binding, profileId: String, rootId: String, label: String): OwnerDevice {
        require(validRecoveryLabel(label))
        return createKey(binding, profileId, rootId, null, null, label)
    }

    private fun createKey(binding: Binding, profileId: String, rootId: String, claimId: String?,
                          claimLabel: String?, recoveryLabel: String?) =
        synchronized(lock) {
            if (read() != null) throw SetupFailure("A device key already exists. Verify it before linking again.")
            val grantId = UUID.randomUUID().toString()
            val alias = ownerAlias(binding, profileId, rootId, grantId)
            val store = keys()
            // The callback cannot submit a claim before the public record is durable.
            // A crash before that save can leave only an unsubmitted local alias.
            prefs.getString("creating", null)?.let {
                require(it.startsWith(PREFIX))
                store.deleteEntry(it)
            }
            check(!store.containsAlias(alias))
            check(prefs.edit().putString("creating", alias).commit())
            val publicData = generateEnrollmentKey(store, alias)
            val device = OwnerDevice(binding, profileId, rootId, grantId, publicData)
            val record = EnrollmentRecord(device, claimId = claimId, claimLabel = claimLabel, recoveryLabel = recoveryLabel)
            check(prefs.edit().putString("owner", Json.encodeToString(record)).remove("creating").commit())
            device
        }

    override fun save(before: EnrollmentRecord, after: EnrollmentRecord) = synchronized(lock) {
        check(before == read() && before.device == after.device)
        check(prefs.edit().putString("owner", Json.encodeToString(after)).commit())
    }

    override fun owner(device: OwnerDevice): OwnerEnrollment {
        val store = keys()
        val alias = device.alias
        val key = store.getKey(alias, null) as? PrivateKey
            ?: throw SetupFailure("Android cannot open this device key. Link this device again with a new key.")
        val publicKey = publicBlob(store.getCertificate(alias).publicKey)
        check(Base64.getEncoder().encodeToString(publicKey) == device.publicData)
        return OwnerEnrollment(device, SshSigner(key, publicKey) { check(read()?.device == device) })
    }

    fun security(device: OwnerDevice): String = synchronized(lock) {
        check(read()?.device == device)
        deviceKeySecurity(keys(), device.alias, device.publicData)
    }

    override fun forget(record: EnrollmentRecord) = synchronized(lock) {
        check(read() == record)
        val pair = vault.getString(OWNER_PAIR, null)?.let { Json.decodeFromString<OwnerKeyPair>(it) }
        if (pair?.companion == record.device)
            throw SetupFailure("This reading key belongs to the Owner key. Use Forget Owner key in Keys on this phone.")
        keys().deleteEntry(record.device.alias)
        check(prefs.edit().remove("owner").commit())
    }

    private companion object { val lock = Any() }
}
