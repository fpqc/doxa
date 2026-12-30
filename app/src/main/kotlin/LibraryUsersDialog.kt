package io.github.fpqc.doxa

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontFamily
import io.github.fpqc.doxa.cloudlibrary.v4.LibraryUser
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerGrant
import java.text.DateFormat
import java.util.Date

@Composable
internal fun UserAccessEntry(sftp: LibrarySftp) {
    val reader = sftp.remote.readerRole != null
    sftp.users.standaloneDevice?.let {
        val name = if (reader) sftp.readers.request?.label else null
        CloudSection(name ?: safeStringResource(R.string.cl_enroll_reading_key))
        Text(it.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        DeviceKeySecurity(it, ownerProfile = !reader)
    }
}

/** Opening the tab is local. Only an explicit roster request may prompt for the Owner key. */
@Composable
internal fun CloudPeopleContent(sftp: LibrarySftp) {
    val activity = LocalActivity.current ?: return
    val panel = sftp.users
    val reader = sftp.remote.readerRole?.let { ReaderRole.from(it) }
    val ready = !sftp.busy && !sftp.client.working && !panel.busy && !sftp.readers.busy
    CloudSection(safeStringResource(R.string.cl_enroll_my_profile))
    val access = when {
        panel.canManage -> safeStringResource(R.string.cl_enroll_owner_full)
        reader != null -> reader.title
        else -> safeStringResource(R.string.cl_enroll_owner_library)
    }
    if (panel.canListOwn) {
        CloudRow(safeStringResource(R.string.cl_enroll_my_devices), access, Icons.Default.PhoneAndroid, enabled = ready) {
            panel.open(activity, users = false)
        }
        CloudRow(safeStringResource(R.string.cl_history), safeStringResource(R.string.cl_enroll_my_profile),
            Icons.Default.PhoneAndroid, enabled = ready) { panel.open(activity, users = false, history = true) }
        CloudRow(safeStringResource(R.string.cl_enroll_invite_device), safeStringResource(R.string.cl_enroll_share_profile),
            Icons.Default.Add, enabled = ready) {
            if (reader == null) sftp.linking = true else sftp.readers.openLinks()
        }
    } else {
        CloudRow(sftp.readers.request?.label ?: safeStringResource(R.string.cl_enroll_this_phone), access, Icons.Default.PhoneAndroid)
    }
    if (panel.canManage) {
        CloudSection(safeStringResource(R.string.cl_enroll_other_people))
        CloudRow(safeStringResource(R.string.cl_enroll_view_people), safeStringResource(R.string.cl_enroll_manage_people),
            Icons.Outlined.AccountCircle, enabled = ready) { panel.open(activity, users = true) }
        CloudRow(safeStringResource(R.string.cl_history), safeStringResource(R.string.cl_enroll_other_people),
            Icons.Outlined.AccountCircle, enabled = ready) { panel.open(activity, users = true, history = true) }
        CloudRow(safeStringResource(R.string.cl_enroll_invite_person), safeStringResource(R.string.cl_enroll_person_hint),
            Icons.Default.Add, enabled = ready) {
            sftp.readers.openOwner()
            if (sftp.readers.showing) sftp.linking = true
        }
    } else if (reader != null) {
        CloudHint(reader.detail)
    } else {
        CloudHint(safeStringResource(R.string.cl_enroll_use_owner))
    }
}

@Composable
internal fun UserAccessContent(panel: LibraryUsers) {
    val activity = LocalActivity.current ?: return
    if (panel.busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    panel.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    val roster = panel.roster
    if (roster == null) {
        if (panel.message == null) CloudHint(if (panel.admin) safeStringResource(R.string.cl_enroll_auth_hint) else safeStringResource(R.string.cl_enroll_load_devices))
        if (panel.page == CloudPeoplePage.Invitations && panel.tracked)
            CloudRow(safeStringResource(R.string.cl_enroll_check_invite)) { panel.reviewSaved() }
        return
    }
    when (val page = panel.page) {
        CloudPeoplePage.List -> {
            if (panel.admin) PeopleList(panel, roster)
            else LinkedDevices(panel, roster, null)
            if (!panel.admin) InvitationEntry(panel)
        }
        CloudPeoplePage.Invitations -> {
            InvitationRows(panel, roster)
        }
        is CloudPeoplePage.Profile -> {
            val user = page.user
            CloudHint(user.summary())
            if (!user.isOwner && user.status == "active") {
                CloudRow(safeStringResource(R.string.cl_enroll_change_permission), safeStringResource(R.string.cl_enroll_applies_all), enabled = roster.pending == null) {
                    panel.show(CloudPeoplePage.Permission(user))
                }
            }
            LinkedDevices(panel, roster, user)
            CloudSection(safeStringResource(R.string.cl_enroll_profile_id))
            CloudHint(user.profileId)
            if (!user.isOwner && user.status == "active") {
                CloudRow(safeStringResource(R.string.cl_enroll_revoke_person), safeStringResource(R.string.cl_enroll_all_devices), enabled = roster.pending == null, danger = true) {
                    panel.show(CloudPeoplePage.RemoveReader(UserChange(requireNotNull(roster.status), user, null)))
                }
            }
        }
        is CloudPeoplePage.Permission -> PermissionEditor(page.user, roster) { panel.confirm(activity, it) }
        is CloudPeoplePage.Device -> {
            val grant = page.grant
            val here = grant.grantId == roster.here
            DeviceDetails(grant, here)
            if (here) DeviceKeySecurity(panel.localDevice(grant), ownerProfile = grant.isOwner)
            if (roster.canRevoke(page)) CloudRow(safeStringResource(R.string.cl_enroll_revoke_device), safeStringResource(R.string.cl_enroll_other_devices), danger = true) {
                panel.show(CloudPeoplePage.RemoveDevice(page))
            }
        }
        is CloudPeoplePage.RemoveDevice -> {
            val grant = page.device.grant
            DeviceDetails(grant, false)
            CloudHint(safeStringResource(R.string.cl_enroll_device_impact))
            if (grant.isOwner) CloudHint(safeStringResource(R.string.cl_enroll_ssh_warning))
            if (roster.canRevoke(page.device)) DangerButton(safeStringResource(R.string.cl_enroll_revoke_device)) { panel.revoke(activity, grant) }
        }
        is CloudPeoplePage.RemoveReader -> ReviewChange(page.change) { panel.confirm(activity, page.change) }
        CloudPeoplePage.Retry -> roster.pending?.let { change ->
            ReviewChange(change) { panel.confirm(activity, change) }
        }
        CloudPeoplePage.Discard -> roster.pending?.let { change ->
            CloudHint(safeStringResource(R.string.cl_enroll_discard_hint, change.user.displayName))
            DangerButton(safeStringResource(R.string.cl_enroll_discard)) { panel.discard(activity, change) }
        }
    }
}

@Composable
private fun PeopleList(panel: LibraryUsers, roster: UserRoster) {
    roster.pending?.let {
        CloudSection(safeStringResource(R.string.cl_enroll_unconfirmed_change))
        CloudRow(safeStringResource(R.string.cl_enroll_pending_change), it.user.displayName) { panel.show(CloudPeoplePage.Retry) }
        CloudRow(safeStringResource(R.string.cl_enroll_discard), danger = true) { panel.show(CloudPeoplePage.Discard) }
    }
    val names = roster.people.groupingBy { it.displayName }.eachCount()
    for ((section, rows) in listOf(
        safeStringResource(R.string.cl_enroll_you) to roster.people.filter { it.isOwner },
        safeStringResource(R.string.cl_enroll_other_people) to eligibleReaders(roster.people, requireNotNull(roster.status).profileId),
        safeStringResource(R.string.cl_enroll_pending) to roster.people.filter { it.status == "pending" && !it.isOwner },
        safeStringResource(R.string.cl_enroll_revoked_access) to roster.people.filter { it.revoked },
    )) {
        if (rows.isEmpty()) continue
        CloudSection(section)
        for (user in rows) {
            val suffix = if (names[user.displayName] == 1) "" else " · " + user.profileId.take(8)
            CloudRow(if (user.isOwner) safeStringResource(R.string.cl_enroll_my_profile) else user.displayName, user.summary() + suffix, Icons.Outlined.AccountCircle) {
                panel.show(CloudPeoplePage.Profile(user))
            }
        }
        if (rows.first().isOwner) InvitationEntry(panel)
    }
}

@Composable
private fun LibraryUser.summary(): String {
    val permission = if (isOwner) safeStringResource(R.string.cl_enroll_owner) else ReaderRole.from(role).title
    val count = if (deviceCount == 1) safeStringResource(R.string.cl_enroll_one_device) else safeStringResource(R.string.cl_enroll_device_count, deviceCount)
    val detail = when (status) {
        "active" -> count
        "pending" -> safeStringResource(R.string.cl_enroll_awaiting)
        else -> safeStringResource(R.string.cl_enroll_revoked)
    }
    return permission + " · " + detail
}

@Composable
private fun LinkedDevices(panel: LibraryUsers, roster: UserRoster, user: LibraryUser?) {
    val grants = roster.devices.filter { user == null || it.profileId == user.profileId }
    CloudSection(safeStringResource(R.string.cl_enroll_devices))
    if (grants.isEmpty()) CloudHint(safeStringResource(R.string.cl_enroll_empty_devices))
    for (grant in grants.sortedByDescending { it.grantId == roster.here }) {
        val status = when {
            grant.revoked -> safeStringResource(R.string.cl_enroll_revoked)
            grant.grantId == roster.here -> safeStringResource(R.string.cl_enroll_this_phone)
            grant.isOwner -> safeStringResource(R.string.cl_enroll_owner_profile)
            else -> ReaderRole.from(grant.role).title
        }
        CloudRow(grant.label, status, Icons.Default.PhoneAndroid) {
            panel.show(CloudPeoplePage.Device(user, grant))
        }
    }
    if (user == null || user.isOwner)
        CloudRow(safeStringResource(R.string.cl_enroll_invite_device), icon = Icons.Default.Add) { panel.addMyDevice() }
    else if (user.status == "active")
        CloudRow(safeStringResource(R.string.cl_enroll_invite_device), safeStringResource(R.string.cl_enroll_keep_profile), Icons.Default.Add, enabled = roster.pending == null) {
            panel.addReader(user)
        }
}

@Composable
private fun PermissionEditor(user: LibraryUser, roster: UserRoster, save: (UserChange) -> Unit) {
    val current = ReaderRole.from(user.role)
    var role by remember(user) { mutableStateOf(current) }
    CloudSection(user.displayName)
    CloudHint(if (user.deviceCount == 1) safeStringResource(R.string.cl_enroll_applies_one)
        else safeStringResource(R.string.cl_enroll_applies_count, user.deviceCount))
    Column(Modifier.selectableGroup()) {
        for (option in ReaderRole.entries) {
            val selected = option == role
            Surface(Modifier.fillMaxWidth().padding(vertical = 2.dp), shape = MaterialTheme.shapes.large,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.selectable(selected, role = Role.RadioButton) { role = option }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RadioButton(selected = selected, onClick = null)
                    Column(Modifier.weight(1f)) {
                        Text(if (option == current) safeStringResource(R.string.cl_enroll_current_permission, option.title) else option.title, style = MaterialTheme.typography.titleSmall)
                        Text(option.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (role != current) PermissionImpact(role)
    Button({ save(UserChange(requireNotNull(roster.status), user, role.wire)) },
        Modifier.fillMaxWidth(), enabled = role != current && roster.pending == null) { Text(safeStringResource(R.string.cl_enroll_save_permission)) }
}

@Composable
private fun PermissionImpact(role: ReaderRole) {
    CloudHint(safeStringResource(R.string.cl_enroll_pause))
    if (role == ReaderRole.GUEST) CloudHint(safeStringResource(R.string.cl_enroll_stays_local))
}

@Composable
private fun ReviewChange(change: UserChange, confirm: () -> Unit) {
    val user = change.user
    CloudSection(user.displayName)
    CloudHint(user.summary() + " · " + user.profileId)
    if (change.role == null) {
        CloudHint(safeStringResource(R.string.cl_enroll_remove_person_impact))
        DangerButton(safeStringResource(R.string.cl_enroll_revoke_person), confirm)
    } else {
        val role = ReaderRole.from(change.role)
        CloudSection(ReaderRole.from(user.role).title + " → " + role.title)
        CloudHint(role.detail)
        PermissionImpact(role)
        Button(confirm, Modifier.fillMaxWidth()) { Text(safeStringResource(R.string.cl_enroll_retry_permission)) }
    }
}

@Composable
private fun DeviceDetails(device: OwnerGrant, here: Boolean) {
    CloudSection(if (here) safeStringResource(R.string.cl_enroll_current_phone, device.label) else device.label)
    CloudHint(when {
        device.revoked -> safeStringResource(R.string.cl_enroll_revoked)
        device.isOwner -> safeStringResource(R.string.cl_enroll_owner_profile)
        else -> ReaderRole.from(device.role).title
    })
    if (device.enrolledAtMillis > 0) CloudHint(safeStringResource(R.string.cl_enroll_linked_at, DateFormat.getDateTimeInstance().format(Date(device.enrolledAtMillis))))
    CloudHint(safeStringResource(R.string.cl_enroll_issued_by, device.issuer))
    Text(device.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun DangerButton(label: String, action: () -> Unit) {
    Button(action, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError)) { Text(label) }
}

@Composable
private fun InvitationEntry(panel: LibraryUsers) {
    val activity = LocalActivity.current ?: return
    CloudRow(safeStringResource(R.string.cl_history), icon = Icons.Default.Email) { panel.invitations(activity) }
}

@Composable
private fun InvitationRows(panel: LibraryUsers, roster: UserRoster) {
    val activity = LocalActivity.current ?: return
    val rows = roster.invitations
    if (rows == null) {
        CloudHint(safeStringResource(R.string.cl_enroll_auth_hint))
        return
    }
    val date = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    var selected by remember(roster) { mutableStateOf<String?>(null) }
    if (rows.isEmpty()) CloudHint(safeStringResource(R.string.cl_history_empty))
    for (row in rows) {
        val status = safeStringResource(when (row.state) {
            "confirmed" -> R.string.cl_history_accepted
            "expired" -> R.string.cl_history_expired
            "cancelled" -> R.string.cl_history_cancelled
            "disputed" -> R.string.cl_enroll_disputed
            else -> R.string.cl_enroll_awaiting
        })
        val name = row.displayName ?: safeStringResource(R.string.cl_enroll_my_profile)
        val grant = roster.devices.singleOrNull { it.grantId == row.grantId && it.profileId == row.profileId }
        val action: (() -> Unit)? = when {
            row.open -> ({ selected = if (selected == row.invitationId) null else row.invitationId })
            grant != null -> ({ panel.show(CloudPeoplePage.Device(roster.people.singleOrNull { it.profileId == row.profileId }, grant)) })
            else -> null
        }
        CloudRow(name + " · " + status, ReaderRole.from(row.role).title + " · " + date.format(Date(row.createdAtMillis)), onClick = action)
        if (selected == row.invitationId) {
            CloudRow(safeStringResource(R.string.cl_enroll_check_invite)) { panel.reviewInvitation(activity, row, false) }
            if (row.state != "approved") CloudRow(safeStringResource(R.string.cl_enroll_cancel_invite), danger = true) {
                panel.reviewInvitation(activity, row, true)
            }
        }
    }
    if (panel.tracked && rows.none { panel.tracks(it.invitationId) })
        CloudRow(safeStringResource(R.string.cl_enroll_check_invite)) { panel.reviewSaved() }
}
