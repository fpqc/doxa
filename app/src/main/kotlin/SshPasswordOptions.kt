package io.github.fpqc.doxa

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.importSshIdentity
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.coroutines.*
import java.util.Base64

internal fun CloudKey.canInstallFromSetup(target: SftpDestination) =
    full && generatedHere && requestedBy == null && target.fingerprint != null && binding == target.adminBinding()

/** A selected or pasted key authorizes this session only. Never put it in Android Keystore. */
internal suspend fun SftpDestination.setupKeyLogin(
    bytes: ByteArray, passphrase: String, guard: () -> Unit,
): SftpLibrary = parseSetupLogin(bytes, passphrase, guard).login

private class SetupLogin(val login: SftpLibrary, val publicData: String)

private suspend fun SftpDestination.parseSetupLogin(
    bytes: ByteArray, passphrase: String, guard: () -> Unit,
): SetupLogin = withContext(Dispatchers.IO) {
    require(fingerprint != null)
    if (bytes.size !in 1..128 * 1024) throw SetupFailure("Choose a readable SSH private key up to 128 KiB.")
    guard()
    val identity = importSshIdentity(bytes, passphrase) ?: throw SetupFailure("Choose an RSA or P-256 setup key.")
    guard()
    val login = SftpLibrary(host, port, user, folder, fingerprint, "", signer = SshSigner(identity.key, identity.blob, guard))
    SetupLogin(login, Base64.getEncoder().encodeToString(identity.blob))
}

/** Install a distinct phone-generated key with one temporary password or key login. */
internal suspend fun CloudVault.provisionAdministrator(
    target: SftpDestination, secret: String, guard: () -> Unit, bundle: HelperBundle, setupKey: ByteArray? = null,
): VerifiedSetupKey? {
    require((setupKey != null || secret.isNotEmpty()) && target.fingerprint != null)
    guard()
    val temporary = setupKey?.let { target.parseSetupLogin(it, secret, guard) }
    val bootstrap = temporary?.login ?: target.client(secret, null)
    val binding = target.adminBinding()
    val key = admin ?: generate(binding, Mode.SHELL)
    if (!key.canInstallFromSetup(target))
        throw SetupFailure("Use the original SSH account and an Owner key generated on this phone.")
    checkOwnerHardware(key)
    val checked = {
        guard()
        if (admin != key) throw SetupFailure("The saved key changed. Reopen SSH setup before trying again.")
    }
    return withContext(Dispatchers.IO) {
        checked()
        bootstrap.installFullAccessKey(key.id, key.publicData, key.fingerprint, confirmed = true, exclusive = true,
            bundle = bundle, installApproved = true, guard = checked)
        VerifiedSetupKey.afterLogin(target, key, temporary?.publicData) {
            try {
                checked()
                fullLogin(binding, checked).verifyFullAccessKey()
                checked()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                throw SetupFailure("The public line was added, but this key couldn’t sign in and run a command. Keep the original login and check authorized_keys. Retry with the same key.")
            }
        }
    }
}

internal suspend fun saveSshPassword(activity: Activity, target: SftpDestination, password: String) {
    if (activity.isFinishing || activity.isDestroyed) return
    try {
        AndroidSshPasswords.save(activity, target, password)
    } catch (e: SetupFailure) {
        // A cancelled password-manager prompt doesn't invalidate the SSH session.
        Toast.makeText(activity, e.reason, Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun SshPasswordOptions(
    activity: Activity, target: SftpDestination, ready: Boolean, hasPassword: Boolean,
    allowInstall: Boolean, save: Boolean, setSave: (Boolean) -> Unit,
    fill: (String) -> Unit, onInstall: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val enabled = ready && !reading
    Text("Your Android password manager can save this login. Doxa doesn’t store the password.",
        style = MaterialTheme.typography.bodySmall)
    TextButton({
        reading = true
        error = null
        scope.launch {
            try {
                val value = AndroidSshPasswords.fill(activity, target)
                ensureActive()
                fill(value)
            } catch (e: SetupFailure) {
                error = e.reason
            } finally { reading = false }
        }
    }, enabled = enabled) { Text("Fill with Android") }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Row(Modifier.fillMaxWidth().toggleable(value = save, enabled = enabled, role = Role.Checkbox, onValueChange = setSave),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(save, null, enabled = enabled)
        Text("Offer to save with Android after sign-in", Modifier.padding(start = 8.dp))
    }
    Text("For internet-facing servers, we strongly recommend disabling password login in sshd after you verify key access and a backup login.",
        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    if (allowInstall) AddOwnerKey(target, enabled && hasPassword, usingKey = false, onInstall = onInstall)
}

@Composable
internal fun AddOwnerKey(target: SftpDestination, enabled: Boolean, usingKey: Boolean, onInstall: () -> Unit) {
    var confirm by remember(target, usingKey) { mutableStateOf(false) }
    OutlinedButton({ confirm = true }, enabled = enabled) {
        Text("Add an Owner key…")
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Add an Owner key?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${target.user}@${target.host}:${target.port}")
                if (usingKey) Text("Android generates a new hardware-backed Owner key. Doxa uses your setup key once to register the public key on the server. After verification, you can keep the setup key authorized or remove its public entry from this account.")
                else Text("Use this password once to add this phone’s hardware-backed Owner key. Password login stays enabled.")
                KeyHelperConsent()
                Text("Doxa will add the public key to ~/.ssh/authorized_keys, creating the folder and file if needed, then test a separate login with the new key.")
                Text("This grants shell access to private data and other keys. Only continue if you control this account, it uses this file and nobody else is editing SSH keys.")
            }
        },
        confirmButton = { TextButton({ confirm = false; onInstall() }, enabled = enabled) { Text("Add and verify") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
    )
}
