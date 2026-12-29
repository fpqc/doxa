package io.github.fpqc.doxa

import android.app.Activity
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import kotlinx.coroutines.CancellationException

/** Explicit password actions only. Keep SSH keys and their import passphrases out of this flow. */
internal object AndroidSshPasswords {
    private val pin = Regex("SHA256:[A-Za-z0-9+/]{42}[AEIMQUYcgkosw048]")

    // Android associates passwords with the app. Include the entire pinned SSH account in the
    // provider's visible ID so similarly named servers and replacement host keys stay distinct.
    private fun accountId(target: SftpDestination): String = with(target) {
        fun safe(value: String) = value.isNotEmpty() && value.none {
            it.isWhitespace() || it.isISOControl() || it.category == CharCategory.FORMAT ||
                it.category == CharCategory.SURROGATE
        }
        if (!safe(user) || !safe(host) || '/' in host || '@' in host || port !in 1..65535 ||
            fingerprint == null || !pin.matches(fingerprint))
            throw SetupFailure("Check the SSH server, username and host fingerprint before using Android passwords.")
        val address = if (':' in host) "[$host]" else host
        "Doxa SSH $user@$address:$port $fingerprint"
    }

    suspend fun fill(activity: Activity, target: SftpDestination): String = fill(target) { request ->
        CredentialManager.create(activity).getCredential(activity, request).credential
    }

    internal suspend fun fill(target: SftpDestination, get: suspend (GetCredentialRequest) -> Credential): String {
        val id = accountId(target)
        val result = try {
            val password = GetPasswordOption(allowedUserIds = setOf(id), isAutoSelectAllowed = false)
            get(GetCredentialRequest(listOf(password)))
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            throw SetupFailure("Password selection canceled. Your entry is unchanged.")
        } catch (_: NoCredentialException) {
            throw SetupFailure("No saved password found for this SSH account and host key. Enter it manually.")
        } catch (_: Exception) {
            throw SetupFailure("Android couldn’t fill the password. Check your password manager or enter it manually.")
        }
        // A provider can ignore the requested ID filter. Never substitute a different account.
        if (result !is PasswordCredential || result.id != id || result.password.isEmpty())
            throw SetupFailure("The selected login doesn’t match this SSH account and host key. Enter the password manually.")
        return result.password
    }

    /** Called only after a successful password sign-in, when the user asked to save this attempt. */
    suspend fun save(activity: Activity, target: SftpDestination, password: String): Unit =
        save(target, password) { request ->
            CredentialManager.create(activity).createCredential(activity, request)
        }

    internal suspend fun save(
        target: SftpDestination, password: String, create: suspend (CreatePasswordRequest) -> Unit,
    ) {
        val id = accountId(target)
        if (password.isEmpty()) throw SetupFailure("There’s no SSH password to save.")
        try {
            create(CreatePasswordRequest(id = id, password = password, isAutoSelectAllowed = false))
        } catch (e: CancellationException) {
            throw e
        } catch (_: CreateCredentialCancellationException) {
            throw SetupFailure("Signed in. Saving the password was canceled.")
        } catch (_: Exception) {
            throw SetupFailure("Signed in, but Android couldn’t save the password. Check your password manager settings.")
        }
    }
}
