package io.github.fpqc.doxa

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.cloudlibrary.v3.ConnectionState
import io.github.fpqc.doxa.cloudlibrary.v3.Mode

internal val LibrarySftp.hasCloudServer: Boolean
    get() = users.canManage || handoff.available ||
        (remote.state?.mode == Mode.SFTP && remote.readerRole == null && !readers.saved)

internal enum class ServerLight { CONFIRMED, UNKNOWN, NEUTRAL }

internal data class ServerCheck(
    val label: String, val value: String, val light: ServerLight, val evidence: String,
)

// Only a verified session can supply current observations. Neither an account name
// nor the presence of a key proves the server's isolation or backup arrangements.
internal fun cloudServerChecks(saved: ConnectionState?, connected: ConnectionState?): List<ServerCheck> {
    val helper = cloudText(R.string.cl_lib_cloud_librarian)
    val current = connected?.takeIf { it == saved && it.readerRole == null }
    val librarian = when {
        current == null -> ServerCheck(helper, cloudText(R.string.cl_lib_offline_e01fa), ServerLight.NEUTRAL,
            cloudText(R.string.cl_lib_reconnect_to_this_library_to_check_the_current))
        current.mode == Mode.SFTP -> ServerCheck(helper, cloudText(R.string.cl_lib_personal_sftp), ServerLight.NEUTRAL,
            cloudText(R.string.cl_lib_this_phone_is_using_sftp_directly_use_only))
        current.mode == Mode.RESTRICTED && current.rootId != null && current.profileKey != null &&
            current.grantId != null && current.grantFingerprint != null ->
            ServerCheck(helper, cloudText(R.string.cl_lib_active), ServerLight.CONFIRMED,
                cloudText(R.string.cl_lib_cloud_librarian_answered_for_this_library_and_folder))
        else -> ServerCheck(helper, cloudText(R.string.cl_lib_unverified), ServerLight.UNKNOWN,
            cloudText(R.string.cl_lib_reconnect_to_confirm_the_helper_and_the_library))
    }
    val keys = if (librarian.light == ServerLight.CONFIRMED)
        ServerCheck(cloudText(R.string.cl_lib_ssh_key_management), cloudText(R.string.cl_lib_doxa_key_file), ServerLight.NEUTRAL,
            cloudText(R.string.cl_lib_doxa_uses_authorized_keys_with_qr_invitations_enabled))
    else ServerCheck(cloudText(R.string.cl_lib_ssh_key_management), cloudText(R.string.cl_lib_unavailable), ServerLight.NEUTRAL,
        cloudText(R.string.cl_lib_key_management_for_invitations_requires_an_active_cloud))
    return listOf(
        librarian, keys,
        ServerCheck(cloudText(R.string.cl_lib_virtual_environment), cloudText(R.string.cl_lib_unverified), ServerLight.UNKNOWN,
            cloudText(R.string.cl_lib_doxa_cannot_tell_if_this_server_runs_in)),
        ServerCheck(cloudText(R.string.cl_lib_dedicated_account), cloudText(R.string.cl_lib_unverified), ServerLight.UNKNOWN,
            cloudText(R.string.cl_lib_doxa_cannot_tell_who_else_uses_this_login)),
        ServerCheck(cloudText(R.string.cl_lib_independent_backup), cloudText(R.string.cl_lib_unverified), ServerLight.UNKNOWN,
            cloudText(R.string.cl_lib_keep_a_separate_backup_the_library_account_cannot)),
    )
}

@Composable
internal fun CloudServerContent(sftp: LibrarySftp, page: CloudPage, go: (CloudPage) -> Unit) {
    if (!sftp.hasCloudServer) return
    val state = sftp.remote.state
    val session = sftp.remote.provider?.state?.takeIf { sftp.connected }
    val checks = cloudServerChecks(state, session)
    val details = page == CloudPage.STATUS
    if (!details) CloudSection(cloudText(R.string.cl_lib_security_status))
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(vertical = 4.dp)) {
            for (check in checks) ServerCheckRow(check, details) { go(CloudPage.STATUS) }
        }
    }
    if (details) {
        CloudHint(cloudText(R.string.cl_lib_these_checks_describe_the_current_configuration_they_cannot))
        return
    }
    CloudSection(cloudText(R.string.cl_lib_manage))
    if (sftp.client.canManageLibrary)
        CloudRow(cloudText(R.string.cl_lib_library_health), cloudText(R.string.cl_lib_rebuild_or_verify), Icons.Default.Favorite) { go(CloudPage.HEALTH) }
    CloudRow(cloudText(R.string.cl_lib_sharing), if (state?.mode == Mode.SFTP) cloudText(R.string.cl_lib_personal_sftp) else cloudText(R.string.cl_lib_cloud_librarian),
        Icons.Default.Share) { go(CloudPage.SHARING) }
    CloudRow(cloudText(R.string.cl_lib_connection), state?.binding?.host, Icons.Default.Cloud) { go(CloudPage.CONNECTION) }
    CloudRow(cloudText(R.string.cl_lib_keys_on_this_phone), icon = Icons.Default.Lock) { go(CloudPage.KEYS) }
}

@Composable
private fun ServerCheckRow(check: ServerCheck, details: Boolean, open: () -> Unit) {
    val action = if (details) Modifier.semantics(mergeDescendants = true) {}
        else Modifier.clickable(role = Role.Button, onClickLabel = cloudText(R.string.cl_lib_view_security_status), onClick = open)
    Column(Modifier.fillMaxWidth().then(action).padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(Modifier.heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
            ServerPinhole(check.light)
            Spacer(Modifier.width(6.dp))
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(Modifier.weight(1f)) {
                if (maxWidth < 250.dp * fontScale) {
                    Column {
                        Text(check.label, style = MaterialTheme.typography.bodyLarge)
                        Text(check.value, style = MaterialTheme.typography.bodyMedium, color = muted)
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(check.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        Text(check.value, textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium, color = muted)
                    }
                }
            }
        }
        if (details) Text(check.evidence, Modifier.padding(start = 32.dp, bottom = 10.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ServerPinhole(light: ServerLight) {
    val dark = MaterialTheme.colorScheme.surfaceContainerLow.luminance() < .5f
    val tint = when (light) {
        ServerLight.CONFIRMED -> if (dark) Color(0xFF2EFF82) else Color(0xFF087942)
        ServerLight.UNKNOWN -> if (dark) Color(0xFFFFB824) else Color(0xFFAD6100)
        ServerLight.NEUTRAL -> MaterialTheme.colorScheme.outline
    }
    Canvas(Modifier.size(26.dp)) {
        val radius = size.minDimension / 2
        if (light != ServerLight.NEUTRAL) {
            drawCircle(Brush.radialGradient(
                0f to tint, .17f to tint.copy(alpha = .94f), .35f to tint.copy(alpha = .37f),
                .65f to tint.copy(alpha = .10f), 1f to tint.copy(alpha = 0f),
                center = center, radius = radius,
            ))
        }
        drawCircle(tint, radius = 2.2.dp.toPx())
        drawCircle(Color.White.copy(alpha = if (dark) .92f else .68f), radius = 1.3.dp.toPx())
    }
}
