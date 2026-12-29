package io.github.fpqc.doxa

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.cloudlibrary.v3.OwnerPlan
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerBootstrap
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerStatus
import kotlinx.coroutines.CancellationException

internal fun validRecoveryLabel(label: String) = label.isNotBlank() && label.none(Char::isISOControl) &&
    runCatching { label.encodeToByteArray(throwOnInvalidSequence = true).size <= 64 }.getOrDefault(false)

/** A retry always uses the public key, grant and name recorded before the first remote write. */
internal suspend fun OwnerBootstrap.recoverPhone(
    status: OwnerStatus, link: CloudEnrollment, label: String, confirmed: Boolean, enableLinks: Boolean,
    authorize: () -> Unit, pair: (OwnerDevice) -> Unit,
) {
    if (!confirmed || !status.gated || status.revision % 2L != 0L || !validRecoveryLabel(label))
        throw SetupFailure("Review the active library and device name before confirming recovery.")
    authorize()
    val device = link.recoveryDevice(status, label)
    // Check that the restricted alias still exists before publishing its public key.
    link.owner()
    authorize()
    pair(device)
    try {
        val current = if (enableLinks) this.enableLinks(status, approved = true, exclusive = true) else status
        authorize()
        recover(current, device, label, approved = true)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val hint = when {
            e is SetupFailure && e.reason == "DENIED" && !enableLinks ->
                "If QR invitations were never enabled, enable them during recovery to create the managed key section."
            e is SetupFailure && e.reason == "CONFLICT" ->
                "Check the Doxa section of authorized_keys and the saved device grant before retrying."
            e is SetupFailure && !e.reason.matches(Regex("[A-Z_]+")) -> e.reason
            else -> "Check the connection and the managed section of authorized_keys."
        }
        throw SetupFailure("Recovery is unconfirmed. $hint Retry SSH setup with the saved Owner key and the same device.")
    }
}

@Composable
internal fun OwnerRecoveryDialog(sftp: LibrarySftp, request: OwnerPlan) {
    val pending = sftp.enrollment.recoveryLabel
    val available = sftp.signedInWithOwnerKey
    var name by remember(request) { mutableStateOf(pending.orEmpty()) }
    var confirmed by remember(request) { mutableStateOf(false) }
    var enableLinks by remember(request) { mutableStateOf(false) }
    val valid = validRecoveryLabel(name.trim())
    val dismiss = { if (!sftp.busy) sftp.cancelRequest() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (pending == null) "Recover owner access" else "Resume owner recovery") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                with(request.binding) {
                    Text("$account@$host:$port$root")
                    Text("Library $libraryId", style = MaterialTheme.typography.bodySmall)
                }
                Text("Owner profile ${request.profileId}", style = MaterialTheme.typography.bodySmall)
                if (pending == null) {
                    Text("Still have a linked phone? Use Link devices to scan its invitation instead.")
                }
                if (!available) {
                    Text("Recovery requires a saved Owner key. Return to SSH setup and sign in with an Owner key installed on this account.")
                } else {
                    Text("Recover this profile with a restricted reading key for this phone. Books and reading history stay in place. Lost devices keep access until you revoke them.")
                    if (pending == null) {
                        OutlinedTextField(name, { name = it }, enabled = !sftp.busy, singleLine = true,
                            label = { Text("Device name") }, isError = name.isNotEmpty() && !valid,
                            supportingText = { if (name.isNotEmpty() && !valid) Text("Use 1–64 UTF-8 bytes without control characters.") })
                    } else {
                        Text("Device $pending")
                        Text(sftp.enrollment.device?.fingerprint.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                    Row {
                        Checkbox(enableLinks, { enableLinks = it }, enabled = !sftp.busy)
                        Text("Enable QR invitations if needed. Select this if the account has never had a Doxa key section.")
                    }
                    Row {
                        Checkbox(confirmed, { confirmed = it }, enabled = !sftp.busy)
                        Text("I control this account, have stopped other key editors and approve adding this device to the Doxa section of ~/.ssh/authorized_keys.")
                    }
                }
            }
        },
        confirmButton = {
            if (available) TextButton({
                sftp.approveRemote(request, confirmed, enableLinks, name.trim())
            }, enabled = confirmed && valid && !sftp.busy) {
                Text(if (pending == null) "Recover access" else "Resume recovery")
            }
        },
        dismissButton = { TextButton(dismiss, enabled = !sftp.busy) { Text("Cancel") } },
    )
}
