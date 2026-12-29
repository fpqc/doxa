package io.github.fpqc.doxa

import android.content.Context
import android.security.keystore.KeyProperties.*
import android.security.keystore.KeyProtection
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
            else -> throw SetupFailure("Choose an RSA or P-256 SSH key.")
        }
    }
    return data.toByteArray()
}

private fun validateCommandPath(value: String) {
    if (value.length !in 2..4096 || !value.startsWith('/') ||
        value.drop(1).split('/').any { it == "." || it == ".." || !it.matches(Regex("[a-zA-Z0-9._-]+")) })
        throw SetupFailure("Use an absolute Cloud Librarian path and folder with letters, digits, dots, underscores or hyphens.")
}

@Serializable
internal data class CloudKey(
    val binding: Binding, val id: String, val purpose: Mode, val publicData: String,
    val hardware: String, val launcher: String? = null,
    // Only the second-phone flow uses this tag. Existing manual keys keep their original line.
    val requestedBy: String? = null,
    val generatedHere: Boolean = false,
) {
    // SHELL is for administration only. Never use its identity in a provider.
    val full get() = purpose == Mode.SHELL
    val alias get() = cloudSshAlias(binding, "$purpose:$id")
    val fingerprint get() = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(
        MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(publicData)))

    fun line(): String {
        require(UUID.fromString(id).toString() == id)
        val blob = Base64.getDecoder().decode(publicData)
        require(Base64.getEncoder().encodeToString(blob) == publicData)
        val algo = if (blob.size == 104 && blob.copyOfRange(4, 4 + EC.length).decodeToString() == EC) EC
            else if (full && blob.size in 64..4096 && blob.copyOfRange(4, 11).decodeToString() == RSA) RSA
            else throw SetupFailure("Invalid public key. Forget this key and generate a new one.")
        val suffix = when (purpose) {
            Mode.SHELL -> ""
            Mode.SFTP -> ",command=\"internal-sftp\""
            Mode.RESTRICTED -> {
                val path = requireNotNull(launcher)
                validateCommandPath(path)
                validateCommandPath(binding.root)
                require(path.endsWith("/doxa-remote"))
                ",command=\"$path --root ${binding.root}\""
            }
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
        if (line.length >= 8192) throw SetupFailure("SSH entry too long. Use a shorter library path.")
        return line
    }
}

internal class CloudVault(context: Context) {
    private val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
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

    private var verifiedAdmin by mutableStateOf(prefs.getString("verifiedAdministrator", null))
    val pendingAdministrator get() = admin?.takeIf { it.requestedBy != null && it.id != verifiedAdmin }

    suspend fun generate(binding: Binding, purpose: Mode, launcher: String? = null,
                         imported: ImportedIdentity? = null, requestedBy: String? = null): CloudKey = withContext(Dispatchers.IO) {
        val full = purpose == Mode.SHELL
        require(requestedBy == null || (full && imported == null && launcher == null))
        require(imported == null || full)
        if (prefs.contains(slot(full))) throw SetupFailure("Forget the previous key before generating a replacement.")
        if (full && !secureLock.isDeviceSecure)
            throw SetupFailure("Set a secure screen lock before saving a Full-access key.")
        val id = UUID.randomUUID().toString()
        val name = cloudSshAlias(binding, "$purpose:$id")
        val keys = store()
        check(!keys.containsAlias(name))
        val pending = slot(full) + ".creating"
        prefs.getString(pending, null)?.let { deleteAlias(it) }
        check(prefs.edit().putString(pending, name).commit())
        try {
            if (imported == null) {
                val spec = KeyGenParameterSpec.Builder(name, PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(DIGEST_SHA256)
                if (full) spec.setUserAuthenticationRequired(true).setUserAuthenticationParameters(900, AUTH)
                KeyPairGenerator.getInstance(KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                    initialize(spec.build())
                }.generateKeyPair()
            } else {
                val spec = KeyProtection.Builder(PURPOSE_SIGN).setDigests(DIGEST_SHA256, DIGEST_SHA512)
                    .setUserAuthenticationRequired(true).setUserAuthenticationParameters(900, AUTH)
                if (imported.key.algorithm == "RSA") spec.setSignaturePaddings(SIGNATURE_PADDING_RSA_PKCS1)
                keys.setEntry(name, KeyStore.PrivateKeyEntry(imported.key, arrayOf(imported.certificate)), spec.build())
            }
            val handle = keys.getKey(name, null) as PrivateKey
            check(handle.encoded == null)
            val info = KeyFactory.getInstance(handle.algorithm, "AndroidKeyStore").getKeySpec(handle, KeyInfo::class.java)
            check(info.isUserAuthenticationRequired == full)
            val level = when (info.securityLevel) {
                SECURITY_LEVEL_STRONGBOX -> "StrongBox"
                SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> "Hardware-backed"
                SECURITY_LEVEL_SOFTWARE -> "Software"
                else -> "Security level unknown"
            }
            val blob = publicBlob(keys.getCertificate(name).publicKey)
            val record = CloudKey(binding, id, purpose, Base64.getEncoder().encodeToString(blob), level, launcher, requestedBy,
                generatedHere = full && imported == null && requestedBy == null)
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
            keys.deleteEntry(name)
            if (error is SetupFailure || error is CancellationException) throw error
            throw SetupFailure("Android couldn’t save the key. Check your screen lock and try generating a new key.")
        }
    }

    fun markVerified(key: CloudKey) {
        check(device == key && !key.full)
        check(prefs.edit().putString("verifiedDevice", key.id).commit())
        verified = true
    }

    suspend fun read(binding: Binding): SftpLibrary {
        val key = device?.takeIf { it.binding == binding && !it.full }
            ?: throw SetupFailure("No matching device key. Set up device access in Cloud Library.")
        return login(key) { check(device == key) }
    }

    fun markAdministratorVerified(key: CloudKey) {
        check(key == pendingAdministrator && restore(true) == key)
        check(prefs.edit().putString("verifiedAdministrator", key.id).commit())
        verifiedAdmin = key.id
    }

    suspend fun verificationLogin(key: CloudKey, authorize: () -> Unit): SftpLibrary {
        check(key == pendingAdministrator && key.full)
        authorize()
        return login(key) {
            authorize()
            check(pendingAdministrator == key)
        }
    }

    suspend fun fullLogin(binding: Binding, authorize: () -> Unit): SftpLibrary {
        if (pendingAdministrator != null)
            throw SetupFailure("Open Manage access → Add an administrator and verify this phone’s Full-access key first.")
        val key = admin?.takeIf { it.full && it.binding == binding }
            ?: throw SetupFailure("This Full-access key belongs to a different connection. Check the server and folder.")
        authorize()
        return login(key, authorize)
    }

    private suspend fun login(key: CloudKey, authorize: () -> Unit) = withContext(Dispatchers.IO) {
        val signer = try {
            val keys = store()
            val handle = keys.getKey(key.alias, null) as PrivateKey
            val actual = publicBlob(keys.getCertificate(key.alias).publicKey)
            check(Base64.getEncoder().encodeToString(actual) == key.publicData)
            SshSigner(handle, actual, authorize)
        } catch (_: Exception) {
            throw SetupFailure("Android can’t open this key. Forget it in Cloud Library and enroll a replacement.")
        }
        with(key.binding) { SftpLibrary(host, port, account, root, fingerprint, "", signer = signer) }
    }

    private fun deleteAlias(alias: String) {
        require(alias.matches(Regex("doxa[.]ssh[.][A-Za-z0-9_-]{43}")))
        store().deleteEntry(alias)
    }

    suspend fun clear(full: Boolean = false) = withContext(Dispatchers.IO) {
        val key = if (full) admin else device
        key?.let { deleteAlias(it.alias) }
        val pending = slot(full) + ".creating"
        prefs.getString(pending, null)?.let { deleteAlias(it) }
        val edit = prefs.edit().remove(slot(full)).remove(pending)
        if (full) edit.remove("verifiedAdministrator")
        if (!full) {
            prefs.getString("sshAlias", null)?.let { deleteAlias(it) }
            edit.remove("sshAlias").remove("sshNamespace").remove("sshPublic").remove("verifiedDevice")
        }
        check(edit.commit())
        if (full) {
            admin = null
            verifiedAdmin = null
            hasAdmin = false
        } else {
            device = null
            saved = false
            legacy = false
            verified = false
        }
    }
}
