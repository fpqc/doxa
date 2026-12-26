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
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Only the public SSH blob and alias are kept outside AndroidKeyStore. */
internal class CloudVault(context: Context) {
    private val prefs = context.getSharedPreferences("cloud_library_v3", Context.MODE_PRIVATE)
    private val namespace = context.noBackupFilesDir.absolutePath
    private fun alias(binding: Binding): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((namespace + Json.encodeToString(binding)).encodeToByteArray())
        return "doxa.ssh." + Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    var saved by mutableStateOf(prefs.contains("sshAlias"))
        private set

    suspend fun save(binding: Binding, identity: ImportedIdentity) = withContext(Dispatchers.IO) {
        // Profile changes and alternate logins must never overwrite a saved key.
        check(!prefs.contains("sshAlias"))
        val name = alias(binding)
        val policy = KeyProtection.Builder(PURPOSE_SIGN)
            .setDigests(DIGEST_SHA256, DIGEST_SHA512)
            .setUserAuthenticationRequired(false)
        if (identity.key.algorithm == "RSA") policy.setSignaturePaddings(SIGNATURE_PADDING_RSA_PKCS1)
        val keys = store()
        // Record the alias first so even an interrupted import can be cleared.
        check(prefs.edit().putString("sshAlias", name)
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
        val name = alias(binding)
        if (name != prefs.getString("sshAlias", null))
            throw SetupFailure("No saved key for this connection. Choose your SSH private key again.")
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
            check(prefs.edit().remove("sshAlias").remove("sshPublic").commit())
            saved = false
        } catch (_: Exception) {
            throw SetupFailure("Could not clear the saved SSH key. Try again in Cloud Library settings.")
        }
    }
}
