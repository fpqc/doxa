package io.github.fpqc.doxa

import android.content.Context
import android.security.keystore.KeyProperties.*
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.ECGenParameterSpec
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlinx.serialization.Serializable
import androidx.compose.runtime.*
import io.github.fpqc.doxa.cloudlibrary.*
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyInvitation
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyReply
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// This byte sequence is part of the persisted Keystore lookup. Keep the original
// six fields, their order and compact JSON encoding independent of Binding changes.
internal fun cloudSshAlias(binding: Binding, namespace: String): String {
    val profile = buildJsonObject {
        put("host", binding.host)
        put("port", binding.port)
        put("account", binding.account)
        put("fingerprint", binding.fingerprint)
        put("root", binding.root)
        put("libraryId", binding.libraryId)
    }
    val digest = MessageDigest.getInstance("SHA-256")
        .digest((namespace + Json.encodeToString(profile)).encodeToByteArray())
    return "doxa.ssh." + Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}

private const val EC = "ecdsa-sha2-nistp256"
private const val RSA = "ssh-rsa"
private const val AUTH = AUTH_BIOMETRIC_STRONG or AUTH_DEVICE_CREDENTIAL

// These values are persisted in CloudKey. Translate only when displaying them.
internal fun sshKeySecurity(info: KeyInfo) = when (info.securityLevel) {
    SECURITY_LEVEL_STRONGBOX -> "StrongBox"
    SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "Hardware-backed"
    SECURITY_LEVEL_SOFTWARE -> "Software"
    else -> "Security level unknown"
}

internal fun keyProtectionLabel(level: String) = cloudText(when (level) {
    "StrongBox" -> R.string.cl_setup_security_strongbox
    "Hardware-backed" -> R.string.cl_setup_security_hardware
    "Software" -> R.string.cl_setup_security_software
    else -> R.string.cl_setup_security_unknown
})

/** Local Android Keystore policy for Owner and reading keys, independent of the profile role. */
internal fun requireCloudHardware(level: Int, purpose: Mode = Mode.RESTRICTED) {
    if (purpose == Mode.SFTP) return
    if (level != SECURITY_LEVEL_STRONGBOX && level != SECURITY_LEVEL_TRUSTED_ENVIRONMENT)
        throw SetupFailure(cloudText(R.string.cl_setup_hardware_required))
}

// Validate the live handle both before publishing a key and when reopening it.
// An Android-reported level is a local check, not remote attestation.
internal fun checkedCloudKeyInfo(handle: PrivateKey, alias: String, purpose: Mode = Mode.RESTRICTED): KeyInfo {
    check(handle.encoded == null)
    val info = KeyFactory.getInstance(handle.algorithm, "AndroidKeyStore").getKeySpec(handle, KeyInfo::class.java)
    requireCloudHardware(info.securityLevel, purpose)
    check(info.keystoreAlias == alias && info.origin == ORIGIN_GENERATED && info.purposes == PURPOSE_SIGN)
    check(info.isUserAuthenticationRequired == (purpose == Mode.SHELL))
    return info
}

internal fun publicBlob(key: PublicKey): ByteArray {
    val data = ByteArrayOutputStream()
    DataOutputStream(data).use { out ->
        fun field(bytes: ByteArray) {
            out.writeInt(bytes.size)
            out.write(bytes)
        }
        when (key) {
            is ECPublicKey -> {
                require(key.params.curve.field.fieldSize == 256)
                field(EC.encodeToByteArray())
                field("nistp256".encodeToByteArray())
                val point = ByteArray(65)
                point[0] = 4
                for ((i, value) in listOf(key.w.affineX, key.w.affineY).withIndex()) {
                    val bytes = value.toByteArray()
                    bytes.copyInto(point, 33 + i * 32 - minOf(32, bytes.size), maxOf(0, bytes.size - 32))
                }
                field(point)
            }
            is RSAPublicKey -> {
                field(RSA.encodeToByteArray())
                field(key.publicExponent.toByteArray())
                field(key.modulus.toByteArray())
            }
            else -> throw SetupFailure(cloudText(R.string.cl_setup_choose_rsa))
        }
    }
    return data.toByteArray()
}

@Serializable
internal data class CloudKey(
    val binding: Binding, val id: String, val purpose: Mode, val publicData: String,
    val hardware: String,
    // Decode earlier saved records for local key removal only.
    val launcher: String? = null,
    // Only promotion of an existing reading key uses this tag. SSH-first enrollment gets a normal Owner line.
    val requestedBy: String? = null,
    val generatedHere: Boolean = false,
    val homeAlias: Boolean = false,
    val originalBinding: Binding? = null,
) {
    // SHELL is for administration only. Never use its identity in a provider.
    val full get() = purpose == Mode.SHELL
    val alias get() = cloudSshAlias(originalBinding ?: if (homeAlias) binding.copy(root = HOME_LIBRARY) else binding, "$purpose:$id")
    val fingerprint get() = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(
        MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(publicData)))

    fun line(): String {
        require(UUID.fromString(id).toString() == id)
        val blob = Base64.getDecoder().decode(publicData)
        require(Base64.getEncoder().encodeToString(blob) == publicData)
        val algo = if (blob.size == 104 && blob.copyOfRange(4, 4 + EC.length).decodeToString() == EC) EC
            else if (full && blob.size in 64..4096 && blob.copyOfRange(4, 11).decodeToString() == RSA) RSA
            else throw SetupFailure(cloudText(R.string.cl_setup_invalid_public))
        val suffix = when (purpose) {
            Mode.SHELL -> ""
            Mode.SFTP -> ",command=\"internal-sftp\""
            Mode.RESTRICTED -> error("Reading keys are issued by Cloud Librarian")
        }
        val label = when {
            requestedBy != null -> {
                require(full && algo == EC && UUID.fromString(requestedBy).toString() == requestedBy)
                "admin-$requestedBy"
            }
            full -> "full-$id"
            else -> "device-$id"
        }
        val line = "restrict$suffix $algo $publicData doxa-$label"
        if (line.length >= 8192) throw SetupFailure(cloudText(R.string.cl_setup_long_entry))
        return line
    }
}

/** Pair only the exact restricted grant that authenticated on this installation.
 * The original linked phone remains independent until a promotion succeeds. */
@Serializable
internal data class OwnerKeyPair(
    val ownerId: String, val ownerFingerprint: String, val companion: OwnerDevice, val verified: Boolean,
) {
    fun matches(owner: CloudKey, device: OwnerDevice): Boolean {
        val endpoint = with(device.binding) { SftpDestination(host, port, account, root, fingerprint) }
        return owner.full && owner.id == ownerId && owner.fingerprint == ownerFingerprint && companion == device &&
            owner.binding == endpoint.adminBinding() && owner.publicData != device.publicData &&
            (owner.requestedBy == null || owner.requestedBy == device.grantId)
    }

    companion object {
        fun bind(previous: OwnerKeyPair?, owner: CloudKey, device: OwnerDevice, verified: Boolean): OwnerKeyPair {
            require(owner.requestedBy == null || verified)
            val pair = previous ?: OwnerKeyPair(owner.id, owner.fingerprint, device, false)
            if (!pair.matches(owner, device))
                throw SetupFailure(cloudText(R.string.cl_setup_other_owner))
            return pair.copy(verified = verified || pair.verified)
        }
    }
}

internal const val OWNER_PAIR = "ownerKeyPair"
internal const val OWNER_FORGET = "forgetOwnerInProgress"

internal class CloudVault(private val context: Context) {
    private val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
    private val ownerKeys = AndroidEnrollmentKeys(if (context is CloudServerContext) context else context.applicationContext)
    private val secureLock by lazy { context.getSystemService(android.app.KeyguardManager::class.java) }
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun slot(full: Boolean) = if (full) "sshAdminV1" else "sshDeviceV1"
    private fun restore(full: Boolean): CloudKey? = runCatching {
        prefs.getString(slot(full), null)?.let { Json.decodeFromString<CloudKey>(it) }?.also {
            require(it.full == full)
            it.line()
        }
    }.getOrNull()

    var device by mutableStateOf(restore(false))
        private set
    var admin by mutableStateOf(restore(true))
        private set
    var legacy by mutableStateOf(prefs.contains("sshAlias"))
        private set
    var saved by mutableStateOf(legacy || prefs.contains(slot(false)))
        private set
    var hasAdmin by mutableStateOf(prefs.contains(slot(true)))
        private set
    var verified by mutableStateOf(device != null && prefs.getString("verifiedDevice", null) == device?.id)
        private set

    var forgettingOwner by mutableStateOf(prefs.getBoolean(OWNER_FORGET, false))
        private set
    private fun savedPair() = prefs.getString(OWNER_PAIR, null)?.let { Json.decodeFromString<OwnerKeyPair>(it) }
    private var pair by mutableStateOf(runCatching { savedPair() }.getOrNull())
    val pairVerified get() = pair?.let { it.verified && pairedWith(it.companion) } == true
    val pendingAdministrator get() = admin?.takeIf { it.requestedBy != null && !pairVerified }
    val pairedGrant get() = pair?.companion?.grantId

    fun pairedWith(device: OwnerDevice?): Boolean =
        device != null && admin?.let { pair?.matches(it, device) } == true

    fun companionSecurity(device: OwnerDevice) = ownerKeys.security(device)

    /** First setup persists the association before publishing. QR promotion binds only on success. */
    fun bindCompanion(key: CloudKey, device: OwnerDevice, verified: Boolean) {
        check(!forgettingOwner && key == admin && restore(true) == key)
        val local = checkNotNull(ownerKeys.read())
        check(local.device == device && (!verified || local.verified))
        val next = OwnerKeyPair.bind(savedPair(), key, device, verified)
        check(prefs.edit().putString(OWNER_PAIR, Json.encodeToString(next)).commit())
        pair = next
    }

    suspend fun generate(binding: Binding, purpose: Mode,
                         requestedBy: String? = null, invitedKeyId: String? = null): CloudKey = withContext(Dispatchers.IO) {
        require(purpose != Mode.RESTRICTED)
        val full = purpose == Mode.SHELL
        if (invitedKeyId != null) {
            require(full && requestedBy == null)
            require(UUID.fromString(invitedKeyId).run { version() == 4 && toString() == invitedKeyId })
        }
        require(requestedBy == null || full)
        if (forgettingOwner) throw SetupFailure(cloudText(R.string.cl_setup_remove_previous_owner))
        if (prefs.contains(slot(full))) throw SetupFailure(cloudText(R.string.cl_setup_remove_previous))
        if (full && !secureLock.isDeviceSecure)
            throw SetupFailure(cloudText(R.string.cl_setup_secure_lock))
        val id = invitedKeyId ?: UUID.randomUUID().toString()
        val name = cloudSshAlias(binding, "$purpose:$id")
        val keys = store()
        val pending = slot(full) + ".creating"
        val previous = prefs.getString(pending, null)
        // A stopped SSH-first enrollment can have a key but no published slot yet.
        val resume = invitedKeyId != null && previous == name && keys.containsAlias(name)
        if (!resume) {
            check(!keys.containsAlias(name))
            previous?.let { deleteAlias(it) }
            check(prefs.edit().putString(pending, name).commit())
        }
        try {
            if (!resume) {
                val spec = KeyGenParameterSpec.Builder(name, PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(DIGEST_SHA256)
                if (full) spec.setUserAuthenticationRequired(true).setUserAuthenticationParameters(900, AUTH)
                KeyPairGenerator.getInstance(KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                    initialize(spec.build())
                }.generateKeyPair()
            }
            val handle = keys.getKey(name, null) as PrivateKey
            val level = sshKeySecurity(checkedCloudKeyInfo(handle, name, purpose))
            val blob = publicBlob(keys.getCertificate(name).publicKey)
            val record = CloudKey(binding, id, purpose, Base64.getEncoder().encodeToString(blob), level, requestedBy = requestedBy,
                generatedHere = full && requestedBy == null)
            record.line()
            check(prefs.edit().remove(pending).putString(slot(full), Json.encodeToString(record)).commit())
            if (full) {
                admin = record
                hasAdmin = true
            } else {
                device = record
                saved = true
                verified = false
            }
            record
        } catch (error: Exception) {
            if (!resume) {
                keys.deleteEntry(name)
                if (prefs.getString(pending, null) == name) prefs.edit().remove(pending).commit()
            }
            if (error is SetupFailure || error is CancellationException) throw error
            throw SetupFailure(cloudText(R.string.cl_setup_save_failed))
        }
    }

    fun reuseOwner(source: CloudKey, target: Binding) {
        check(!hasAdmin && !forgettingOwner && !prefs.contains(slot(true)) && savedPair() == null)
        require(source.full && source.generatedHere && source.requestedBy == null)
        val original = source.originalBinding ?: if (source.homeAlias) source.binding.copy(root = HOME_LIBRARY) else source.binding
        val next = source.copy(binding = target, originalBinding = original, homeAlias = false)
        check(next.alias == source.alias)
        check(prefs.edit().putString(slot(true), Json.encodeToString(next)).commit())
        admin = next
        hasAdmin = true
    }

    fun resolveHome(key: CloudKey, plan: OwnerPlan): CloudKey {
        if (key.binding.root != HOME_LIBRARY) return key
        check(key == admin && key == restore(true) && key.full && pair == null)
        val resolved = plan.binding.destination().adminBinding()
        require(resolved.root == "${plan.home}/Library" && resolved.copy(root = HOME_LIBRARY) == key.binding)
        val next = key.copy(binding = resolved, homeAlias = true)
        check(next.alias == key.alias)
        check(prefs.edit().putString(slot(true), Json.encodeToString(next)).commit())
        admin = next
        return next
    }

    fun markVerified(key: CloudKey) {
        check(device == key && !key.full)
        check(prefs.edit().putString("verifiedDevice", key.id).commit())
        verified = true
    }

    suspend fun read(binding: Binding): SftpLibrary {
        val key = device?.takeIf { it.binding == binding && it.purpose == Mode.SFTP }
            ?: throw SetupFailure(cloudText(R.string.cl_setup_no_sftp))
        return login(key) { check(device == key) }
    }

    suspend fun verificationLogin(key: CloudKey, authorize: () -> Unit): SftpLibrary {
        check(!forgettingOwner && key == pendingAdministrator && key.full)
        authorize()
        return login(key) {
            authorize()
            check(!forgettingOwner && pendingAdministrator == key)
        }
    }

    suspend fun fullLogin(binding: Binding, authorize: () -> Unit): SftpLibrary {
        if (forgettingOwner) throw SetupFailure(cloudText(R.string.cl_setup_finish_removing))
        if (pendingAdministrator != null)
            throw SetupFailure(cloudText(R.string.cl_setup_verify_owner_first))
        val key = admin?.takeIf { it.full && it.binding == binding }
            ?: throw SetupFailure(cloudText(R.string.cl_setup_other_connection))
        authorize()
        return login(key) {
            authorize()
            check(!forgettingOwner && admin == key)
        }
    }

    /** Check the actual handle on first use and retry. The stored hardware label is for display. */
    suspend fun checkOwnerHardware(key: CloudKey) = withContext(Dispatchers.IO) {
        check(!forgettingOwner && key == admin && key == restore(true) && key.full &&
            (key.generatedHere || key.requestedBy != null))
        try {
            checkedHandle(key)
        } catch (error: SetupFailure) {
            throw error
        } catch (_: Exception) {
            throw SetupFailure(cloudText(R.string.cl_setup_verify_failed))
        }
    }

    /** Sign only the typed invitation response. The private handle stays in the vault. */
    suspend fun invitedReply(invitation: OwnerKeyInvitation, key: CloudKey, label: String,
                             authorize: () -> Unit): OwnerKeyReply = withContext(Dispatchers.IO) {
        fun current() {
            authorize()
            check(!forgettingOwner && key == admin && key == restore(true) && key.full &&
                key.generatedHere && key.requestedBy == null && key.binding == invitation.issuer.binding.destination().adminBinding())
        }
        current()
        checkOwnerHardware(key)
        invitation.checkFresh()
        invitation.request(signer(key, ::current), key.id, label).also {
            current()
            check(it.publicData == key.publicData)
        }
    }

    private fun checkedHandle(key: CloudKey): Pair<PrivateKey, ByteArray> {
        val keys = store()
        val handle = keys.getKey(key.alias, null) as PrivateKey
        checkedCloudKeyInfo(handle, key.alias, key.purpose)
        val actual = publicBlob(keys.getCertificate(key.alias).publicKey)
        check(Base64.getEncoder().encodeToString(actual) == key.publicData)
        return handle to actual
    }

    private fun signer(key: CloudKey, authorize: () -> Unit) =
        try {
            val (handle, actual) = checkedHandle(key)
            SshSigner(handle, actual, authorize)
        } catch (error: SetupFailure) {
            throw error
        } catch (_: Exception) {
            throw SetupFailure(cloudText(R.string.cl_setup_open_failed))
        }

    private suspend fun login(key: CloudKey, authorize: () -> Unit) = withContext(Dispatchers.IO) {
        val signer = signer(key, authorize)
        with(key.binding) { SftpLibrary(host, port, account, root, fingerprint, "", signer = signer) }
    }

    private fun deleteAlias(alias: String) {
        require(alias.matches(Regex("doxa[.]ssh[.][A-Za-z0-9_-]{43}")))
        store().apply { if (containsAlias(alias)) deleteEntry(alias) }
    }

    /** Block both signers before closing sessions. Keep public bindings for exact retries. */
    fun beginOwnerForget() {
        check(prefs.edit().putBoolean(OWNER_FORGET, true).commit())
        forgettingOwner = true
    }

    suspend fun clear(full: Boolean = false) = withContext(Dispatchers.IO) {
        val key = if (full) admin else device ?: runCatching {
            // A retired standalone key cannot be used or exported, but its local alias still belongs to this slot.
            prefs.getString(slot(false), null)?.let { Json.decodeFromString<CloudKey>(it) }
                ?.takeIf { it.purpose == Mode.RESTRICTED && UUID.fromString(it.id).toString() == it.id }
        }.getOrNull()
        if (full) {
            if (!forgettingOwner) beginOwnerForget()
            savedPair()?.let { saved ->
                check(key != null && saved.matches(key, saved.companion))
                ownerKeys.eraseCompanion(saved.companion)
            }
        }
        key?.let { if (!full || !context.keyUsedElsewhere(it)) deleteAlias(it.alias) }
        val pending = slot(full) + ".creating"
        prefs.getString(pending, null)?.let { deleteAlias(it) }
        val edit = prefs.edit().remove(slot(full)).remove(pending)
        if (full) edit.remove("verifiedAdministrator").remove(OWNER_PAIR).remove(OWNER_FORGET)
        if (!full) {
            prefs.getString("sshAlias", null)?.let { deleteAlias(it) }
            edit.remove("sshAlias").remove("sshNamespace").remove("sshPublic").remove("verifiedDevice")
        }
        check(edit.commit())
        if (full) {
            admin = null
            pair = null
            forgettingOwner = false
            hasAdmin = false
        } else {
            device = null
            saved = false
            legacy = false
            verified = false
        }
    }
}
