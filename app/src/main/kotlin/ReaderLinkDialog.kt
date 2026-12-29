package io.github.fpqc.doxa

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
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
internal fun ReaderLinkDialog(link: ReaderLinks, owner: Boolean, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val device = link.device
    val request = link.assignment?.request ?: link.request
    var scanning by remember(link, owner) { mutableStateOf(false) }
    var forget by remember(link, owner, request, device) { mutableStateOf(false) }
    val dismiss = { if (!link.busy) onDismiss() }
    val title = when {
        forget -> "Forget this reader key?"
        owner && device != null -> "Reader approved"
        owner -> "Add a reader"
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
                            Text("This permanently deletes the reader key on this phone. You’ll need a new approval to reconnect. The server owner must revoke the old key separately.")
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
                            OutlinedButton({ scope.launch { link.clear() } }, enabled = !link.busy) {
                                Text("Done · Add another reader")
                            }
                        }
                        owner && request == null -> {
                            Text("On the new phone, open Link devices → Join as a reader → Create reader request. Scan that code here to choose access.")
                            Button({ scanning = true }, enabled = !link.busy) { Text("Scan reader request") }
                        }
                        owner -> ApproveReader(link, requireNotNull(request)) { scanning = true }
                        else -> {
                            when {
                                device != null -> {
                                    Text("Compare the server key, library and role with the owner’s phone before connecting.")
                                    ReaderDetails(device)
                                    Button({ scope.launch { link.connect() } }, enabled = !link.busy) {
                                        Text(if (link.verified) "Connect to library" else "Verify access and connect")
                                    }
                                }
                                request != null -> {
                                    Text("On the owner’s phone, open Link devices → Add a reader → Scan reader request. Compare the fingerprints, then scan the approval here.")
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
            if (owner) link.scanRequest(frame) else link.scanApproval(frame)
        },
        onDismiss = { scanning = false },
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

private enum class ReaderRole(val wire: String, val title: String, val detail: String) {
    GUEST("guest", "Guest", "Browse and download books. Reading data stays on the reader’s phone."),
    FRIEND("friend", "Friend", "Browse and download books. Sync progress, annotations, bookmarks and shelves in a separate profile."),
    MANAGER("manager", "Manager", "All Friend permissions, plus uploading books, editing shared metadata and permanently deleting books for everyone.");

    companion object {
        fun from(wire: String) = entries.single { it.wire == wire }
    }
}

@Composable
private fun ApproveReader(link: ReaderLinks, request: ReaderRequest, rescan: () -> Unit) {
    val activity = LocalActivity.current
    val plan = link.assignment
    var role by remember(request, plan) { mutableStateOf(plan?.let { ReaderRole.from(it.role) } ?: ReaderRole.GUEST) }
    var compared by remember(request, role, plan) { mutableStateOf(false) }
    ReaderFingerprint(request.label, request.fingerprint)
    if (plan == null) {
        Text("Choose access for a new profile. This phone won’t share your reading history.")
        Column(Modifier.selectableGroup()) {
            for (option in ReaderRole.entries) {
                Row(Modifier.fillMaxWidth().selectable(role == option, enabled = !link.busy, role = Role.RadioButton,
                    onClick = { role = option }).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RadioButton(role == option, onClick = null, enabled = !link.busy)
                    Column {
                        Text(option.title, style = MaterialTheme.typography.titleSmall)
                        Text(option.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    } else {
        Text("Approval is pending. Retry the same request to check the server and finish setup.")
        Text(role.title + " · " + role.detail)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(compared, enabled = !link.busy, role = Role.Checkbox, onValueChange = { compared = it }),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(compared, onCheckedChange = null, enabled = !link.busy)
        Text("I compared the full device fingerprints and both match.")
    }
    Text("Approve with your Full-access SSH key.", style = MaterialTheme.typography.bodySmall)
    if (activity == null) Text("Close this dialog and reopen Cloud Library to authorize access.")
    Button({
        if (activity != null) link.assign(activity, role.wire, compared)
    }, enabled = activity != null && !link.busy && compared) {
        Text(if (plan == null) "Grant ${role.title} access" else "Retry ${role.title} approval")
    }
    if (plan == null) {
        TextButton(rescan, enabled = !link.busy) { Text("Scan another request") }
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
