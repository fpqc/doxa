package io.github.fpqc.doxa

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.fpqc.doxa.cloudlibrary.v4.LibraryUser
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerGrant
import java.text.DateFormat
import java.util.Date

@Composable
internal fun UserAccessEntry(sftp: LibrarySftp) {
    val users = sftp.users
    val activity = LocalActivity.current ?: return
    val enabled = !sftp.busy && !sftp.client.working && !users.busy
    val reader = sftp.remote.readerRole != null
    users.standaloneDevice?.let {
        Text(if (reader) sftp.readers.request?.label ?: "Reader key" else "Device key",
            style = MaterialTheme.typography.titleMedium)
        Text(it.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        DeviceKeySecurity(it, ownerProfile = !reader)
    }
    if (users.canManage) {
        TextButton({ users.open(activity, users = true) }, enabled = enabled) { Text("Users") }
    }
    if (users.canListOwn) {
        TextButton({ users.open(activity, users = false) }, enabled = enabled) { Text("My devices") }
    }
}

@Composable
internal fun UserAccessDialog(panel: LibraryUsers) {
    val activity = LocalActivity.current ?: return
    val roster = panel.roster
    var person by remember(roster) { mutableStateOf<LibraryUser?>(null) }
    var devices by remember(roster) { mutableStateOf(!panel.admin) }
    var changing by remember(roster) { mutableStateOf(false) }
    var confirm by remember(roster) { mutableStateOf<UserChange?>(null) }
    var revoke by remember(roster) { mutableStateOf<OwnerGrant?>(null) }
    var discard by remember(roster) { mutableStateOf(false) }
    val back = {
        when {
            revoke != null -> revoke = null
            discard -> discard = false
            confirm != null -> confirm = null
            devices && panel.admin -> devices = false
            changing -> changing = false
            else -> person = null
        }
    }
    val nested = person != null || confirm != null || revoke != null || discard
    val close = { if (!panel.busy) { if (nested) back() else panel.close() } }
    val title = when {
        revoke != null -> "Revoke this device?"
        discard -> "Forget the local retry?"
        confirm != null -> if (confirm?.role == null) "Revoke access?" else "Change permission?"
        !panel.admin -> "My devices"
        devices -> "Devices"
        changing -> "Change permission"
        else -> person?.name() ?: "Users"
    }
    AlertDialog(
        onDismissRequest = close,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(title) },
        text = {
            key(title, person, roster) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (panel.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    panel.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    val user = person
                    val device = revoke
                    val change = confirm
                    when {
                        roster == null -> Unit
                        device != null -> {
                            DeviceDetails(device, false)
                            Text("Only this device loses library access. Existing downloads remain. Other linked devices keep access.")
                            if (device.isOwner) Text("Any Owner key still grants SSH access. Remove its public line separately to retire this phone.")
                            DangerButton("Revoke device") { panel.revoke(activity, device) }
                        }
                        discard -> {
                            Text("This clears the retry on this phone. It cannot undo a change on the server. Check the current permission before making another change.")
                            TextButton({ panel.discard(activity, requireNotNull(roster.pending)) }) { Text("Forget local retry") }
                        }
                        change != null -> ConfirmUserChange(change, panel, activity)
                        devices -> {
                            user?.let { Text(it.name(), style = MaterialTheme.typography.titleMedium) }
                            val grants = roster.devices.filter { user == null || it.profileId == user.profileId }
                            if (grants.isEmpty()) Text("No devices")
                            for (grant in grants) {
                                HorizontalDivider()
                                val thisPhone = grant.grantId == roster.here
                                DeviceDetails(grant, thisPhone)
                                if (thisPhone) DeviceKeySecurity(panel.localDevice(grant), ownerProfile = grant.isOwner)
                                if (!thisPhone && !grant.revoked && (user == null || user.status == "active"))
                                    TextButton({ revoke = grant }) { Text("Revoke device") }
                            }
                        }
                        user != null && changing -> {
                            val status = requireNotNull(roster.status)
                            Text(user.name() + " · " + user.count())
                            for (role in ReaderRole.entries.filter { it.wire != user.role }) {
                                OutlinedButton({ confirm = UserChange(status, user, role.wire) }, Modifier.fillMaxWidth()) {
                                    Text(role.title)
                                }
                                Text(role.detail)
                            }
                        }
                        user != null -> {
                            Text(user.summary())
                            Text("User ID\n" + user.profileId, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton({ devices = true }, Modifier.fillMaxWidth()) { Text("View devices") }
                            if (!user.isOwner && user.status == "active") {
                                OutlinedButton({ changing = true }, Modifier.fillMaxWidth(), enabled = roster.pending == null) {
                                    Text("Change permission")
                                }
                                OutlinedButton({ panel.addReader(user) }, Modifier.fillMaxWidth(), enabled = roster.pending == null) {
                                    Text("Recover a device")
                                }
                                TextButton({ confirm = UserChange(requireNotNull(roster.status), user, null) },
                                    enabled = roster.pending == null) { Text("Revoke access", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                        else -> {
                            roster.pending?.let { pending ->
                                Text("Unconfirmed change for " + pending.user.name() + ". Check the current list below, then retry the same request.")
                                OutlinedButton({ confirm = pending }) { Text("Review pending change") }
                                TextButton({ discard = true }) { Text("Forget local retry") }
                            }
                            Button({ panel.addReader() }, Modifier.fillMaxWidth()) { Text("Enroll new device for someone else") }
                            for (row in roster.people.sortedByDescending { it.isOwner }) {
                                HorizontalDivider()
                                TextButton({ person = row }, Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(row.name(), style = MaterialTheme.typography.titleMedium)
                                        Text(row.summary(), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close, enabled = !panel.busy) { Text(if (nested) "Back" else "Close") } },
        dismissButton = {
            if (!nested) TextButton({ panel.refresh(activity) }, enabled = !panel.busy) { Text("Refresh") }
        }
    )
}

private fun LibraryUser.name() = if (isOwner) "You" else displayName
private fun LibraryUser.count() = if (deviceCount == 1) "1 active device" else "$deviceCount active devices"
private fun LibraryUser.summary() = ReaderRole.from(role).title + " · " + status.replaceFirstChar(Char::uppercase) + " · " + count()

@Composable
private fun ConfirmUserChange(change: UserChange, panel: LibraryUsers, activity: Activity) {
    val user = change.user
    Text(user.name() + " · " + user.count(), style = MaterialTheme.typography.titleMedium)
    Text("User ID\n" + user.profileId, style = MaterialTheme.typography.bodySmall)
    val role = change.role
    if (role == null) {
        Text("All linked devices and open invitations lose access. Existing downloads and reading history are kept. A new invitation creates a separate profile.")
        DangerButton("Revoke access") { panel.confirm(activity, change) }
    } else {
        val permission = ReaderRole.from(role)
        Text(ReaderRole.from(user.role).title + " → " + permission.title)
        Text(permission.detail)
        Text("This affects all linked devices. Earlier transfers and edits will pause for review.")
        if (permission == ReaderRole.GUEST) Text("Remote reading history stays on the server. New reading activity stays on each device.")
        Button({ panel.confirm(activity, change) }) { Text("Change permission") }
    }
}

@Composable
private fun DeviceDetails(device: OwnerGrant, here: Boolean) {
    Text(device.label + if (here) " · This phone" else "", style = MaterialTheme.typography.titleMedium)
    Text(if (device.revoked) "Revoked" else ReaderRole.from(device.role).title)
    if (device.enrolledAtMillis > 0)
        Text("Linked " + DateFormat.getDateTimeInstance().format(Date(device.enrolledAtMillis)))
    Text("Issued by " + device.issuer, style = MaterialTheme.typography.bodySmall)
    Text(device.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun DangerButton(label: String, action: () -> Unit) {
    Button(action, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError)) { Text(label) }
}
