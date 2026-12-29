package io.github.fpqc.doxa

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.cloudlibrary.v3.OwnerPlan
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerBootstrap
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerDevice
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerStatus
import kotlinx.coroutines.CancellationException

internal fun validRecoveryLabel(label: String) = label.isNotBlank() && label.none(Char::isISOControl) &&
    runCatching { label.encodeToByteArray(throwOnInvalidSequence = true).size <= 64 }.getOrDefault(false)

/** A retry always uses the public key, grant and name recorded before the first remote write. */
internal suspend fun OwnerBootstrap.recoverPhone(
    status: OwnerStatus, link: CloudEnrollment, label: String, confirmed: Boolean, enableLinks: Boolean,
    authorize: () -> Unit, pair: (OwnerDevice) -> Unit,
) {
    if (!confirmed || !status.gated || status.revision % 2L != 0L || !validRecoveryLabel(label))
        throw SetupFailure(cloudText(R.string.cl_enroll_check_recovery))
    authorize()
    val device = link.recoveryDevice(status, label)
    // Check that the restricted alias still exists before publishing its public key.
    link.owner()
    authorize()
    pair(device)
    try {
        val current = if (enableLinks) this.enableLinks(status, approved = true, exclusive = true) else status
        authorize()
        recover(current, device, label, approved = true)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val hint = when {
            e is SetupFailure && e.reason == "DENIED" && !enableLinks ->
                cloudText(R.string.cl_enroll_enable_qr)
            e is SetupFailure && e.reason == "CONFLICT" ->
                cloudText(R.string.cl_enroll_check_grant)
            e is SetupFailure && !e.reason.matches(Regex("[A-Z_]+")) -> cloudDiagnostic(e.reason)
            else -> cloudText(R.string.cl_enroll_check_section)
        }
        throw SetupFailure(cloudText(R.string.cl_enroll_unknown_recovery, hint))
    }
}

@Composable
internal fun OwnerRecoveryDialog(sftp: LibrarySftp, request: OwnerPlan) {
    val pending = sftp.enrollment.recoveryLabel
    val available = sftp.signedInWithOwnerKey
    var name by remember(request) { mutableStateOf(pending.orEmpty()) }
    var confirmed by remember(request) { mutableStateOf(false) }
    var enableLinks by remember(request) { mutableStateOf(false) }
    val valid = validRecoveryLabel(name.trim())
    val dismiss = { if (!sftp.busy) sftp.cancelRequest() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(safeStringResource(R.string.cl_enroll_recover)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                with(request.binding) {
                    Text("$account@$host:$port$root")
                    Text(safeStringResource(R.string.cl_enroll_library, libraryId), style = MaterialTheme.typography.bodySmall)
                }
                Text(safeStringResource(R.string.cl_enroll_owner_id, request.profileId), style = MaterialTheme.typography.bodySmall)
                if (pending == null) {
                    Text(safeStringResource(R.string.cl_enroll_linked_hint))
                }
                if (!available) {
                    Text(safeStringResource(R.string.cl_enroll_recovery_key))
                } else {
                    Text(safeStringResource(R.string.cl_enroll_recover_hint))
                    if (pending == null) {
                        OutlinedTextField(name, { name = it }, enabled = !sftp.busy, singleLine = true,
                            label = { Text(safeStringResource(R.string.cl_enroll_name)) }, isError = name.isNotEmpty() && !valid,
                            supportingText = { if (name.isNotEmpty() && !valid) Text(safeStringResource(R.string.cl_enroll_name_bytes)) })
                    } else {
                        Text(safeStringResource(R.string.cl_enroll_device, pending))
                        Text(sftp.enrollment.device?.fingerprint.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                    Row {
                        Checkbox(enableLinks, { enableLinks = it }, enabled = !sftp.busy)
                        Text(safeStringResource(R.string.cl_enroll_enable_hint))
                    }
                    Row {
                        Checkbox(confirmed, { confirmed = it }, enabled = !sftp.busy)
                        Text(safeStringResource(R.string.cl_enroll_consent))
                    }
                }
            }
        },
        confirmButton = {
            if (available) TextButton({
                sftp.approveRemote(request, confirmed, enableLinks, name.trim())
            }, enabled = confirmed && valid && !sftp.busy) {
                Text(safeStringResource(R.string.cl_enroll_recover))
            }
        },
        dismissButton = { TextButton(dismiss, enabled = !sftp.busy) { Text(safeStringResource(R.string.cl_enroll_close)) } },
    )
}
