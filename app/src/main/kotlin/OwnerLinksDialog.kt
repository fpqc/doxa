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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v4.LinkState
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerInvitation
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyInvitation
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun OwnerLinksDialog(sftp: LibrarySftp) {
    val link = if (sftp.remote.readerRole != null) sftp.readers.issuer else sftp.enrollment
    DisposableEffect(link) { onDispose { link.dismissOffer() } }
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
    var forget by remember { mutableStateOf(false) }
    val joiningOwner = sftp.invitedOwner.showing || sftp.invitedOwner.pending
    val enrolling = !joiningOwner && sftp.users.canManage
    val working = link.busy || sftp.busy || sftp.invitedOwner.busy || sftp.ownerInvite.busy
    val dismiss = {
        if (!working) {
            if (joiningOwner) sftp.invitedOwner.dismiss()
            sftp.ownerInvite.clear()
            sftp.linking = false
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(when {
            joiningOwner -> "Join with full access"
            forget -> "Forget this key?"
            enrolling -> "Enroll new device"
            offer != null -> "Link this device?"
            link.claimLabel != null -> "Finish linking"
            link.invitationId != null -> "Link your other device"
            device != null && !link.verified -> "Set up this device"
            else -> "Link devices"
        }) },
        text = {
            BoxWithConstraints {
                val viewport = maxHeight
                val scroll = rememberScrollState()
                LaunchedEffect(link.message, device, offer, forget, link.invitation?.state, sftp.ownerInvite.reply, joiningOwner) { scroll.scrollTo(0) }
                Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (link.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    link.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    when {
                        joiningOwner -> InvitedOwnerPanel(sftp, viewport)
                        forget && device != null -> {
                            Text("This permanently deletes this phone’s device key. You’ll need a new invitation or manual setup to reconnect.")
                            Text("Server access and any outstanding invitation will remain. Cancel invitations and revoke the device on the server first.")
                            Button({
                                scope.launch {
                                    link.forget(confirmed = true)
                                    if (link.device == null && link.message == null) {
                                        sftp.readers.forgetApproval(device.grantId)
                                        forget = false
                                    }
                                }
                            }, enabled = !link.busy, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                                Text("Delete local key")
                            }
                        }
                        device != null -> {
                            OwnerPanel(link, device, display, viewport, sftp) { forget = true }
                        }
                        offer != null -> JoinPanel(sftp, link, offer, scope)
                        link.busy -> Text("Connecting with this device’s new key…")
                        else -> {
                            Text("Scan the one-time invitation shown on a linked phone to join a library or add this device to your profile.")
                            Button({ scanning = true }, Modifier.fillMaxWidth(), enabled = !sftp.busy) {
                                Text("Scan invitation")
                            }
                            Text("Starting a new library? Close this dialog and choose SSH.",
                                style = MaterialTheme.typography.bodySmall)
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
                    else -> dismiss()
                }
            }, enabled = !working) {
                Text(if (forget || offer != null) "Cancel" else "Close")
            }
        },
    )
    if (scanning) CloudJoinScanner(
        onScan = { frame ->
            scanning = false
            if (OwnerKeyInvitation.recognizes(frame)) sftp.invitedOwner.scan(frame)
            else link.scan(frame)
        },
        onDismiss = { scanning = false },
    )
}

@Composable
private fun Endpoint(binding: Binding, profile: String, rootId: String) {
    Text("${binding.account}@${binding.host}:${binding.port}\n${binding.root}", style = MaterialTheme.typography.bodyMedium)
    DeviceFingerprint("Server key", binding.fingerprint)
    LibraryIds(binding.libraryId, profile, rootId)
}

@Composable
private fun LibraryIds(library: String, profile: String, rootId: String) {
    Text("Library\n$library\nUser ID\n$profile\nRoot ID\n$rootId", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun DeviceFingerprint(name: String, fingerprint: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun JoinPanel(sftp: LibrarySftp, link: CloudEnrollment, offer: EnrollmentOffer, scope: CoroutineScope) {
    var label by remember(offer) { mutableStateOf("") }
    Text("Give this device a name you’ll recognize in the library.")
    OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Device name") }, singleLine = true)
    Text("${offer.binding.account}@${offer.binding.host}:${offer.binding.port}\n${offer.binding.root}")
    Text(if (offer.ownerProfile) "Owner profile · Manager" else ReaderRole.from(offer.role).title,
        style = MaterialTheme.typography.titleMedium)
    Text(ReaderRole.from(offer.role).detail)
    Text("This phone will register its name and public key with the library.")
    if (offer.role != "guest") Text("The library owner can access reading data on the server.")
    Button({ scope.launch {
        link.redeem(approved = true, label = label.trim(), readerKey = sftp.readers::claim)
        if (!offer.ownerProfile) sftp.readers.finishClaim(link.message)
        else if (link.verified && link.message == null) sftp.useOwner()
    } }, modifier = Modifier.fillMaxWidth(), enabled = !link.busy && label.isNotBlank()) { Text("Link this device") }
    Text("Invitation expires at " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(offer.expiresAtMillis)),
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ColumnScope.OwnerPanel(
    link: CloudEnrollment, device: OwnerDevice, display: InvitationDisplay, maxHeight: Dp,
    sftp: LibrarySftp, onForget: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val pending = link.invitationId != null
    val invitation = link.invitation
    val claim = link.claimLabel
    val readerRole = sftp.remote.readerRole
    val permission = ReaderRole.from(readerRole ?: "manager")
    val ready = !link.busy && !sftp.busy && (readerRole == null || sftp.readers.canLink)
    when {
        link.recoveryLabel != null -> {
            Text("Recovery for ${link.recoveryLabel} is pending. Use the saved Owner key to retry with this same device.")
            DeviceFingerprint("This device", device.fingerprint)
            TextButton({
                sftp.linking = false
                sftp.setup = true
            }, enabled = ready) { Text("Resume owner recovery") }
            return
        }
        pending -> {
            val id = requireNotNull(link.invitationId)
            Text("Your profile · " + permission.title, style = MaterialTheme.typography.titleMedium)
            SingleScanInvitation(id, invitation, display, maxHeight, link.busy, link.message != null,
                refresh = { scope.launch { link.refresh() } },
                cancel = { scope.launch { link.cancel() } },
                forget = { scope.launch { link.forgetInvitation(id, confirmed = true) } })
        }
        claim != null -> Text("This phone saved its key for $claim. Retry the connection to finish linking.")
        !link.verified -> FirstOwnerSetup(sftp, device, ready)
        else -> {
            InvitationResult(invitation?.state)
            when {
                readerRole == null && sftp.users.canManage ->
                    OwnerEnrollmentForm(sftp, maxHeight, ready) { scope.launch { display.issue(link) } }
                else -> {
                    Text("Add my other device", style = MaterialTheme.typography.titleMedium)
                    Text("Share your reading history and " + permission.title + " permission. Anyone with this code can join. Only show it to a device you control.")
                    Text(permission.detail, style = MaterialTheme.typography.bodySmall)
                    Button({ scope.launch { display.issue(link) } }, Modifier.fillMaxWidth(), enabled = ready) {
                        Text("Show one-time QR code")
                    }
                }
            }
        }
    }
    if (readerRole == null && !pending && !sftp.connected) Button({
        scope.launch {
            if (!link.verified) link.verify()
            if (link.verified && link.message == null) sftp.useOwner()
        }
    }, modifier = Modifier.fillMaxWidth(), enabled = ready) {
        Text(if (link.verified) "Connect to library" else "Verify access and connect")
    }
    var details by remember(device, pending, link.verified) { mutableStateOf(false) }
    TextButton({ details = !details }) { Text(if (details) "Hide connection details" else "Connection details") }
    if (details) {
        Endpoint(device.binding, device.profileId, device.rootId)
        Text(permission.title, style = MaterialTheme.typography.titleSmall)
        if (claim == null) DeviceFingerprint("This device", device.fingerprint)
        DeviceKeySecurity(device, ownerProfile = readerRole == null)
        Text("Grant ID\n${device.grantId}", style = MaterialTheme.typography.bodySmall)
        if (sftp.vault.pairedWith(device))
            Text("This device key is paired with the Owner key. To remove both, choose Manage access → Forget Owner key.",
                style = MaterialTheme.typography.bodySmall)
        else if (sftp.remote.state?.mode == Mode.RESTRICTED)
            Text("To remove this device key, use Manage access → Forget connection and keep files.",
                style = MaterialTheme.typography.bodySmall)
        else TextButton(onForget, enabled = ready) { Text("Forget device key") }
    }
}

@Composable
private fun FirstOwnerSetup(sftp: LibrarySftp, device: OwnerDevice, ready: Boolean) {
    Text("Check the SSH home directory, then append the entire public line to ~/.ssh/authorized_keys outside the Doxa section. Keep the Owner key in place.")
    var home by remember(device) { mutableStateOf(sftp.remote.ownerHome.orEmpty()) }
    OutlinedTextField(home, { home = it }, Modifier.fillMaxWidth(), label = { Text("SSH home directory") }, singleLine = true)
    if (home.isNotBlank()) {
        val line = runCatching { device.line(home.trim()) }.getOrNull()
        if (line == null) Text("Enter an absolute home path without spaces or shell characters.")
        else {
            val context = LocalContext.current
            OutlinedButton({
                context.getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Device public key", line))
            }, Modifier.fillMaxWidth()) { Text("Copy public key line") }
            ExportPublicKeyButton(line, Modifier.fillMaxWidth(), enabled = ready)
            DeviceFingerprint("This device", device.fingerprint)
            var showLine by remember(line) { mutableStateOf(false) }
            TextButton({ showLine = !showLine }) { Text(if (showLine) "Hide public key line" else "Show public key line") }
            if (showLine) SelectionContainer { Text(line, style = MaterialTheme.typography.bodySmall) }
        }
    }
    TextButton({ sftp.linking = false; sftp.upgrade() }, enabled = ready) { Text("Resume SSH setup with this key") }
}

/** No saved-state entry or disk cache for a scannable invitation. */
internal class InvitationDisplay {
    var active = false
    var code by mutableStateOf<CloudInviteCode?>(null)
        private set

    fun clear() {
        code?.close()
        code = null
    }

    suspend fun issue(link: CloudEnrollment) = show { draw ->
        link.issue(approved = true, draw = draw)
        link.invitation
    }

    suspend fun show(issue: suspend ((ByteArray) -> Unit) -> OwnerInvitation?) {
        clear()
        var created: CloudInviteCode? = null
        try {
            val reply = issue { created = CloudInviteCode.encode(it) }
            if (active && reply?.state == LinkState.ISSUED && reply.singleScan) {
                code = created
                created = null
            }
        } finally {
            created?.close()
        }
    }
}

@Composable
internal fun ColumnScope.SingleScanInvitation(
    id: String, invitation: OwnerInvitation?, display: InvitationDisplay, viewport: Dp,
    busy: Boolean, failed: Boolean, refresh: () -> Unit, cancel: () -> Unit, forget: () -> Unit,
) {
    val code = display.code
    LaunchedEffect(id, code, invitation, busy) {
        if (code != null && !busy) {
            if (invitation?.state == LinkState.ISSUED) {
                delay((invitation.expiresAtMillis - System.currentTimeMillis()).coerceAtLeast(0))
            }
            display.clear()
        }
    }
    if (invitation?.state == LinkState.ISSUED && code != null) {
        Text("Keep this code private. The first person to use it gets access without another approval.")
        CloudInviteQr(code, Modifier.align(Alignment.CenterHorizontally).widthIn(max = viewport))
        Text("On the new phone, open Link devices → Scan invitation. Once connected, you can close this screen.")
        Text("Expires at " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(invitation.expiresAtMillis)),
            style = MaterialTheme.typography.bodySmall)
    } else if (!busy) {
        Text("Refresh the status to see if the device joined. If it hasn’t joined, cancel this invitation before showing a new code.")
    }
    OutlinedButton(refresh, Modifier.fillMaxWidth(), enabled = !busy) { Text("Refresh status") }
    TextButton({ display.clear(); cancel() }, enabled = !busy) { Text("Cancel invitation") }
    if (!busy && failed) {
        var confirming by remember(id) { mutableStateOf(false) }
        TextButton({ confirming = true }) { Text("Forget invitation on this device") }
        if (confirming) AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Stop tracking this invitation?") },
            text = { Text("This cannot cancel an invitation on the server. Anyone with the code can still join until it expires, up to ten minutes.") },
            confirmButton = {
                TextButton({
                    confirming = false
                    display.clear()
                    forget()
                }) { Text("Forget invitation") }
            },
            dismissButton = { TextButton({ confirming = false }) { Text("Keep tracking") } },
        )
    }
}

@Composable
internal fun InvitationResult(state: LinkState?) {
    when (state) {
        LinkState.CONFIRMED -> {
            Text("Device linked", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary)
            Text("If you don’t recognize this device, revoke it from the device list.")
            HorizontalDivider()
        }
        LinkState.CANCELLED -> Text("Invitation cancelled.")
        LinkState.DISPUTED -> Text("This invitation was disputed. Check both devices before inviting again.")
        LinkState.EXPIRED -> Text("Invitation expired. Create a fresh invitation to try again.")
        else -> Unit
    }
}
