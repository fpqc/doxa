package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyInvitation
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyReply
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Public recovery information only. No private handle, signed reply or approval is saved here. */
@Serializable
internal data class InvitedOwnerCheckpoint(
    val invitation: OwnerKeyInvitation,
    val label: String,
    val keyId: String = UUID.randomUUID().toString(),
    val fingerprint: String? = null,
) {
    init {
        require(validRecoveryLabel(label))
        require(UUID.fromString(keyId).run { version() == 4 && toString() == keyId })
    }

    fun sameLibrary(other: OwnerDevice) = with(invitation.issuer) {
        binding == other.binding && profileId == other.profileId && rootId == other.rootId
    }

    fun matches(key: CloudKey) = key.full && key.generatedHere && key.requestedBy == null &&
        key.binding == invitation.issuer.binding.destination().adminBinding() && key.id == keyId &&
        (fingerprint == null || fingerprint == key.fingerprint)
}

/** The new phone creates its own SSH key before it can enroll an everyday reading key. */
internal class InvitedOwner(context: Context, private val sftp: LibrarySftp, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
    private val slot = "invitedOwnerV4"
    private val vault get() = sftp.vault
    private val link get() = sftp.enrollment
    private var checkpoint by mutableStateOf(runCatching {
        prefs.getString(slot, null)?.let { Json.decodeFromString<InvitedOwnerCheckpoint>(it) }
    }.getOrNull())
    private var offer by mutableStateOf<OwnerKeyInvitation?>(null)
    var pending by mutableStateOf(prefs.contains(slot))
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var reply by mutableStateOf<OwnerKeyReply?>(null)
        private set
    val showing get() = offer != null || message != null
    val invitation get() = offer ?: checkpoint?.invitation
    val savedName get() = checkpoint?.label
    val canVerify get() = checkpoint?.let { it.fingerprint != null && vault.admin?.let(it::matches) == true } == true

    init {
        val saved = checkpoint
        val here = link.device
        if (saved != null && canVerify && here != null && saved.sameLibrary(here) &&
            link.verified && vault.pairVerified && vault.pairedWith(here)) {
            // Process death between successful pairing and closing the enrollment screen.
            if (prefs.edit().remove(slot).commit()) {
                checkpoint = null
                pending = false
            }
        }
    }

    private fun persist(value: InvitedOwnerCheckpoint?) {
        val edit = prefs.edit()
        if (value == null) edit.remove(slot) else edit.putString(slot, Json.encodeToString(value))
        if (!edit.commit()) throw SetupFailure("Couldn’t save enrollment. Check storage and retry on this phone.")
        checkpoint = value
        pending = value != null
    }

    val problem: String? get() {
        val saved = checkpoint
        val key = vault.admin
        val here = link.device
        return when {
            pending && saved == null -> "The saved invitation is unreadable. Cancel setup and scan a new invitation."
            vault.forgettingOwner -> "Finish forgetting the previous Owner key in Manage access."
            vault.hasAdmin && (key == null || saved?.matches(key) != true) || (key == null && saved?.fingerprint != null) ->
                "The saved Owner key has changed or is missing. Cancel setup and check Manage access before starting again."
            here != null && (saved == null || !canVerify || !saved.sameLibrary(here) ||
                (link.recoveryLabel != saved.label && !vault.pairedWith(here))) ->
                "This phone already has a reading key. Check its library in Manage access before enrolling."
            sftp.readers.saved || vault.saved || sftp.remote.state != null || sftp.remote.provider != null ||
                sftp.remote.restoreError != null || sftp.remote.proposal != null || sftp.remote.queue.snapshot().isNotEmpty() ->
                "Finish the current library connection or pending transfers before enrolling this phone."
            else -> null
        }
    }

    private fun active() = sftp.linking && !sftp.readers.showing && !busy && !link.busy && !sftp.busy && !sftp.client.working

    fun scan(frame: ByteArray) {
        try {
            if (!active()) return
            problem?.let { throw SetupFailure(it) }
            val incoming = OwnerKeyInvitation.parse(frame)
            if (checkpoint?.sameLibrary(incoming.issuer) == false)
                throw SetupFailure("This invitation is for a different account, library or profile. Scan a fresh code for the original library.")
            incoming.checkFresh()
            offer = incoming
            reply = null
            message = null
        } catch (e: Exception) {
            message = (e as? SetupFailure)?.reason ?: "Couldn’t read this invitation. Scan a fresh Full access invitation."
        } finally { frame.fill(0) }
    }

    fun authenticationError(reason: String) { message = reason }

    fun dismiss() {
        if (busy) return
        offer = null
        reply = null
        message = null
        sftp.authorization.lock()
    }

    fun cancel() {
        if (!active()) return
        try {
            // Deletion is a separate, explicitly confirmed action in Manage access.
            if (pending) persist(null)
            dismiss()
            sftp.linking = false
            if (vault.hasAdmin || link.device != null) sftp.accessPanel = true
        } catch (e: SetupFailure) {
            message = e.reason
        }
    }

    fun confirm(activity: Activity, name: String, verify: Boolean) {
        val ticket = invitation ?: return
        if (!active() || problem != null || (verify && !canVerify)) return
        val before = checkpoint
        val label = before?.label ?: name.trim()
        if (!validRecoveryLabel(label)) return
        val target = ticket.issuer.binding.destination()
        message = null
        sftp.authenticate(activity, target, forInvitedOwner = true) {
            if (!active() || invitation !== ticket || checkpoint != before || problem != null) {
                sftp.authorization.lock()
                return@authenticate
            }
            busy = true
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    val guard = sftp.authorization.guard(target)
                    guard()
                    if (verify) {
                        // Expiry prevents new approvals. It does not revoke an already approved key.
                        val key = requireNotNull(vault.admin)
                        val saved = requireNotNull(before)
                        check(saved.fingerprint == key.fingerprint && saved.matches(key))
                        sftp.completeInvitedOwner(ticket.issuer, key, label, guard)
                        persist(null)
                        reply = null
                        offer = null
                    } else {
                        ticket.checkFresh()
                        val plan = before?.copy(invitation = ticket) ?: InvitedOwnerCheckpoint(ticket, label)
                        persist(plan)
                        val key = vault.admin ?: vault.generate(target.adminBinding(), Mode.SHELL, invitedKeyId = plan.keyId)
                        check(plan.matches(key))
                        persist(plan.copy(fingerprint = key.fingerprint))
                        guard()
                        reply = vault.invitedReply(ticket, key, label, guard)
                        offer = null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = (e as? SetupFailure)?.reason?.takeUnless { it.matches(Regex("[A-Z_]+")) }
                        ?: if (verify) "Check approval and the server connection, then retry Verify access and connect."
                           else "Couldn’t sign the request. Check the screen lock and Android Keystore, then retry."
                } finally {
                    sftp.authorization.lock()
                    busy = false
                }
            }
        }
    }
}

@Composable
internal fun InvitedOwnerPanel(sftp: LibrarySftp, maxHeight: Dp) {
    val flow = sftp.invitedOwner
    val ticket = flow.invitation
    val activity = LocalActivity.current
    val ready = !flow.busy && !sftp.busy && !sftp.client.working
    var scanning by remember { mutableStateOf(false) }
    var cancelling by remember { mutableStateOf(false) }
    var name by remember(flow.savedName) { mutableStateOf(flow.savedName.orEmpty()) }
    val problem = flow.problem
    if (flow.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    (problem ?: flow.message)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (cancelling) {
        Text("Cancel setup on this phone?", style = MaterialTheme.typography.titleMedium)
        Text("Any saved keys and server access will stay in place. To delete the local Owner key, choose Forget Owner key in Manage access. To revoke SSH access, remove its public line on the server.")
        Button(flow::cancel, enabled = ready) { Text("Cancel setup") }
        TextButton({ cancelling = false }, enabled = ready) { Text("Keep setting up") }
        return
    }
    if (ticket != null && problem == null) {
        val response = flow.reply
        val valid = validRecoveryLabel(name.trim())
        val canConfirm = activity != null && ready && valid
        var expired by remember(ticket) { mutableStateOf(runCatching { ticket.checkFresh() }.isFailure) }
        LaunchedEffect(ticket) {
            delay(ticket.expiresAtMillis - System.currentTimeMillis())
            expired = true
        }
        Text("Full SSH access", style = MaterialTheme.typography.titleMedium)
        with(ticket.issuer.binding) {
            Text("$account@$host:$port\n$root")
            Text("Server fingerprint\n$fingerprint\nLibrary ID\n$libraryId", style = MaterialTheme.typography.bodySmall)
        }
        if (activity == null) Text("Reopen Cloud Library to authenticate on this phone.")
        if (flow.savedName == null) {
            Text("Compare the account and server fingerprint with the inviting phone. Only continue for an account you control. Full access lets this phone run commands and change SSH keys.")
            Text("Android keeps a separate Owner key on this phone. Removing the screen lock invalidates it.")
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), enabled = ready, singleLine = true,
                label = { Text("Device name") }, isError = name.isNotEmpty() && !valid,
                supportingText = { if (name.isNotEmpty() && !valid) Text("Use 1–64 UTF-8 bytes without control characters.") })
        } else Text("Device · " + flow.savedName)
        if (response != null && !expired) {
            Text("Scan this code with the inviting phone. Compare the Owner key fingerprint before approving.")
            val qr = remember(response) {
                var result: CloudInviteCode? = null
                try {
                    response.render { result = CloudInviteCode.encode(it) }
                    result
                } catch (_: Exception) { null }
            }
            if (qr != null) {
                DisposableEffect(qr) { onDispose { qr.close() } }
                CloudInviteQr(qr, Modifier.widthIn(max = maxHeight), "Full access request. Scan on the inviting phone.")
            } else Text("Couldn’t display the request. Scan a fresh invitation to retry.")
        }
        if (flow.canVerify) {
            Text("Owner key fingerprint\n" + sftp.vault.admin?.fingerprint.orEmpty(), style = MaterialTheme.typography.bodySmall)
            Text("After approval, verify SSH access. Doxa will add a separate reading key to this account for everyday use.")
            Button({ activity?.let { flow.confirm(it, name, verify = true) } }, enabled = canConfirm) {
                Text("Verify access and connect")
            }
        }
        if (expired) Text("Invitation expired. If the other phone hasn’t approved the request, scan a fresh invitation for the same library.")
        if (!expired && response == null) {
            Button({ activity?.let { flow.confirm(it, name, verify = false) } }, enabled = canConfirm) {
                Text(if (flow.canVerify) "Show request with saved key" else "Confirm account and generate Owner key")
            }
        }
    }
    if (problem == null) TextButton({ scanning = true }, enabled = ready) { Text("Scan a fresh invitation") }
    TextButton({ if (flow.pending) cancelling = true else flow.cancel() }, enabled = ready) { Text("Cancel setup") }
    if (scanning) CloudJoinScanner(
        onScan = { scanning = false; flow.scan(it) }, onDismiss = { scanning = false },
        title = "Scan Full access invitation", source = "the Full access invitation on the other owner phone",
    )
}
