package io.github.fpqc.doxa

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.*
import kotlinx.coroutines.*

/** Only a public challenge and a signed public key travel between phones. Never persist consent. */
internal class OwnerInvite(private val sftp: LibrarySftp, private val scope: CoroutineScope) {
    var offer by mutableStateOf<OwnerKeyInvitation?>(null)
        private set
    var reply by mutableStateOf<OwnerKeyReply?>(null)
        private set
    var submitted by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    private fun ready() = sftp.linking && !sftp.readers.showing && sftp.users.canManage &&
        sftp.connected && !sftp.busy && !sftp.client.working && !sftp.enrollment.busy &&
        sftp.enrollment.invitationId == null

    fun authenticationError(reason: String) { message = reason }

    fun clear() {
        if (busy) return
        sftp.authorization.lock()
        offer = null
        reply = null
        message = null
        submitted = false
    }

    fun start() {
        if (busy) return
        clear()
        if (sftp.enrollment.invitationId != null) {
            val device = sftp.enrollment.device
            busy = true
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    sftp.enrollment.refresh()
                } finally {
                    busy = false
                }
                if (sftp.enrollment.device == device && ready()) createOffer()
                else if (sftp.enrollment.message == null) message = cloudText(R.string.cl_enroll_open_invite)
            }
            return
        }
        if (!ready()) {
            message = cloudText(R.string.cl_enroll_reconnect_inviting)
            return
        }
        createOffer()
    }

    private fun createOffer() {
        try {
            offer = OwnerKeyInvitation.create(requireNotNull(sftp.enrollment.device))
        } catch (_: Exception) {
            message = cloudText(R.string.cl_enroll_check_clock)
        }
    }

    fun scan(frame: ByteArray) {
        try {
            if (busy || submitted || offer == null) return
            reply = null
            reply = OwnerKeyReply.parse(frame, requireNotNull(offer))
            message = null
        } catch (_: Exception) {
            message = cloudText(R.string.cl_enroll_wrong_request)
        } finally { frame.fill(0) }
    }

    fun approve(activity: Activity, reviewed: OwnerKeyReply) {
        if (!ready() || busy || submitted || reviewed !== reply || offer?.issuer != sftp.enrollment.device) return
        val owner = reviewed.invitation.issuer
        val target = with(owner.binding) { SftpDestination(host, port, account, root, fingerprint) }
        sftp.authenticate(activity, target, forOwnerInvite = true) {
            if (!ready() || busy || submitted || reviewed !== reply || owner != sftp.enrollment.device)
                return@authenticate
            val guard = sftp.authorization.guard(target)
            busy = true
            message = null
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    guard()
                    reviewed.invitation.checkFresh()
                    sftp.administrators.installInvitedKey(owner, reviewed, guard)
                    submitted = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = (e as? SetupFailure)?.reason?.takeUnless { it.matches(Regex("[A-Z_]+")) }?.let(::cloudDiagnostic)
                        ?: cloudText(R.string.cl_enroll_unknown_update)
                } finally {
                    sftp.authorization.lock()
                    busy = false
                }
            }
        }
    }
}

@Composable
internal fun EnrollmentRecipient(myself: Boolean, enabled: Boolean, switch: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(myself, { if (!myself) switch() }, label = { Text(safeStringResource(R.string.cl_enroll_invite_device)) },
            modifier = Modifier.weight(1f), enabled = enabled)
        FilterChip(!myself, { if (myself) switch() }, label = { Text(safeStringResource(R.string.cl_enroll_invite_person)) },
            modifier = Modifier.weight(1f), enabled = enabled)
    }
    Text(if (myself) safeStringResource(R.string.cl_enroll_own_profile)
        else safeStringResource(R.string.cl_enroll_separate_profile), style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun ColumnScope.OwnerEnrollmentForm(sftp: LibrarySftp, viewport: Dp, ready: Boolean, reduced: () -> Unit) {
    val flow = sftp.ownerInvite
    val offer = flow.offer
    val reply = flow.reply
    val activity = LocalActivity.current
    var scanning by remember(offer) { mutableStateOf(false) }
    val enabled = ready && !flow.busy
    if (flow.submitted) {
        Text(safeStringResource(R.string.cl_enroll_authorized), style = MaterialTheme.typography.titleMedium)
        Text(safeStringResource(R.string.cl_enroll_verify_next))
        return
    }
    EnrollmentRecipient(true, enabled) { flow.clear(); sftp.readers.openOwner() }
    Text(safeStringResource(R.string.cl_enroll_permission), style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(offer != null, { if (offer == null) flow.start() }, label = { Text(safeStringResource(R.string.cl_enroll_full_ssh)) },
            modifier = Modifier.weight(1f), enabled = enabled)
        FilterChip(offer == null, { flow.clear() }, label = { Text(safeStringResource(R.string.cl_enroll_reduced)) },
            modifier = Modifier.weight(1f), enabled = enabled)
    }
    flow.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (offer == null) {
        Text(safeStringResource(R.string.cl_enroll_reduced_detail))
        Text(safeStringResource(R.string.cl_enroll_reduced_warning))
        Button(reduced, Modifier.fillMaxWidth(), enabled = enabled) { Text(safeStringResource(R.string.cl_enroll_show_invite)) }
        return
    }
    Text(safeStringResource(R.string.cl_enroll_full_risk),
        color = MaterialTheme.colorScheme.error)
    var expired by remember(offer) { mutableStateOf(false) }
    LaunchedEffect(offer) {
        delay((offer.expiresAtMillis - System.currentTimeMillis()).coerceAtLeast(0))
        expired = true
    }
    if (expired) {
        Text(safeStringResource(R.string.cl_enroll_expired_again))
        Button(flow::start, enabled = enabled) { Text(safeStringResource(R.string.cl_enroll_show_invite)) }
    } else if (reply == null) {
        val qr = remember(offer) {
            runCatching {
                var code: CloudInviteCode? = null
                offer.render { code = CloudInviteCode.encode(it) }
                requireNotNull(code)
            }.getOrNull()
        }
        if (qr == null) Text(safeStringResource(R.string.cl_enroll_show_failed))
        else {
            DisposableEffect(qr) { onDispose { qr.close() } }
            Text(safeStringResource(R.string.cl_enroll_scan_invitation_first))
            with(offer.issuer.binding) {
                Text("$account@$host:$port$root", style = MaterialTheme.typography.bodySmall)
            }
            CloudInviteQr(qr, Modifier.align(Alignment.CenterHorizontally).widthIn(max = viewport), safeStringResource(R.string.cl_enroll_full_invite_desc))
            Button({ scanning = true }, Modifier.fillMaxWidth(), enabled = enabled) { Text(safeStringResource(R.string.cl_enroll_scan_request)) }
        }
    } else {
        Text(reply.label, style = MaterialTheme.typography.titleMedium)
        with(offer.issuer.binding) { Text("$account@$host:$port$root") }
        KeyHelperConsent()
        Text(safeStringResource(R.string.cl_enroll_direct))
        if (flow.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button({ if (activity != null) flow.approve(activity, reply) }, Modifier.fillMaxWidth(),
            enabled = enabled && activity != null) { Text(safeStringResource(R.string.cl_enroll_authorize_ssh)) }
        TextButton({ scanning = true }, enabled = enabled) { Text(safeStringResource(R.string.cl_enroll_scan_request)) }
    }
    if (scanning && !expired) CloudJoinScanner(
        fullOwnerLink = true,
        onScan = { frame -> scanning = false; flow.scan(frame) },
        onDismiss = { scanning = false }, title = safeStringResource(R.string.cl_enroll_scan_request), cameraHint = safeStringResource(R.string.cl_enroll_camera_request),
    )
}
