package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal fun readSftpKey(input: InputStream): ByteArray {
    val buffer = ByteArray(128 * 1024 + 1)
    try {
        var size = 0
        while (size < buffer.size) {
            val n = input.read(buffer, size, buffer.size - size)
            if (n < 0) break
            require(n > 0)
            size += n
        }
        require(size in 1 until buffer.size)
        return buffer.copyOf(size)
    } finally { buffer.fill(0) }
}

internal fun Context.readSftpKey(uri: Uri): ByteArray {
    require(uri.scheme == "content")
    return requireNotNull(contentResolver.openInputStream(uri)).use(::readSftpKey)
}

internal fun sftpFileDigest(bytes: ByteArray): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))

// Only the picker reference and its verified scope survive. Never serialize an Activity or a secret.
@Serializable
internal data class PersonalFile(
    val binding: Binding, val uri: String, val digest: String, val encrypted: Boolean, val releaseGrant: Boolean,
) {
    fun matches(state: ConnectionState?) = state != null && state.mode == Mode.SFTP && state.rootId == null &&
        state.readerRole == null && state.binding == binding

    val passwordId get() = "Doxa SFTP " + cloudSshAlias(binding, "file:$digest")

    fun accepts(bytes: ByteArray) = digest == sftpFileDigest(bytes)

    fun checkedPassphrase(id: String?, password: String?): String {
        if (!encrypted || id != passwordId || password.isNullOrEmpty())
            throw SetupFailure(cloudText(R.string.cl_setup_file_retry))
        return password
    }

    suspend fun passphrase(activity: Activity?): String {
        if (!encrypted) return ""
        val context = activity ?: throw SetupFailure(cloudText(R.string.cl_setup_file_retry))
        val option = GetPasswordOption(allowedUserIds = setOf(passwordId), isAutoSelectAllowed = false)
        val reply = CredentialManager.create(context).getCredential(context, GetCredentialRequest(listOf(option)))
        val password = reply.credential as? PasswordCredential
        return checkedPassphrase(password?.id, password?.password)
    }
}

internal suspend fun retainPersonalFile(
    take: () -> Unit, savePassword: suspend () -> Unit, savePreference: () -> Unit, rollback: () -> Unit,
) {
    take()
    try {
        savePassword()
        savePreference()
    } catch (failure: Throwable) {
        rollback()
        throw failure
    }
}

internal class PersonalSftpFiles(private val context: Context) {
    private val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
    private val slot = "personalSftpFile"
    private val resolver get() = context.contentResolver
    var saved by mutableStateOf(prefs.getString(slot, null)?.let {
        runCatching { Json.decodeFromString<PersonalFile>(it) }.getOrNull()
    })
        private set

    private fun release(file: PersonalFile) {
        if (file.releaseGrant) runCatching {
            resolver.releasePersistableUriPermission(Uri.parse(file.uri), FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun clear() {
        val old = saved ?: return
        check(prefs.edit().remove(slot).commit())
        saved = null
        release(old)
    }

    suspend fun remember(activity: Activity, state: ConnectionState, uri: Uri, digest: String, passphrase: String) {
        val previous = saved
        val owns = if (previous?.uri == uri.toString()) previous.releaseGrant
            else resolver.persistedUriPermissions.none { it.uri == uri && it.isReadPermission }
        val file = PersonalFile(state.binding, uri.toString(), digest, passphrase.isNotEmpty(), owns)
        require(file.matches(state) && uri.scheme == "content")
        try {
            retainPersonalFile(
                take = { resolver.takePersistableUriPermission(uri, FLAG_GRANT_READ_URI_PERMISSION) },
                savePassword = {
                    if (file.encrypted) CredentialManager.create(activity).createCredential(activity,
                        CreatePasswordRequest(id = file.passwordId, password = passphrase, isAutoSelectAllowed = false))
                },
                savePreference = {
                    check(prefs.edit().putString(slot, Json.encodeToString(file)).commit())
                    saved = file
                },
                rollback = { if (previous?.uri != file.uri) release(file) },
            )
            if (previous != null && previous.uri != file.uri) release(previous)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw SetupFailure(cloudText(R.string.cl_setup_file_retry))
        }
    }

    suspend fun login(activity: Activity?, state: ConnectionState) = try {
        val file = requireNotNull(saved)
        require(file.matches(state))
        val secret = file.passphrase(activity)
        val bytes = withContext(Dispatchers.IO) { context.readSftpKey(Uri.parse(file.uri)) }
        try {
            require(file == saved && file.accepts(bytes))
            with(file.binding) {
                SftpDestination(host, port, account, root, fingerprint).setupKeyLogin(bytes, secret) {
                    check(saved == file)
                }
            }
        } finally { bytes.fill(0) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        throw SetupFailure(cloudText(R.string.cl_setup_file_retry))
    }
}
