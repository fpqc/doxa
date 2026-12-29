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
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.AdministratorRequest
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
        onDismiss = links::dismiss,
    )
    if (scanning && links.approving && links.request == null) CloudJoinScanner(
        onScan = { frame ->
            scanning = false
            links.scan(frame)
        },
        onDismiss = { scanning = false },
        title = "Scan administrator request",
        source = "the administrator request on the new phone",
    )
}

@Composable
internal fun AdministratorPanel(
    approving: Boolean, request: AdministratorRequest?, submitted: Boolean, verified: Boolean,
    busy: Boolean, message: String?, canAuthenticate: Boolean,
    onGenerate: () -> Unit, onScan: () -> Unit, onReset: () -> Unit,
    onApprove: (String) -> Unit, onVerify: () -> Unit, onDismiss: () -> Unit,
) {
    val title = when {
        approving && submitted -> "Verify on the new phone"
        !approving && verified -> "Full access verified"
        else -> "Add an administrator"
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
                LaunchedEffect(request, submitted, verified, message) { scroll.scrollTo(0) }
                Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    when {
                        approving && submitted -> {
                            Text("On the new phone, tap Verify full access. Keep this phone’s screen lock and key until the new phone confirms it can sign in.")
                            request?.let { AdministratorDestination(it) }
                        }
                        !approving && verified -> {
                            Text("This phone signed in with its own Full-access key. Everyday reading still uses its device key.")
                            Text("Keep a secure screen lock on this phone. Removing it invalidates the Full-access key.")
                        }
                        approving && request == null -> {
                            Text("On the other owner phone, open Manage access → Add an administrator → Generate request. Scan that phone’s code here.")
                            Button(onScan, enabled = ready) { Text("Scan administrator request") }
                            if (verified) Text("This phone signed in with its Full-access key.")
                            TextButton(onVerify, enabled = ready) { Text("Test full access") }
                        }
                        approving -> {
                            val candidate = requireNotNull(request)
                            AdministratorDestination(candidate)
                            Text("Full shell access lets the other phone run commands, read private data and change SSH keys.",
                                color = MaterialTheme.colorScheme.error)
                            Text("Removing a device from Doxa won’t revoke SSH access. To revoke it, remove its public key on the server and end existing sessions.")
                            Text("Only proceed if nobody else is editing this account’s SSH keys. Android will ask you to confirm your identity.")
                            Button({ onApprove(candidate.fingerprint) }, enabled = ready) { Text("Grant full SSH access") }
                            TextButton(onReset, enabled = !busy) { Text("Scan a different request") }
                        }
                        request == null -> {
                            Text("Make this phone an administrator. You’ll need another phone with Full access to scan the request.")
                            Text("This phone will get its own key for full SSH access. The private key stays in Android Keystore. Removing the screen lock invalidates this phone’s key.")
                            Button(onGenerate, enabled = ready) { Text("Generate request") }
                        }
                        else -> {
                            Text("On the administrator’s phone, open Manage access → Add an administrator → Scan administrator request.")
                            AdministratorCode(request, viewport)
                            AdministratorDestination(request)
                            Text("After approval, sign in here to verify the new key. Keep the other phone’s screen lock until verification succeeds.")
                            Button(onVerify, enabled = ready) { Text("Verify full access") }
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
private fun ColumnScope.AdministratorCode(request: AdministratorRequest, viewport: Dp) {
    val symbol = remember(request) {
        var result: CloudInviteCode? = null
        try {
            request.render { result = CloudInviteCode.encode(it) }
            result
        } catch (_: SetupFailure) {
            // A rotation can recreate the dialog after the signed request expires.
            null
        }
    }
    var expired by remember(request) { mutableStateOf(symbol == null) }
    if (symbol != null && !expired) {
        DisposableEffect(symbol) { onDispose { symbol.close() } }
        LaunchedEffect(request) {
            delay(request.expiresAtMillis - System.currentTimeMillis())
            expired = true
        }
        CloudInviteQr(symbol, Modifier.align(Alignment.CenterHorizontally).widthIn(max = viewport),
            "Administrator request. Scan on the administrator’s phone.")
        Text("This code expires in 10 minutes. Reopen Add an administrator for a fresh code using the same key.",
            style = MaterialTheme.typography.bodySmall)
    } else {
        Text("Code expired. Reopen Add an administrator for a fresh code using the same key. If you already approved it, verify access below.")
    }
}
