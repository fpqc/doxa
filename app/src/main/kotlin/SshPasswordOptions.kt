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
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.coroutines.*

internal fun CloudKey.canInstallFromPassword(target: SftpDestination) =
    full && generatedHere && requestedBy == null && target.fingerprint != null && binding == target.adminBinding()

/** Use a password once. Do not promote an imported key or a QR candidate through this path. */
internal suspend fun CloudVault.provisionAdministrator(
    target: SftpDestination, password: String, guard: () -> Unit,
) {
    require(password.isNotEmpty() && target.fingerprint != null)
    guard()
    val binding = target.adminBinding()
    val key = admin ?: generate(binding, Mode.SHELL)
    if (!key.canInstallFromPassword(target))
        throw SetupFailure("Use the original SSH account and a Full-access key generated on this phone.")
    val checked = {
        guard()
        if (admin != key) throw SetupFailure("The saved key changed. Reopen SSH setup before trying again.")
    }
    withContext(Dispatchers.IO) {
        checked()
        target.client(password, null).installFullAccessKey(key.id, key.publicData, key.fingerprint, true, true, checked)
        try {
            checked()
            fullLogin(binding, checked).verifyFullAccessKey()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw SetupFailure("The public line was added, but this key couldn’t sign in and run a command. Keep password access and check authorized_keys. Retry with the same key.")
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
    var confirm by remember { mutableStateOf(false) }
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
    if (allowInstall) OutlinedButton({ confirm = true }, enabled = enabled && hasPassword) {
        Text("Add a Full-access key…")
    }
    if (confirm && allowInstall) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Add a Full-access key?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${target.user}@${target.host}:${target.port}")
                Text("Use this password to add this phone’s public key to ~/.ssh/authorized_keys. Doxa can create the folder and file if missing. It will test a new key-only login. Password login stays enabled.")
                Text("This grants shell access to private data and other keys. Only continue if you control this account, it uses this file and nobody else is editing SSH keys.")
            }
        },
        confirmButton = { TextButton({ confirm = false; onInstall() }, enabled = enabled && hasPassword) { Text("Add and verify") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
    )
}
