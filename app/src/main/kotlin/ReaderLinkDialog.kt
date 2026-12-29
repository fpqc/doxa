package io.github.fpqc.doxa

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderDevice
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderRequest
import kotlinx.coroutines.launch

/** Reader grants have two public QRs. Neither scan authorizes a connection or an assignment. */
@Composable
internal fun ReaderLinkDialog(link: ReaderLinks, owner: Boolean, onDismiss: () -> Unit, onSelf: () -> Unit) {
    val scope = rememberCoroutineScope()
    val device = link.device
    val request = link.assignment?.request ?: link.request
    var scanning by remember(link, owner) { mutableStateOf(false) }
    var resumeOnly by remember(link, owner) { mutableStateOf(false) }
    var forget by remember(link, owner, request, device) { mutableStateOf(false) }
    val dismiss = { if (!link.busy) onDismiss() }
    val title = when {
        forget -> "Forget this reader key?"
        owner && device != null -> "Reader approved"
        owner -> "Enroll new device"
        device != null -> "Reader access"
        else -> "Join a library"
    }
    AlertDialog(
        onDismissRequest = { if (forget) forget = false else dismiss() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(title) },
        text = {
            BoxWithConstraints {
                val viewport = maxHeight
                val scroll = rememberScrollState()
                LaunchedEffect(request, device, forget, link.message) { scroll.scrollTo(0) }
                Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (link.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    link.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    when {
                        forget -> {
                            Text("This permanently deletes the reader key on this phone. You’ll need a new approval to reconnect. To revoke the old key on the server, use My devices on another linked phone or ask the library owner.")
                            Button({
                                scope.launch { link.clear() }
                            }, enabled = !link.busy, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                                Text("Delete local key")
                            }
                        }
                        owner && device != null -> {
                            Text("Have the new phone scan this approval. Compare the server and role on both phones before connecting.")
                            ReaderCode(device, viewport, "Reader approval. Scan on the new phone.", device::render)
                            ReaderDetails(device)
                            if (link.recovery != null) Text("Verify the new phone, then revoke any lost devices in Users → View devices.")
                            OutlinedButton({ scope.launch {
                                link.clear()
                                if (link.recovery != null && link.message == null) onDismiss()
                            } }, enabled = !link.busy) {
                                Text(if (link.recovery == null) "Done · Add another reader" else "Done")
                            }
                        }
                        owner && request == null -> {
                            EnrollmentRecipient(myself = false, enabled = !link.busy, switch = onSelf)
                            ChooseReader(link)
                            if (!link.existingMode && remember(link) { link.hasHeldRequest }) {
                                TextButton({ resumeOnly = true; scanning = true }, enabled = !link.busy) {
                                    Text("Scan a saved request")
                                }
                            }
                            if (!link.existingMode || link.recovery != null) {
                                Text("On the new phone, open Link devices → Join as a reader → Create reader request. Scan that code here.")
                                Button({ scanning = true }, enabled = !link.busy && link.canScan) {
                                    Text("Scan reader request")
                                }
                            }
                        }
                        owner -> ApproveReader(link, requireNotNull(request)) { scanning = true }
                        else -> {
                            when {
                                device != null -> {
                                    if (!link.verified) {
                                        Text("Compare the server key, library, profile and role with the other phone. Confirm the full device fingerprint there before connecting.")
                                        ReaderFingerprint("This device · " + request?.label.orEmpty(), device.fingerprint)
                                    }
                                    if (device.role != "guest") Text("Your library owner can access personal reading data on the server.")
                                    if (link.verified) request?.let {
                                        Text("This device · " + it.label, style = MaterialTheme.typography.titleSmall)
                                    }
                                    ReaderDetails(device)
                                    DeviceKeySecurity(device.linkIdentity(), ownerProfile = false)
                                    Button({ scope.launch { link.connect() } }, enabled = !link.busy) {
                                        Text(if (link.verified) "Connect to library" else "Verify access and connect")
                                    }
                                }
                                request != null -> {
                                    Text("Ask the owner to scan this request under Enroll new device → For someone else. Compare the fingerprints, then scan the approval here.")
                                    ReaderCode(request, viewport, "Reader request. Scan on the owner’s phone.", request::render)
                                    ReaderFingerprint(request.label, request.fingerprint)
                                    Button({ scanning = true }, enabled = !link.busy) { Text("Scan approval") }
                                }
                                else -> CreateReaderRequest(link)
                            }
                            if (link.attached) {
                                Text("To remove this key, use Manage access → Forget connection and keep files.")
                            } else if (request != null || device != null) {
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
    if (scanning) CloudJoinScanner(
        onScan = { frame ->
            scanning = false
            if (owner) link.scanRequest(frame, resumeOnly) else link.scanApproval(frame)
            resumeOnly = false
        },
        onDismiss = { scanning = false; resumeOnly = false },
        title = if (owner) "Scan reader request" else "Scan approval",
        source = if (owner) "the reader request on the new phone" else "the approval on the owner’s phone",
    )
}

@Composable
private fun CreateReaderRequest(link: ReaderLinks) {
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf("") }
    val name = label.trim()
    val invalid = name.any(Char::isISOControl) || name.encodeToByteArray().size > 64
    Text("Choose a name the library owner will recognize. The request shares this name and your public key. Your private key stays on this phone.")
    OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Device name") },
        singleLine = true, isError = invalid,
        supportingText = if (invalid) ({ Text("Use a shorter name without control characters.") }) else null)
    Button({ scope.launch { link.create(name) } }, enabled = name.isNotBlank() && !invalid && !link.busy) {
        Text("Create reader request")
    }
}

internal enum class ReaderRole(val wire: String, val title: String, val detail: String) {
    GUEST("guest", "Guest", "Browse and download books. Reading data stays on the reader’s phone."),
    FRIEND("friend", "Friend", "Browse and download books. Link your own devices and sync progress, annotations, bookmarks and shelves."),
    MANAGER("manager", "Manager", "All Friend permissions, plus uploading, verifying and repairing the library, editing shared metadata and permanently deleting books for everyone.");

    companion object {
        fun from(wire: String) = entries.single { it.wire == wire }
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
private fun ApproveReader(link: ReaderLinks, request: ReaderRequest, rescan: () -> Unit) {
    val activity = LocalActivity.current
    val plan = link.assignment
    val recovery = link.recovery
    val review = link.review
    val role = review.role
    val displayName = review.displayName
    var editing by remember(request, plan) { mutableStateOf(false) }
    var compared by remember(request, plan, review) { mutableStateOf(false) }
    ReaderFingerprint(request.label, request.fingerprint)
    if (recovery != null) {
        Text(recovery.displayName + " · " + role.title, style = MaterialTheme.typography.titleMedium)
        Text("User ID\n" + recovery.profileId, style = MaterialTheme.typography.bodySmall)
        Text(role.detail, style = MaterialTheme.typography.bodySmall)
        if (role != ReaderRole.GUEST) Text("This phone will have access to this user’s synced reading history, notes and shelves.")
        Text("Other devices keep access until revoked.")
        if (plan != null) Text("Recovery is pending. Retry the same request to check the server and finish setup.")
    } else if (plan == null) {
        if (editing || !link.draft.ready) {
            ReaderForm(link)
        } else {
            Text(displayName + " · " + role.title, style = MaterialTheme.typography.titleMedium)
            Text(role.detail, style = MaterialTheme.typography.bodySmall)
            TextButton({ compared = false; editing = true }, enabled = !link.busy) { Text("Edit reader") }
        }
    } else {
        Text("Approval is pending. Retry the same request to check the server and finish setup.")
        Text(plan.displayName + " · " + role.title + " · " + role.detail)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(compared, enabled = !link.busy, role = Role.Checkbox, onValueChange = { compared = it }),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(compared, onCheckedChange = null, enabled = !link.busy)
        Text("I compared the full device fingerprints and both match.")
    }
    Text("Approve with your Owner key.", style = MaterialTheme.typography.bodySmall)
    if (activity == null) Text("Close this dialog and reopen Cloud Library to authorize access.")
    Button({
        if (activity != null) link.assign(activity, request, review, compared)
    }, enabled = activity != null && !link.busy && compared && review.ready) {
        Text(when {
            plan == null -> "Authorize device"
            recovery != null -> "Retry device approval"
            else -> "Retry ${role.title} approval"
        })
    }
    if (plan == null) {
        TextButton(link::changeRecipient, enabled = !link.busy) { Text("Change user") }
        TextButton({ compared = false; rescan() }, enabled = !link.busy && review.ready) { Text("Scan another request") }
    } else {
        val scope = rememberCoroutineScope()
        Text("Setting this aside keeps the request on this phone. It won’t cancel or revoke access. Scan the same code to resume.",
            style = MaterialTheme.typography.bodySmall)
        TextButton({ scope.launch { link.setAside() } }, enabled = !link.busy) { Text("Set request aside") }
    }
}

@Composable
private fun ReaderFingerprint(label: String, fingerprint: String) {
    Text(label, style = MaterialTheme.typography.titleMedium)
    Text("Device fingerprint\n$fingerprint", style = MaterialTheme.typography.bodyMedium)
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

@Composable
private fun ColumnScope.ReaderCode(
    identity: Any, viewport: Dp, description: String, render: ((ByteArray) -> Unit) -> Unit
) {
    val symbol = remember(identity) {
        var result: CloudInviteCode? = null
        render { result = CloudInviteCode.encode(it) }
        requireNotNull(result)
    }
    DisposableEffect(symbol) { onDispose { symbol.close() } }
    CloudInviteQr(symbol, Modifier.align(Alignment.CenterHorizontally).widthIn(max = viewport), description)
}
