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
        if (!edit.commit()) throw SetupFailure(cloudText(R.string.cl_enroll_save_failed))
        checkpoint = value
        pending = value != null
    }

    val problem: String? get() {
        val saved = checkpoint
        val key = vault.admin
        val here = link.device
        return when {
            pending && saved == null -> cloudText(R.string.cl_enroll_unreadable)
            vault.forgettingOwner -> cloudText(R.string.cl_enroll_finish_removing)
            vault.hasAdmin && (key == null || saved?.matches(key) != true) || (key == null && saved?.fingerprint != null) ->
                cloudText(R.string.cl_enroll_owner_key_changed)
            here != null && (saved == null || !canVerify || !saved.sameLibrary(here) ||
                (link.recoveryLabel != saved.label && !vault.pairedWith(here))) ->
                cloudText(R.string.cl_enroll_has_key)
            sftp.readers.saved || vault.saved || sftp.remote.state != null || sftp.remote.provider != null ||
                sftp.remote.restoreError != null || sftp.remote.proposal != null || sftp.remote.queue.snapshot().isNotEmpty() ->
                cloudText(R.string.cl_enroll_finish_transfers)
            else -> null
        }
    }

    private fun active() = sftp.linking && !sftp.readers.showing && !busy && !link.busy && !sftp.busy && !sftp.client.working

    fun scan(frame: ByteArray) {
        try {
            if (!active()) return
            problem?.let { throw SetupFailure(it) }
            val incoming = OwnerKeyInvitation.parse(frame)
            if (incoming.linkedUpgrade)
                throw SetupFailure(cloudText(R.string.cl_enroll_linked_code))
            if (checkpoint?.sameLibrary(incoming.issuer) == false)
                throw SetupFailure(cloudText(R.string.cl_enroll_other_invitation))
            incoming.checkFresh()
            offer = incoming
            reply = null
            message = null
        } catch (e: Exception) {
            message = (e as? SetupFailure)?.reason?.let(::cloudDiagnostic) ?: cloudText(R.string.cl_enroll_unreadable_code)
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
            // Deletion is a separate, explicitly confirmed action in Keys on this phone.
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
                    message = (e as? SetupFailure)?.reason?.takeUnless { it.matches(Regex("[A-Z_]+")) }?.let(::cloudDiagnostic)
                        ?: if (verify) cloudText(R.string.cl_enroll_approval_check)
                           else cloudText(R.string.cl_enroll_signing_failed)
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
        Text(safeStringResource(R.string.cl_enroll_cancel_confirm), style = MaterialTheme.typography.titleMedium)
        Text(safeStringResource(R.string.cl_enroll_cancel_warning))
        Button(flow::cancel, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_cancel_setup)) }
        TextButton({ cancelling = false }, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_keep_setup)) }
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
        Text(safeStringResource(R.string.cl_enroll_full_ssh), style = MaterialTheme.typography.titleMedium)
        with(ticket.issuer.binding) {
            Text("$account@$host:$port\n$root")
        }
        if (activity == null) Text(safeStringResource(R.string.cl_enroll_reopen_authentication))
        if (flow.savedName == null) {
            Text(safeStringResource(R.string.cl_enroll_account_warning))
            Text(safeStringResource(R.string.cl_enroll_hardware))
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), enabled = ready, singleLine = true,
                label = { Text(safeStringResource(R.string.cl_enroll_name)) }, isError = name.isNotEmpty() && !valid,
                supportingText = { if (name.isNotEmpty() && !valid) Text(safeStringResource(R.string.cl_enroll_name_bytes)) })
        } else Text(safeStringResource(R.string.cl_enroll_device, flow.savedName.orEmpty()))
        if (response != null && !expired) {
            Text(safeStringResource(R.string.cl_enroll_scan_direct))
            val qr = remember(response) {
                var result: CloudInviteCode? = null
                try {
                    response.render { result = CloudInviteCode.encode(it) }
                    result
                } catch (_: Exception) { null }
            }
            if (qr != null) {
                DisposableEffect(qr) { onDispose { qr.close() } }
                CloudInviteQr(qr, Modifier.widthIn(max = maxHeight), safeStringResource(R.string.cl_enroll_full_request_desc))
            } else Text(safeStringResource(R.string.cl_enroll_display_failed))
        }
        if (flow.canVerify) {
            Text(safeStringResource(R.string.cl_enroll_approval))
            Button({ activity?.let { flow.confirm(it, name, verify = true) } }, enabled = canConfirm) {
                Text(safeStringResource(R.string.cl_enroll_verify_access))
            }
        }
        if (expired) Text(safeStringResource(R.string.cl_enroll_full_expired))
        if (!expired && response == null) {
            Button({ activity?.let { flow.confirm(it, name, verify = false) } }, enabled = canConfirm) {
                Text(if (flow.canVerify) safeStringResource(R.string.cl_enroll_saved_request) else safeStringResource(R.string.cl_enroll_confirm_generate))
            }
        }
    }
    if (problem == null) TextButton({ scanning = true }, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_scan_invite)) }
    TextButton({ if (flow.pending) cancelling = true else flow.cancel() }, enabled = ready) { Text(safeStringResource(R.string.cl_enroll_cancel_setup)) }
    if (scanning) CloudJoinScanner(
        fullOwnerLink = true,
        onScan = { scanning = false; flow.scan(it) }, onDismiss = { scanning = false },
        title = safeStringResource(R.string.cl_enroll_scan_invite), cameraHint = safeStringResource(R.string.cl_enroll_camera_invite),
    )
}
