package io.github.fpqc.doxa

import android.content.Context
import android.security.keystore.KeyProperties.*
import android.security.keystore.KeyProtection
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

/** Only public SSH data and lookup identifiers are persisted outside AndroidKeyStore. */
internal class CloudVault(context: Context) {
    private val prefs = context.getSharedPreferences("cloud_library_v3", Context.MODE_PRIVATE)
    private val legacyNamespace by lazy { context.noBackupFilesDir.absolutePath }
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    var saved by mutableStateOf(prefs.contains("sshAlias"))
        private set

    suspend fun save(binding: Binding, identity: ImportedIdentity) = withContext(Dispatchers.IO) {
        // Profile changes and alternate logins must never overwrite a saved key.
        check(!prefs.contains("sshAlias"))
        val namespace = UUID.randomUUID().toString()
        val name = cloudSshAlias(binding, namespace)
        val policy = KeyProtection.Builder(PURPOSE_SIGN)
            .setDigests(DIGEST_SHA256, DIGEST_SHA512)
            .setUserAuthenticationRequired(false)
        if (identity.key.algorithm == "RSA") policy.setSignaturePaddings(SIGNATURE_PADDING_RSA_PKCS1)
        val keys = store()
        // Record the alias first so even an interrupted import can be cleared.
        check(prefs.edit().putString("sshAlias", name).putString("sshNamespace", namespace)
            .putString("sshPublic", Base64.getEncoder().encodeToString(identity.blob)).commit())
        saved = true
        try {
            keys.setEntry(name, KeyStore.PrivateKeyEntry(identity.key, arrayOf(identity.certificate)), policy.build())
            check(handle(keys, name).encoded == null)
        } catch (e: Exception) {
            clear()
            throw e
        }
    }

    private fun handle(keys: KeyStore, name: String) = keys.getKey(name, null) as PrivateKey

    suspend fun read(binding: Binding): SftpLibrary = withContext(Dispatchers.IO) {
        // Only pre-namespace imports depend on the old absolute path. Never
        // trust a stored alias on its own or retry a mismatch with another scope.
        val name = try {
            val namespace = prefs.getString("sshNamespace", null)?.also {
                require(UUID.fromString(it).toString() == it)
            } ?: legacyNamespace
            cloudSshAlias(binding, namespace).takeIf { it == prefs.getString("sshAlias", null) }
        } catch (_: Exception) {
            null
        } ?: throw SetupFailure("No saved key for this connection. Choose your SSH private key again.")
        val signer = try {
            SshSigner(handle(store(), name), Base64.getDecoder().decode(requireNotNull(prefs.getString("sshPublic", null))))
        } catch (_: Exception) {
            throw SetupFailure("Android couldn't open the saved SSH key. Delete the saved key and choose the private key again.")
        }
        with(binding) { SftpLibrary(host, port, account, root, fingerprint, "", signer = signer) }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        val name = prefs.getString("sshAlias", null) ?: return@withContext
        try {
            require(name.startsWith("doxa.ssh."))
            store().deleteEntry(name)
            check(prefs.edit().remove("sshAlias").remove("sshNamespace").remove("sshPublic").commit())
            saved = false
        } catch (_: Exception) {
            throw SetupFailure("Could not clear the saved SSH key. Try again in Cloud Library settings.")
        }
    }
}
