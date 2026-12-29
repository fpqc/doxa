package io.github.fpqc.doxa

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.fpqc.doxa.cloudlibrary.v3.HelperBundle
import io.github.fpqc.doxa.cloudlibrary.v4.SetupKeyReview
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Only public data from the setup login survives its independently verified replacement. */
internal class VerifiedSetupKey private constructor(val target: SftpDestination, val owner: CloudKey, val publicData: String) {
    val fingerprint = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(
        MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(publicData)))

    init {
        require(owner.canInstallFromSetup(target) && owner.fingerprint != fingerprint)
    }

    companion object {
        suspend fun afterLogin(
            target: SftpDestination, owner: CloudKey, setupPublicData: String?, verifyOwner: suspend () -> Unit,
        ): VerifiedSetupKey? {
            verifyOwner()
            return setupPublicData?.let { VerifiedSetupKey(target, owner, it) }
        }
    }
}

/** In-memory, tied to a single owner login and the exact line the server returned. */
internal class SetupRemoval(val setup: VerifiedSetupKey, val review: SetupKeyReview) {
    init {
        require(review.host == setup.target.host && review.port == setup.target.port && review.user == setup.target.user)
        require(review.setupFingerprint == setup.fingerprint)
    }

    fun approved(current: SetupRemoval?, key: CloudKey?, exclusive: Boolean) =
        exclusive && current === this && key == setup.owner
}

internal suspend fun CloudVault.inspectSetupKey(
    source: VerifiedSetupKey, bundle: HelperBundle, guard: () -> Unit,
): SetupRemoval = withContext(Dispatchers.IO) {
    val key = source.owner
    val checkAccess = {
        guard()
        check(admin == key && !forgettingOwner)
    }
    checkAccess()
    val login = fullLogin(key.binding, checkAccess)
    val review = login.inspectSetupKey(key.id, key.publicData, source.publicData, bundle, true, checkAccess)
    checkAccess()
    SetupRemoval(source, review)
}

internal suspend fun CloudVault.removeSetupKey(
    expected: SetupRemoval, bundle: HelperBundle, guard: () -> Unit,
) = withContext(Dispatchers.IO) {
    val key = expected.setup.owner
    guard()
    checkOwnerHardware(key)
    val login = fullLogin(key.binding, guard)
    guard()
    login.removeSetupKey(expected.review, confirmed = true, exclusive = true,
        bundle = bundle, installApproved = true, guard = guard)
}

@Composable
internal fun KeyHelperConsent() {
    Text(safeStringResource(R.string.cl_setup_utility),
        style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun SetupKeyDialog(sftp: LibrarySftp, activity: Activity, expected: SetupRemoval) {
    val target = expected.setup.target
    var exclusive by remember(expected) { mutableStateOf(false) }
    val keep = { sftp.keepSetupKey(expected) }
    AlertDialog(
        onDismissRequest = keep,
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(safeStringResource(R.string.cl_setup_verified)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(safeStringResource(R.string.cl_setup_signed_in))
                Text(safeStringResource(R.string.cl_setup_keep_question), style = MaterialTheme.typography.titleMedium)
                Text("${target.user}@${target.host}:${target.port}")
                Text(expected.review.setupFingerprint, style = MaterialTheme.typography.bodySmall)
                Text(safeStringResource(R.string.cl_setup_comment), style = MaterialTheme.typography.labelMedium)
                Text(if (expected.review.comment.isBlank()) safeStringResource(R.string.cl_setup_none)
                    else expected.review.comment, style = MaterialTheme.typography.bodySmall,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(safeStringResource(R.string.cl_setup_matched))
                Text(safeStringResource(R.string.cl_setup_other_devices),
                    color = MaterialTheme.colorScheme.error)
                KeyHelperConsent()
                Row(Modifier.fillMaxWidth().toggleable(exclusive, enabled = !sftp.busy, role = Role.Checkbox,
                    onValueChange = { exclusive = it }), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(exclusive, null, enabled = !sftp.busy)
                    Text(safeStringResource(R.string.cl_setup_another_login),
                        Modifier.padding(start = 8.dp))
                }
                if (sftp.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(keep, enabled = !sftp.busy) { Text(safeStringResource(R.string.cl_setup_keep_ssh)) }
        },
        dismissButton = {
            TextButton({
                sftp.authorization.lock()
                sftp.authenticate(activity, target) {
                    if (expected.approved(sftp.setupRemoval, sftp.vault.admin, exclusive))
                        sftp.deauthorizeSetupKey(expected, exclusive)
                }
            }, enabled = !sftp.busy && exclusive, colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.error)) {
                Text(safeStringResource(R.string.cl_setup_revoke_ssh))
            }
        },
    )
}
