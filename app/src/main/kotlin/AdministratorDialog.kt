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
        message = if (activity == null) safeStringResource(R.string.cl_enroll_reopen_auth) else links.message,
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
        fullOwnerLink = true,
        onScan = { frame ->
            scanning = false
            links.scan(frame)
        },
        onDismiss = { scanning = false },
        title = if (links.approving) safeStringResource(R.string.cl_enroll_scan_request) else safeStringResource(R.string.cl_enroll_scan_invite),
        cameraHint = if (links.approving) safeStringResource(R.string.cl_enroll_camera_request) else safeStringResource(R.string.cl_enroll_camera_invite),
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
        approving && submitted -> safeStringResource(R.string.cl_enroll_verify_new)
        !approving && verified -> safeStringResource(R.string.cl_enroll_verified)
        approving -> safeStringResource(R.string.cl_enroll_authorize_ssh)
        else -> safeStringResource(R.string.cl_enroll_request_ssh)
    }
    val ready = !busy && canAuthenticate
    CloudWindow(title, { if (!busy) onDismiss() }, fullOwnerLink = true) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            val viewport = maxHeight
            val scroll = rememberScrollState()
            LaunchedEffect(request, invitation, submitted, verified, message) { scroll.scrollTo(0) }
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                when {
                    approving && submitted -> {
                        Text(safeStringResource(R.string.cl_enroll_verify_other_hint))
                        request?.let { AdministratorDestination(it) }
                    }
                    !approving && verified -> {
                        Text(safeStringResource(R.string.cl_enroll_verified_hint))
                        Text(safeStringResource(R.string.cl_enroll_lock_warning))
                    }
                    approving && request == null -> {
                        Text(safeStringResource(R.string.cl_enroll_request_steps))
                        if (invitation != null) {
                            AdministratorCode(invitation, viewport)
                            Button(onScan, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_scan_request)) }
                        }
                        if (verified) Text(safeStringResource(R.string.cl_enroll_signed_in))
                        TextButton(onVerify, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_verify_key)) }
                    }
                    approving -> {
                        val candidate = requireNotNull(request)
                        AdministratorDestination(candidate)
                        Text(safeStringResource(R.string.cl_enroll_full_warning),
                            color = MaterialTheme.colorScheme.error)
                        Text(safeStringResource(R.string.cl_enroll_ssh_warning))
                        KeyHelperConsent()
                        Text(safeStringResource(R.string.cl_enroll_identity_warning))
                        Button({ onApprove(candidate.fingerprint) }, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_authorize_ssh)) }
                        TextButton(onReset, enabled = !busy) { Text(safeStringResource(R.string.cl_enroll_scan_request)) }
                    }
                    request == null -> {
                        Text(safeStringResource(R.string.cl_enroll_authorize_steps))
                        Text(safeStringResource(R.string.cl_enroll_hardware_hint))
                        if (invitation == null) {
                            Button(onScan, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_scan_invite)) }
                        } else {
                            Button(onGenerate, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_generate_request)) }
                            TextButton(onScan, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_scan_invite)) }
                        }
                        if (pending) {
                            Text(safeStringResource(R.string.cl_enroll_approved_hint))
                            Button(onVerify, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_verify_key)) }
                        }
                    }
                    else -> {
                        Text(safeStringResource(R.string.cl_enroll_scan_request_steps))
                        AdministratorCode(requireNotNull(invitation), viewport, request)
                        AdministratorDestination(request)
                        Text(safeStringResource(R.string.cl_enroll_after_approval))
                        Button(onVerify, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_verify_key)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdministratorDestination(request: AdministratorRequest) {
    val device = request.device
    with(device.binding) {
        Text("$account@$host:$port", style = MaterialTheme.typography.titleSmall)
        Text(safeStringResource(R.string.cl_enroll_destination, root, libraryId, device.grantId),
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
        Text(safeStringResource(R.string.cl_enroll_cant_show_code))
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
            if (request == null) safeStringResource(R.string.cl_enroll_owner_invite_desc)
            else safeStringResource(R.string.cl_enroll_owner_request_desc))
        Text(safeStringResource(R.string.cl_enroll_expiry_interval),
            style = MaterialTheme.typography.bodySmall)
    } else {
        Text(safeStringResource(R.string.cl_enroll_request_expired))
    }
}
