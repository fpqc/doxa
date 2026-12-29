package io.github.fpqc.doxa

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v4.validateOwnerEndpoint
import io.github.fpqc.doxa.cloudlibrary.v4.LinkState
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerInvitation
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun OwnerLinkPreview(enabled: Boolean) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth(), enabled = enabled) {
        Text("Link devices · v4 preview")
    }
    if (!open) return
    val context = LocalContext.current
    val link = remember { CloudEnrollment(context) }
    DisposableEffect(link) { onDispose { link.close() } }
    val display = remember { InvitationDisplay() }
    LifecycleStartEffect(display) {
        display.active = true
        onStopOrDispose {
            display.active = false
            display.clear()
            link.dismissOffer()
        }
    }
    LaunchedEffect(link.invitationId) { if (link.invitationId == null) display.clear() }
    val device = link.device
    val offer = link.offer
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var forget by remember { mutableStateOf(false) }
    val dismiss = { if (!link.busy) open = false }
    AlertDialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(when {
            forget -> "Forget this key?"
            offer != null -> "Join this library?"
            device != null -> "Owner device"
            manual -> "Set up first device"
            else -> "Link devices"
        }) },
        text = {
            BoxWithConstraints {
                val viewport = maxHeight
                val scroll = rememberScrollState()
                LaunchedEffect(link.message, device, offer, manual, forget, link.invitation?.state) { scroll.scrollTo(0) }
                Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (link.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    link.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    when {
                        forget -> {
                            Text("This permanently deletes this phone’s v4 key. You’ll need a new invitation or manual setup to reconnect.")
                            Text("Server access and any outstanding invitation will remain. Cancel invitations and revoke the device on the server first.")
                            Button({
                                scope.launch {
                                    link.forget(confirmed = true)
                                    if (link.device == null) {
                                        manual = false
                                        forget = false
                                    }
                                }
                            }, enabled = !link.busy, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                                Text("Delete local key")
                            }
                        }
                        device != null -> {
                            OwnerPanel(link, device, display, viewport)
                            TextButton({ forget = true }, enabled = !link.busy) { Text("Forget device key") }
                        }
                        offer != null -> JoinPanel(link, offer, scope)
                        manual -> FirstDevice(link)
                        link.busy -> Text("Requesting approval from the other device…")
                        else -> {
                            Text("Link another owner device to an existing v4 Cloud Library. Both devices share books and reading history.")
                            Text("This preview tests enrollment only. Your current library and transfers stay separate.",
                                style = MaterialTheme.typography.bodyMedium)
                            Button({ scanning = true }, Modifier.fillMaxWidth()) { Text("Scan invitation") }
                            OutlinedButton({ link.clearMessage(); manual = true }, Modifier.fillMaxWidth()) {
                                Text("Set up first device")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton({
                when {
                    forget -> forget = false
                    offer != null -> { link.dismissOffer(); link.clearMessage() }
                    device == null && manual -> { manual = false; link.clearMessage() }
                    else -> dismiss()
                }
            }, enabled = !link.busy) {
                Text(if (forget || offer != null || (manual && device == null)) "Cancel" else "Close")
            }
        },
    )
    if (scanning) CloudJoinScanner(
        onScan = { frame -> scanning = false; link.scan(frame) },
        onDismiss = { scanning = false },
    )
}

@Composable
private fun Endpoint(binding: Binding, profile: String, rootId: String) {
    Text("${binding.account}@${binding.host}:${binding.port}\n${binding.root}")
    Text("Server key\n${binding.fingerprint}\nLibrary\n${binding.libraryId}\nOwner profile\n$profile\nRoot ID\n$rootId",
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun JoinPanel(link: CloudEnrollment, offer: EnrollmentOffer, scope: CoroutineScope) {
    var label by remember { mutableStateOf("") }
    Text("Check these details against your other device before connecting. This sends your device name and a new public key for approval.")
    Text("Owner access includes deleting books, sharing this profile’s reading history and linking more devices. This preview leaves your current library connection unchanged.")
    Endpoint(offer.binding, offer.profileId, offer.rootId)
    Text("Expires at " + DateFormat.getTimeInstance().format(Date(offer.expiresAtMillis)))
    OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Device name") }, singleLine = true)
    Button({ scope.launch { link.redeem(approved = true, label = label.trim()) } },
        enabled = !link.busy && label.isNotBlank()) { Text("Request owner access") }
}

@Composable
private fun FirstDevice(link: CloudEnrollment) {
    val fields = listOf("SSH host", "Port", "SSH account", "Host key (SHA256:…)", "Library folder",
        "Library UUID", "Owner profile UUID", "Root ID (device-inode)")
    val values = remember { mutableStateListOf("", "22", "", "", "", "", "", "") }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf(false) }
    Text("Use the details of an existing v4 gate. This creates a device key in Android Keystore. A server administrator must register its public key before you can verify access.")
    fields.forEachIndexed { i, name ->
        OutlinedTextField(values[i], { values[i] = it; error = false }, Modifier.fillMaxWidth(),
            enabled = !link.busy, label = { Text(name) }, singleLine = true)
    }
    if (error) Text("Check the host, port, SHA256 fingerprint, absolute folder, distinct UUIDs and numeric root ID.",
        color = MaterialTheme.colorScheme.error)
    Button({
        val v = values.map { it.trim() }
        val binding = runCatching {
            Binding(v[0], v[1].toInt(), v[2], v[3], v[4], v[5]).also { validateOwnerEndpoint(it, v[6], v[7]) }
        }.getOrNull()
        if (binding == null) error = true
        else scope.launch { link.prepare(binding, v[6], v[7], approved = true) }
    }, enabled = !link.busy && values.none { it.isBlank() }) { Text("Create device key") }
}

@Composable
private fun ColumnScope.OwnerPanel(link: CloudEnrollment, device: OwnerDevice, display: InvitationDisplay, maxHeight: Dp) {
    val scope = rememberCoroutineScope()
    val pending = link.invitationId != null
    val invitation = link.invitation
    val claim = link.claimLabel
    if (claim != null) Text("On the other device, refresh the invitation and compare the full fingerprint for “$claim”. Verify access here after approval.")
    Text("This device\n${device.fingerprint}", style = MaterialTheme.typography.titleSmall)
    if (link.verified) Text("Owner key previously verified", color = MaterialTheme.colorScheme.primary)
    if (pending) {
        ActiveInvitation(link, invitation, display, maxHeight)
    } else {
        when (invitation?.state) {
            LinkState.CONFIRMED -> Text("Device approved. Verify access on the new device.")
            LinkState.CANCELLED -> Text("Invitation cancelled.")
            LinkState.DISPUTED -> Text("This invitation was disputed. Check both devices before inviting again.")
            LinkState.EXPIRED -> Text("Invitation expired. Create a fresh invitation to try again.")
            else -> Unit
        }
    }
    if (link.verified && !pending) {
        Text("Only invite a device you control. It will have owner access to books, reading history and device linking.")
        Button({
            scope.launch { display.issue(link) }
        }, enabled = !link.busy) { Text("Show one-time QR code") }
    }
    if (claim == null && !link.verified) {
        Text("Register this grant on the v4 gate and authorize its public key on the server.")
        Text("Grant ID\n${device.grantId}", style = MaterialTheme.typography.bodySmall)
        var home by remember { mutableStateOf("") }
        OutlinedTextField(home, { home = it }, Modifier.fillMaxWidth(), label = { Text("SSH home directory") }, singleLine = true)
        if (home.isNotBlank()) {
            val line = runCatching { device.line(home.trim()) }.getOrNull()
            if (line == null) Text("Enter an absolute home path without spaces or shell characters.")
            else SelectionContainer { Text(line, style = MaterialTheme.typography.bodySmall) }
        }
    }
    if (!pending) OutlinedButton({ scope.launch { link.verify() } }, enabled = !link.busy) {
        Text("Verify access")
    }
    Endpoint(device.binding, device.profileId, device.rootId)
}

/** No saved-state entry or disk cache for a scannable invitation. */
private class InvitationDisplay {
    var active = false
    var code by mutableStateOf<CloudInviteCode?>(null)
        private set

    fun clear() {
        code?.close()
        code = null
    }

    suspend fun issue(link: CloudEnrollment) {
        var created: CloudInviteCode? = null
        try {
            link.issue(approved = true) { created = CloudInviteCode.encode(it) }
            if (active && link.invitation?.state == LinkState.ISSUED && created != null) {
                clear()
                code = created
                created = null
            }
        } finally {
            created?.close()
        }
    }
}

@Composable
private fun ColumnScope.ActiveInvitation(link: CloudEnrollment, invitation: OwnerInvitation?, display: InvitationDisplay, maxHeight: Dp) {
    val scope = rememberCoroutineScope()
    val candidate = invitation?.candidate
    val code = display.code
    LaunchedEffect(invitation, code, link.busy) {
        if (code != null && !link.busy) {
            if (invitation?.state == LinkState.ISSUED) {
                delay((invitation.expiresAtMillis - System.currentTimeMillis()).coerceAtLeast(0))
            }
            display.clear()
        }
    }
    if (invitation?.state == LinkState.PENDING && candidate != null) {
        Text("“${candidate.label}” will be able to delete books, read this profile’s history and link devices. Compare the full fingerprint on both devices.")
        Text(candidate.fingerprint, style = MaterialTheme.typography.titleMedium)
        var compared by remember(invitation) { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(compared, { compared = it }, enabled = !link.busy)
            Text("The full fingerprints match")
        }
        Button({
            scope.launch { link.confirm(invitation, candidate.fingerprint, compared) }
        }, enabled = compared && !link.busy) { Text("Approve owner device") }
    } else if (invitation?.state == LinkState.ISSUED && code != null) {
        CloudInviteQr(code, Modifier.align(Alignment.CenterHorizontally).widthIn(max = maxHeight))
        Text("Scan on your other device, then check the request here. Expires at " +
            DateFormat.getTimeInstance().format(Date(invitation.expiresAtMillis)))
    } else if (!link.busy) {
        Text("Check this invitation for a request. To show a new code, cancel the old invitation first.")
    }
    OutlinedButton({ scope.launch { link.refresh() } }, enabled = !link.busy) { Text("Check request") }
    TextButton({ display.clear(); scope.launch { link.cancel() } }, enabled = !link.busy) {
        Text("Cancel invitation")
    }
    val id = link.invitationId
    if (id != null && invitation == null && !link.busy && link.message != null) {
        var confirming by remember(id) { mutableStateOf(false) }
        TextButton({ confirming = true }) { Text("Forget invitation on this device") }
        if (confirming) AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Stop tracking this invitation?") },
            text = { Text("Your owner key stays on this phone. This cannot cancel an invitation on the server. A new code may be refused until the old one expires, up to ten minutes.") },
            confirmButton = {
                TextButton({
                    confirming = false
                    display.clear()
                    scope.launch { link.forgetInvitation(id, confirmed = true) }
                }) { Text("Forget invitation") }
            },
            dismissButton = { TextButton({ confirming = false }) { Text("Keep tracking") } },
        )
    }
}
