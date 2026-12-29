package io.github.fpqc.doxa

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.fpqc.doxa.cloudlibrary.v4.AdministratorRequest
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyInvitation
import kotlinx.coroutines.delay

@Composable
internal fun AdministratorDialog(links: AdministratorLinks) {
    val activity = LocalActivity.current
    var scanning by remember(links) { mutableStateOf(false) }
    AdministratorPanel(
        approving = links.approving, request = links.request, submitted = links.submitted,
        verified = links.verified, busy = links.busy,
        message = if (activity == null) "Reopen Cloud Library to authorize access." else links.message,
        canAuthenticate = activity != null,
        onGenerate = { activity?.let(links::create) },
        onScan = { scanning = true },
        onReset = {
            links.resetScan()
            scanning = true
        },
        onApprove = { fingerprint -> if (activity != null) links.approve(activity, fingerprint) },
        onVerify = { activity?.let(links::verify) },
        onDismiss = links::dismiss, invitation = links.invitation, pending = links.pending,
    )
    if (scanning && links.request == null) CloudJoinScanner(
        onScan = { frame ->
            scanning = false
            links.scan(frame)
        },
        onDismiss = { scanning = false },
        title = if (links.approving) "Scan Owner key request" else "Scan Owner invitation",
        source = if (links.approving) "the Owner key request on the new phone" else "Add an Owner key on the approving phone",
    )
}

@Composable
internal fun AdministratorPanel(
    approving: Boolean, request: AdministratorRequest?, submitted: Boolean, verified: Boolean,
    busy: Boolean, message: String?, canAuthenticate: Boolean,
    onGenerate: () -> Unit, onScan: () -> Unit, onReset: () -> Unit,
    onApprove: (String) -> Unit, onVerify: () -> Unit, onDismiss: () -> Unit,
    invitation: OwnerKeyInvitation?, pending: Boolean,
) {
    val title = when {
        approving && submitted -> "Verify on the new phone"
        !approving && verified -> "Owner key verified"
        else -> "Add an Owner key"
    }
    val ready = !busy && canAuthenticate
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(title) },
        text = {
            BoxWithConstraints {
                val viewport = maxHeight
                val scroll = rememberScrollState()
                LaunchedEffect(request, invitation, submitted, verified, message) { scroll.scrollTo(0) }
                Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    when {
                        approving && submitted -> {
                            Text("On the new phone, tap Verify Owner key. Keep this phone’s screen lock and key until the new phone confirms it can sign in.")
                            request?.let { AdministratorDestination(it) }
                        }
                        !approving && verified -> {
                            Text("This phone signed in with its own Owner key. Everyday reading still uses its device key.")
                            Text("Keep a secure screen lock on this phone. Removing it invalidates the Owner key.")
                        }
                        approving && request == null -> {
                            Text("On the linked phone, open Manage access → Add an Owner key → Scan Owner invitation. Then scan its reply here.")
                            if (invitation != null) {
                                AdministratorCode(invitation, viewport)
                                Button(onScan, enabled = ready) { Text("Scan Owner key request") }
                            }
                            if (verified) Text("This phone signed in with its Owner key.")
                            TextButton(onVerify, enabled = ready) { Text("Test Owner key") }
                        }
                        approving -> {
                            val candidate = requireNotNull(request)
                            AdministratorDestination(candidate)
                            Text("Full shell access lets the other phone run commands, read private data and change SSH keys.",
                                color = MaterialTheme.colorScheme.error)
                            Text("Removing a device from Doxa won’t revoke SSH access. To revoke it, remove its public key on the server and end existing sessions.")
                            KeyHelperConsent()
                            Text("Only proceed if nobody else is editing this account’s SSH keys. Android will ask you to confirm your identity.")
                            Button({ onApprove(candidate.fingerprint) }, enabled = ready) { Text("Grant full SSH access") }
                            TextButton(onReset, enabled = !busy) { Text("Scan a different request") }
                        }
                        request == null -> {
                            Text("On the phone with full access, open Manage access → Add an Owner key. Scan its invitation directly from that screen.")
                            Text("This phone will get its own key for full SSH access. The private key stays in Android Keystore. Removing the screen lock invalidates this phone’s key.")
                            if (invitation == null) {
                                Button(onScan, enabled = ready) { Text("Scan Owner invitation") }
                            } else {
                                Button(onGenerate, enabled = ready) { Text("Generate request") }
                                TextButton(onScan, enabled = ready) { Text("Scan a new invitation") }
                            }
                            if (pending) {
                                Text("Already approved? Verify the saved key to finish.")
                                Button(onVerify, enabled = ready) { Text("Verify Owner key") }
                            }
                        }
                        else -> {
                            Text("On the phone with an Owner key, open Manage access → Add an Owner key → Scan Owner key request.")
                            AdministratorCode(requireNotNull(invitation), viewport, request)
                            AdministratorDestination(request)
                            Text("After approval, sign in here to verify the new key. Keep the other phone’s screen lock until verification succeeds.")
                            Button(onVerify, enabled = ready) { Text("Verify Owner key") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss, enabled = !busy) { Text("Close") } },
    )
}

@Composable
private fun AdministratorDestination(request: AdministratorRequest) {
    val device = request.device
    with(device.binding) {
        Text("$account@$host:$port", style = MaterialTheme.typography.titleSmall)
        Text("Library folder\n$root\nLibrary ID\n$libraryId\nLinked device ID\n${device.grantId}",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ColumnScope.AdministratorCode(
    invitation: OwnerKeyInvitation, viewport: Dp, request: AdministratorRequest? = null,
) {
    val symbol = remember(invitation, request) {
        var result: CloudInviteCode? = null
        try {
            invitation.checkFresh()
            if (request == null) invitation.render { result = CloudInviteCode.encode(it) }
            else request.render { result = CloudInviteCode.encode(it) }
            result
        } catch (_: Exception) {
            // A rotation can recreate the dialog after the signed request expires.
            null
        }
    }
    var expired by remember(invitation, request) { mutableStateOf(false) }
    if (symbol == null) {
        Text("Can’t display this code. Reopen Add an Owner key on both phones and check the server address and folder length.")
        return
    }
    if (!expired) {
        DisposableEffect(symbol) { onDispose { symbol.close() } }
        LaunchedEffect(invitation, request) {
            val deadline = minOf(invitation.expiresAtMillis, request?.expiresAtMillis ?: Long.MAX_VALUE)
            delay(deadline - System.currentTimeMillis())
            expired = true
        }
        CloudInviteQr(symbol, Modifier.align(Alignment.CenterHorizontally).widthIn(max = viewport),
            if (request == null) "Owner invitation. Scan on the linked phone."
            else "Owner key request. Scan on the phone with an Owner key.")
        Text("The two scans expire 10 minutes after the first code was created.",
            style = MaterialTheme.typography.bodySmall)
    } else {
        Text("Code expired. Reopen Add an Owner key on both phones to restart. If already approved, verify on the linked phone.")
    }
}
