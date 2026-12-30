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
    val title = when {
        joiningOwner -> safeStringResource(R.string.cl_enroll_request_ssh)
        forget -> safeStringResource(R.string.cl_enroll_remove_key_title)
        enrolling -> safeStringResource(R.string.cl_enroll_invite_device)
        offer != null -> safeStringResource(R.string.cl_enroll_join)
        link.claimLabel != null -> safeStringResource(R.string.cl_enroll_finish)
        link.invitationId != null -> safeStringResource(R.string.cl_enroll_invite_device)
        device != null && !link.verified -> safeStringResource(R.string.cl_enroll_finish)
        device == null -> safeStringResource(R.string.cl_enroll_join)
        else -> safeStringResource(R.string.cl_enroll_invite_device)
    }
    CloudWindow(title, { if (forget) forget = false else dismiss() },
        fullOwnerLink = joiningOwner || sftp.ownerInvite.offer != null) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            val viewport = maxHeight
            val scroll = rememberScrollState()
            LaunchedEffect(link.message, device, offer, forget, link.invitation?.state, sftp.ownerInvite.reply, joiningOwner) { scroll.scrollTo(0) }
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (link.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                link.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                when {
                    joiningOwner -> InvitedOwnerPanel(sftp, viewport)
                    forget && device != null -> {
                        Text(safeStringResource(R.string.cl_enroll_delete_reading))
                        Text(safeStringResource(R.string.cl_enroll_keep_server))
                        Button({
                            scope.launch {
                                link.forget(confirmed = true)
                                if (link.device == null && link.message == null) {
                                    sftp.readers.forgetApproval(device.grantId)
                                    forget = false
                                }
                            }
                        }, enabled = !link.busy, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                            Text(safeStringResource(R.string.cl_enroll_remove_key))
                        }
                    }
                    device != null -> {
                        OwnerPanel(link, device, display, viewport, sftp) { forget = true }
                    }
                    offer != null -> JoinPanel(sftp, link, offer, scope)
                    link.busy -> Text(safeStringResource(R.string.cl_enroll_connecting))
                    else -> {
                        Text(safeStringResource(R.string.cl_enroll_scan_hint))
                        Button({ scanning = true }, Modifier.fillMaxWidth(), enabled = !sftp.busy) {
                            Text(safeStringResource(R.string.cl_enroll_scan_invite))
                        }
                        Text(safeStringResource(R.string.cl_enroll_new_library),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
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
    DeviceFingerprint(safeStringResource(R.string.cl_enroll_fingerprint), binding.fingerprint)
    LibraryIds(binding.libraryId, profile, rootId)
}

@Composable
private fun LibraryIds(library: String, profile: String, rootId: String) {
    Text(safeStringResource(R.string.cl_enroll_ids, library, profile, rootId), style = MaterialTheme.typography.bodySmall)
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
    Text(safeStringResource(R.string.cl_enroll_name_hint))
    OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text(safeStringResource(R.string.cl_enroll_name)) }, singleLine = true)
    Text("${offer.binding.account}@${offer.binding.host}:${offer.binding.port}\n${offer.binding.root}")
    Text(if (offer.ownerProfile) safeStringResource(R.string.cl_enroll_library_only) else ReaderRole.from(offer.role).title,
        style = MaterialTheme.typography.titleMedium)
    Text(ReaderRole.from(offer.role).detail)
    Text(safeStringResource(R.string.cl_enroll_register))
    if (offer.role != "guest") Text(safeStringResource(R.string.cl_enroll_privacy))
    Button({ scope.launch {
        link.redeem(approved = true, label = label.trim(), readerKey = sftp.readers::claim)
        if (!offer.ownerProfile) sftp.readers.finishClaim(link.message)
        else if (link.verified && link.message == null) sftp.useOwner()
    } }, modifier = Modifier.fillMaxWidth(), enabled = !link.busy && label.isNotBlank()) { Text(safeStringResource(R.string.cl_enroll_join)) }
    Text(safeStringResource(R.string.cl_enroll_expires, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(offer.expiresAtMillis))),
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ColumnScope.OwnerPanel(
    link: CloudEnrollment, device: OwnerDevice, display: InvitationDisplay, maxHeight: Dp,
    sftp: LibrarySftp, onForget: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var reviewing by remember(link) { mutableStateOf(link.reviewSaved) }
    DisposableEffect(link) { onDispose { link.reviewSaved = false } }
    val pending = reviewing && link.invitationId != null
    val invitation = link.invitation
    val claim = link.claimLabel
    val readerRole = sftp.remote.readerRole
    val permission = ReaderRole.from(readerRole ?: "manager")
    val permissionTitle = if (readerRole == null) safeStringResource(R.string.cl_lib_library_access_only) else permission.title
    val ready = !link.busy && !sftp.busy && (readerRole == null || sftp.readers.canLink)
    when {
        link.recoveryLabel != null -> {
            Text(safeStringResource(R.string.cl_enroll_pending_recovery, link.recoveryLabel.orEmpty()))
            DeviceFingerprint(safeStringResource(R.string.cl_enroll_this_phone), device.fingerprint)
            TextButton({
                sftp.linking = false
                sftp.setup = true
            }, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_recover)) }
            return
        }
        pending -> {
            val id = requireNotNull(link.invitationId)
            Text(safeStringResource(R.string.cl_enroll_permission_summary, permissionTitle), style = MaterialTheme.typography.titleMedium)
            SingleScanInvitation(id, invitation, display, maxHeight, link.busy, link.message != null,
                refresh = { scope.launch { link.refresh() } },
                cancel = { scope.launch { link.cancel() } },
                forget = { scope.launch { link.forgetInvitation(id, confirmed = true) } })
        }
        claim != null -> Text(safeStringResource(R.string.cl_enroll_saved_for, claim))
        !link.verified -> FirstOwnerSetup(sftp, device, ready)
        else -> {
            InvitationResult(invitation?.state)
            when {
                readerRole == null && sftp.users.canManage ->
                    OwnerEnrollmentForm(sftp, maxHeight, ready) { scope.launch { reviewing = true; display.issue(link) } }
                else -> {
                    Text(safeStringResource(R.string.cl_enroll_invite_device), style = MaterialTheme.typography.titleMedium)
                    Text(safeStringResource(R.string.cl_enroll_share_permission, permissionTitle))
                    Text(permission.detail, style = MaterialTheme.typography.bodySmall)
                    Button({ scope.launch { reviewing = true; display.issue(link) } }, Modifier.fillMaxWidth(), enabled = ready) {
                        Text(safeStringResource(R.string.cl_enroll_show_invite))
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
        Text(safeStringResource(R.string.cl_enroll_verify_access))
    }
    var details by remember(device, pending, link.verified) { mutableStateOf(false) }
    TextButton({ details = !details }) { Text(if (details) safeStringResource(R.string.cl_enroll_hide) else safeStringResource(R.string.cl_enroll_connection)) }
    if (details) {
        Endpoint(device.binding, device.profileId, device.rootId)
        Text(permission.title, style = MaterialTheme.typography.titleSmall)
        if (claim == null) DeviceFingerprint(safeStringResource(R.string.cl_enroll_this_phone), device.fingerprint)
        DeviceKeySecurity(device, ownerProfile = readerRole == null)
        Text(safeStringResource(R.string.cl_enroll_grant, device.grantId), style = MaterialTheme.typography.bodySmall)
        if (sftp.vault.pairedWith(device))
            Text(safeStringResource(R.string.cl_enroll_paired),
                style = MaterialTheme.typography.bodySmall)
        else if (sftp.remote.state?.mode == Mode.RESTRICTED)
            Text(safeStringResource(R.string.cl_enroll_remove_connection),
                style = MaterialTheme.typography.bodySmall)
        else TextButton(onForget, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_remove_key)) }
    }
}

@Composable
private fun FirstOwnerSetup(sftp: LibrarySftp, device: OwnerDevice, ready: Boolean) {
    Text(safeStringResource(R.string.cl_enroll_manual))
    var home by remember(device) { mutableStateOf(sftp.remote.ownerHome.orEmpty()) }
    OutlinedTextField(home, { home = it }, Modifier.fillMaxWidth(), label = { Text(safeStringResource(R.string.cl_enroll_home)) }, singleLine = true)
    if (home.isNotBlank()) {
        val line = runCatching { device.line(home.trim()) }.getOrNull()
        if (line == null) Text(safeStringResource(R.string.cl_enroll_invalid_home))
        else {
            val context = LocalContext.current
            OutlinedButton({
                context.getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText(context.safeGetString(R.string.cl_enroll_public_key), line))
            }, Modifier.fillMaxWidth()) { Text(safeStringResource(R.string.cl_enroll_copy)) }
            ExportPublicKeyButton(line, Modifier.fillMaxWidth(), enabled = ready)
            DeviceFingerprint(safeStringResource(R.string.cl_enroll_this_phone), device.fingerprint)
            var showLine by remember(line) { mutableStateOf(false) }
            TextButton({ showLine = !showLine }) { Text(if (showLine) safeStringResource(R.string.cl_enroll_hide_line) else safeStringResource(R.string.cl_enroll_show_line)) }
            if (showLine) SelectionContainer { Text(line, style = MaterialTheme.typography.bodySmall) }
        }
    }
    TextButton({ sftp.linking = false; sftp.upgrade() }, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_resume_setup)) }
}

/** No saved-state entry or disk cache for a scannable invitation. */
internal class InvitationDisplay(private val now: () -> Long = System::currentTimeMillis) {
    // A stopped and restarted screen is active again, but an old request must stay dismissed.
    private var epoch = 0L
    var active = false
    var code by mutableStateOf<CloudInviteCode?>(null)
        private set

    fun clear() {
        epoch++
        code?.close()
        code = null
    }

    suspend fun issue(link: CloudEnrollment) = show { draw ->
        link.issue(approved = true, draw = draw)
        link.invitation
    }

    suspend fun show(issue: suspend ((ByteArray) -> Unit) -> OwnerInvitation?) {
        clear()
        val request = epoch
        var created: CloudInviteCode? = null
        try {
            val reply = issue { created = CloudInviteCode.encode(it) }
            if (active && request == epoch && reply?.state == LinkState.ISSUED &&
                reply.singleScan && reply.expiresAtMillis > now()) {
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
        if (code != null) {
            if (invitation?.state == LinkState.ISSUED) {
                delay((invitation.expiresAtMillis - System.currentTimeMillis()).coerceAtLeast(0))
            } else if (busy) {
                // Refresh temporarily clears the status. Keep the symbol hidden until the reply.
                return@LaunchedEffect
            }
            if (display.code === code) display.clear()
        }
    }
    val issued = invitation?.takeIf { it.state == LinkState.ISSUED }
    if (issued != null && issued.expiresAtMillis <= System.currentTimeMillis()) {
        Text(safeStringResource(R.string.cl_enroll_maybe_expired))
    } else if (issued != null && code != null) {
        Text(safeStringResource(R.string.cl_enroll_private_code))
        CloudInviteQr(code, Modifier.align(Alignment.CenterHorizontally).widthIn(max = viewport))
        Text(safeStringResource(R.string.cl_enroll_scan_join))
        Text(safeStringResource(R.string.cl_enroll_expires, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(issued.expiresAtMillis))),
            style = MaterialTheme.typography.bodySmall)
    } else if (!busy) {
        Text(safeStringResource(R.string.cl_enroll_check_hint_long))
    }
    OutlinedButton(refresh, Modifier.fillMaxWidth(), enabled = !busy) { Text(safeStringResource(R.string.cl_enroll_check_invite)) }
    TextButton({ display.clear(); cancel() }, enabled = !busy) { Text(safeStringResource(R.string.cl_enroll_cancel_invite)) }
    if (!busy && failed) {
        var confirming by remember(id) { mutableStateOf(false) }
        TextButton({ confirming = true }) { Text(safeStringResource(R.string.cl_enroll_remove_invite)) }
        if (confirming) AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(safeStringResource(R.string.cl_enroll_remove_invite_confirm)) },
            text = { Text(safeStringResource(R.string.cl_enroll_remove_invite_warning)) },
            confirmButton = {
                TextButton({
                    confirming = false
                    display.clear()
                    forget()
                }) { Text(safeStringResource(R.string.cl_enroll_remove_invite)) }
            },
            dismissButton = { TextButton({ confirming = false }) { Text(safeStringResource(R.string.cl_enroll_keep_tracking)) } },
        )
    }
}

@Composable
internal fun InvitationResult(state: LinkState?) {
    when (state) {
        LinkState.CONFIRMED -> {
            Text(safeStringResource(R.string.cl_enroll_linked), style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary)
            Text(safeStringResource(R.string.cl_enroll_unrecognized))
            HorizontalDivider()
        }
        LinkState.CANCELLED -> Text(safeStringResource(R.string.cl_enroll_cancelled))
        LinkState.DISPUTED -> Text(safeStringResource(R.string.cl_enroll_disputed))
        LinkState.EXPIRED -> Text(safeStringResource(R.string.cl_enroll_expired_create))
        else -> Unit
    }
}
