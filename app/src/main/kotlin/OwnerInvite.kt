package io.github.fpqc.doxa

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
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
        if (!ready()) {
            message = "Reconnect the owner phone and finish any transfers before inviting another owner."
            return
        }
        try {
            offer = OwnerKeyInvitation.create(requireNotNull(sftp.enrollment.device))
        } catch (_: Exception) {
            message = "Check the library connection and device clock before creating another invitation."
        }
    }

    fun scan(frame: ByteArray) {
        try {
            if (busy || submitted || offer == null) return
            reply = null
            reply = OwnerKeyReply.parse(frame, requireNotNull(offer))
            message = null
        } catch (_: Exception) {
            message = "Scan the key request from the phone that received this invitation. If it expired, create a new invitation."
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
                    message = (e as? SetupFailure)?.reason?.takeUnless { it.matches(Regex("[A-Z_]+")) }
                        ?: "Couldn’t confirm the Owner key. Try connecting on the new phone first. If needed, retry with that same key."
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
        FilterChip(myself, { if (!myself) switch() }, label = { Text("For myself") },
            modifier = Modifier.weight(1f), enabled = enabled)
        FilterChip(!myself, { if (myself) switch() }, label = { Text("For someone else") },
            modifier = Modifier.weight(1f), enabled = enabled)
    }
    Text(if (myself) "Existing owner ID · Share my reading history and shelves."
        else "Separate profile · No access to your personal reading history.", style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun ColumnScope.OwnerEnrollmentForm(sftp: LibrarySftp, viewport: Dp, ready: Boolean, reduced: () -> Unit) {
    val flow = sftp.ownerInvite
    val offer = flow.offer
    val reply = flow.reply
    val activity = LocalActivity.current
    var scanning by remember(offer) { mutableStateOf(false) }
    var compared by remember(reply) { mutableStateOf(false) }
    val enabled = ready && !flow.busy
    if (flow.submitted) {
        Text("Owner key authorized", style = MaterialTheme.typography.titleMedium)
        Text("On the new phone, tap Verify access and connect. Doxa will set up its reading key automatically.")
        return
    }
    EnrollmentRecipient(true, enabled) { flow.clear(); sftp.readers.openOwner() }
    Text("Choose permissions", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(offer != null, { if (offer == null) flow.start() }, label = { Text("Full access") },
            modifier = Modifier.weight(1f), enabled = enabled)
        FilterChip(offer == null, { flow.clear() }, label = { Text("Reduced access") },
            modifier = Modifier.weight(1f), enabled = enabled)
    }
    flow.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (offer == null) {
        Text("Manage books, including permanent deletion. No SSH access or user administration.")
        Button(reduced, Modifier.fillMaxWidth(), enabled = enabled) { Text("Show invitation QR") }
        return
    }
    Text("Anyone who can unlock the new phone and use its Owner key controls the entire library and SSH account. Removing the device from Doxa won’t revoke SSH access.",
        color = MaterialTheme.colorScheme.error)
    var expired by remember(offer) { mutableStateOf(false) }
    LaunchedEffect(offer) {
        delay((offer.expiresAtMillis - System.currentTimeMillis()).coerceAtLeast(0))
        expired = true
    }
    if (expired) {
        Text("Invitation expired. Invite the same phone again with its saved key.")
        Button(flow::start, enabled = enabled) { Text("New invitation") }
    } else if (reply == null) {
        val qr = remember(offer) {
            runCatching {
                var code: CloudInviteCode? = null
                offer.render { code = CloudInviteCode.encode(it) }
                requireNotNull(code)
            }.getOrNull()
        }
        if (qr == null) Text("Couldn’t display this invitation. Check the server address and folder length.")
        else {
            DisposableEffect(qr) { onDispose { qr.close() } }
            Text("On the new phone, open Link devices → Scan invitation. Then scan its request here.")
            with(offer.issuer.binding) {
                Text("$account@$host:$port$root\nServer fingerprint\n$fingerprint", style = MaterialTheme.typography.bodySmall)
            }
            CloudInviteQr(qr, Modifier.align(Alignment.CenterHorizontally).widthIn(max = viewport), "Full access invitation")
            Button({ scanning = true }, Modifier.fillMaxWidth(), enabled = enabled) { Text("Scan key request") }
        }
    } else {
        Text(reply.label, style = MaterialTheme.typography.titleMedium)
        with(offer.issuer.binding) { Text("$account@$host:$port$root") }
        Text("Owner key fingerprint\n" + reply.fingerprint)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(compared, enabled = enabled,
            role = Role.Checkbox, onValueChange = { compared = it }), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(compared, null, enabled = enabled)
            Text("The fingerprints match and no one else is editing SSH keys.", Modifier.padding(start = 12.dp))
        }
        if (flow.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button({ if (activity != null) flow.approve(activity, reply) }, Modifier.fillMaxWidth(),
            enabled = enabled && compared && activity != null) { Text("Authorize device") }
        TextButton({ compared = false; scanning = true }, enabled = enabled) { Text("Scan another request") }
    }
    if (scanning && !expired) CloudJoinScanner(
        onScan = { frame -> scanning = false; flow.scan(frame) },
        onDismiss = { scanning = false }, title = "Scan key request", source = "the request on the new phone",
    )
}
