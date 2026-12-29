package io.github.fpqc.doxa

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderDevice
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.launch

/** Owner and self invitations share one secure, single-use display. */
@Composable
internal fun ReaderLinkDialog(link: ReaderLinks, owner: Boolean, onDismiss: () -> Unit, onSelf: () -> Unit) {
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    val device = link.device
    val request = link.request
    val pending = link.pending
    val display = remember(link) { InvitationDisplay() }
    LifecycleStartEffect(display) {
        display.active = true
        onStopOrDispose {
            display.active = false
            display.clear()
        }
    }
    LaunchedEffect(pending) { if (pending == null) display.clear() }
    var forget by remember(link, owner, request, device) { mutableStateOf(false) }
    val dismiss = { if (!link.busy) onDismiss() }
    val title = when {
        forget -> "Forget this reader key?"
        owner -> "Enroll new device"
        else -> "Reader access"
    }
    AlertDialog(
        onDismissRequest = { if (forget) forget = false else dismiss() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(title) },
        text = {
            BoxWithConstraints {
                val viewport = maxHeight
                val scroll = rememberScrollState()
                LaunchedEffect(pending, device, forget, link.message, link.receipt) { scroll.scrollTo(0) }
                Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (link.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    link.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    when {
                        forget -> {
                            Text("This permanently deletes the reader key on this phone. You’ll need a new invitation to reconnect. To revoke access on the server, use My devices on another linked phone or ask the library owner.")
                            Button({
                                scope.launch {
                                    link.clear()
                                    if (!link.saved) onDismiss()
                                }
                            }, enabled = !link.busy, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                                Text("Delete local key")
                            }
                        }
                        owner && pending != null -> {
                            Text(pending.displayName + " · " + ReaderRole.from(pending.role).title, style = MaterialTheme.typography.titleMedium)
                            SingleScanInvitation(pending.invitationId, link.receipt, display, viewport,
                                link.busy || activity == null, link.message != null,
                                refresh = { activity?.let { link.checkInvitation(it, pending, cancel = false) } },
                                cancel = { activity?.let { link.checkInvitation(it, pending, cancel = true) } },
                                forget = { scope.launch { link.forgetInvitation(pending) } })
                        }
                        owner -> {
                            InvitationResult(link.receipt?.state)
                            EnrollmentRecipient(myself = false, enabled = !link.busy, switch = onSelf)
                            ChooseReader(link)
                            if (!link.existingMode || link.recovery != null) {
                                val review = link.review
                                if (link.existingMode && review.role != ReaderRole.GUEST)
                                    Text("This device shares the user’s reading history, notes and shelves. Other devices keep access until revoked.")
                                Text("Anyone who scans this code can join as " + review.role.title + ". Show it only to the intended person.")
                                if (activity == null) Text("Reopen Cloud Library to use your Owner key.")
                                Button({
                                    if (activity != null) link.issue(activity, review, display)
                                }, Modifier.fillMaxWidth(), enabled = !link.busy && activity != null && link.canIssue) {
                                    Text("Show one-time QR code")
                                }
                            }
                        }
                        else -> {
                            if (device != null) {
                                if (!link.verified) Text("This phone saved its key. Retry the connection to finish linking.")
                                if (device.role != "guest") Text("Your library owner can access personal reading data on the server.")
                                request?.let { Text("This device · " + it.label, style = MaterialTheme.typography.titleSmall) }
                                ReaderDetails(device)
                                DeviceKeySecurity(device.linkIdentity(), ownerProfile = false)
                                Button({ scope.launch { link.connect() } }, enabled = !link.busy) {
                                    Text(if (link.verified) "Connect to library" else "Verify access and connect")
                                }
                            } else {
                                Text("This reader key has no invitation. Forget it and scan a new code in Link devices.")
                            }
                            if (link.attached) {
                                Text("To remove this key, use Manage access → Forget connection and keep files.")
                            } else if (request != null) {
                                TextButton({ forget = true }, enabled = !link.busy) { Text("Forget reader key") }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ if (forget) forget = false else dismiss() }, enabled = !link.busy) {
                Text(if (forget) "Cancel" else "Close")
            }
        },
    )
}

internal enum class ReaderRole(val wire: String, val title: String, val detail: String) {
    GUEST("guest", "Guest", "Browse and download books. Reading data stays on the reader’s phone."),
    FRIEND("friend", "Friend", "Browse and download books. Link your own devices and sync progress, annotations, bookmarks and shelves."),
    MANAGER("manager", "Manager", "All Friend permissions, plus uploading, verifying and repairing the library, editing shared metadata and permanently deleting books for everyone.");

    companion object {
        fun from(wire: String) = requireNotNull(entries.singleOrNull { it.wire == wire }) { "Invalid reader role" }
    }
}

@Composable
private fun ChooseReader(link: ReaderLinks) {
    val activity = LocalActivity.current
    val existing = link.existingMode
    val ready = !link.busy
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!existing, { if (existing) link.changeRecipient() }, label = { Text("New user") },
            enabled = ready, modifier = Modifier.weight(1f))
        FilterChip(existing, { if (!existing && activity != null) link.loadReaders(activity) },
            label = { Text("Existing user") }, enabled = ready && activity != null, modifier = Modifier.weight(1f))
    }
    if (!existing) {
        ReaderForm(link)
        return
    }
    val users = link.choices
    val selected = link.recovery
    if (!users.isNullOrEmpty()) {
        var choosing by remember(users) { mutableStateOf(false) }
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton({ choosing = true }, enabled = ready, modifier = Modifier.fillMaxWidth()) {
                Text(selected?.displayName ?: "Choose a user", Modifier.weight(1f))
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                for (user in users) {
                    DropdownMenuItem(text = {
                        Column {
                            Text(user.displayName)
                            Text(ReaderRole.from(user.role).title + " · ID " + user.profileId.take(8),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }, onClick = { choosing = false; link.selectReader(user) }, enabled = ready)
                }
            }
        }
    } else if (users != null) {
        Text("No active readers yet. Choose New user to add someone.")
    }
    if (selected != null) {
        val role = ReaderRole.from(selected.role)
        Text(selected.displayName + " · " + role.title, style = MaterialTheme.typography.titleMedium)
        Text(role.detail, style = MaterialTheme.typography.bodySmall)
        Text("User ID\n" + selected.profileId, style = MaterialTheme.typography.bodySmall)
    }
    if (ready && activity != null) TextButton({ link.loadReaders(activity) }) {
        Text(if (users == null && selected == null) "Load users" else "Refresh users")
    }
}

@Composable
private fun ReaderForm(link: ReaderLinks) {
    val draft = link.draft
    OutlinedTextField(draft.name, { link.editDraft(draft.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text("Person’s name") },
        enabled = !link.busy, singleLine = true, isError = draft.invalid,
        supportingText = if (draft.invalid) ({ Text("Use a shorter name without control characters.") }) else null)
    Text("Choose role", style = MaterialTheme.typography.titleSmall)
    Column(Modifier.selectableGroup()) {
        for (option in listOf(ReaderRole.MANAGER, ReaderRole.FRIEND, ReaderRole.GUEST)) {
            Row(Modifier.fillMaxWidth().selectable(draft.role == option, enabled = !link.busy, role = Role.RadioButton,
                onClick = { link.editDraft(draft.copy(role = option)) }).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RadioButton(draft.role == option, onClick = null, enabled = !link.busy)
                Column {
                    Text(option.title, style = MaterialTheme.typography.titleSmall)
                    Text(option.detail, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ReaderDetails(device: ReaderDevice) {
    val role = ReaderRole.from(device.role)
    Text(role.title, style = MaterialTheme.typography.titleMedium)
    Text(role.detail)
    with(device.binding) {
        Text("SSH server\n$account@$host:$port\n$root")
        Text("Server key\n$fingerprint\nLibrary\n$libraryId\nReader profile\n${device.profileId}\nDevice fingerprint\n${device.fingerprint}",
            style = MaterialTheme.typography.bodySmall)
    }
}
