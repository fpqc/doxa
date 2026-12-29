package io.github.fpqc.doxa

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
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
        CloudSection(if (reader) sftp.readers.request?.label ?: "Reader key" else "Device key")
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
    val link = if (reader == null) sftp.enrollment else sftp.readers.issuer
    CloudSection("My profile")
    val access = when {
        panel.canManage -> "Owner · Full access"
        reader != null -> reader.title
        else -> "Owner · Reduced access"
    }
    if (panel.canListOwn) {
        CloudRow("My devices", access, Icons.Default.PhoneAndroid, enabled = ready) {
            panel.open(activity, users = false)
        }
        val outstanding = link.invitationId != null
        CloudRow(if (outstanding) "Review device invitation" else "Add my device",
            if (outstanding) "Check its status or cancel it" else "Share my profile and reading history",
            Icons.Default.Add, enabled = ready) {
            if (reader == null) sftp.linking = true else sftp.readers.openLinks()
        }
    } else {
        CloudRow(sftp.readers.request?.label ?: "This phone", access, Icons.Default.PhoneAndroid)
    }
    if (panel.canManage) {
        CloudSection("Other readers")
        CloudRow("View people", "Use the Owner key to manage permissions and devices",
            Icons.Outlined.AccountCircle, enabled = ready) { panel.open(activity, users = true) }
        val saved = sftp.readers.hasSavedInvitation
        val blocked = link.invitationId != null
        if (blocked) CloudHint("Finish the invitation for your device before inviting a reader.")
        CloudRow(if (saved) "Review reader invitation" else "Invite",
            if (saved) "Check its status or cancel it" else "Add a reader or link an existing profile",
            Icons.Default.Add, enabled = ready && !blocked) {
            sftp.readers.openOwner()
            if (sftp.readers.showing) sftp.linking = true
        }
    } else if (reader != null) {
        CloudHint(reader.detail)
    } else {
        CloudHint("Use a phone with an Owner key to invite other people or change permissions.")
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
        if (panel.message == null) CloudHint(if (panel.admin) "Confirm your identity to see people and devices." else "Load your linked devices.")
        CloudRow("Try again", icon = Icons.Default.Refresh) { panel.refresh(activity) }
        return
    }
    when (val page = panel.page) {
        CloudPeoplePage.List -> {
            if (panel.admin) PeopleList(panel, roster)
            else LinkedDevices(panel, roster, null)
            CloudRow("Refresh", icon = Icons.Default.Refresh) { panel.refresh(activity) }
        }
        is CloudPeoplePage.Profile -> {
            val user = page.user
            CloudHint(user.summary())
            if (!user.isOwner && user.status == "active") {
                CloudRow("Change permission", "Applies to all linked devices", enabled = roster.pending == null) {
                    panel.show(CloudPeoplePage.Permission(user))
                }
            }
            LinkedDevices(panel, roster, user)
            CloudSection("Profile ID")
            CloudHint(user.profileId)
            if (!user.isOwner && user.status == "active") {
                CloudRow("Revoke access…", "All devices and invitations", enabled = roster.pending == null, danger = true) {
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
            if (roster.canRevoke(page)) CloudRow("Revoke device…", "Keeps other devices linked", danger = true) {
                panel.show(CloudPeoplePage.RemoveDevice(page))
            }
        }
        is CloudPeoplePage.RemoveDevice -> {
            val grant = page.device.grant
            DeviceDetails(grant, false)
            CloudHint("Only this device loses library access. Existing downloads remain. Other devices keep access.")
            if (grant.isOwner) CloudHint("An Owner key still grants SSH access. Remove its public line separately to retire this phone.")
            if (roster.canRevoke(page.device)) DangerButton("Revoke device") { panel.revoke(activity, grant) }
        }
        is CloudPeoplePage.RemoveReader -> ReviewChange(page.change) { panel.confirm(activity, page.change) }
        CloudPeoplePage.Retry -> roster.pending?.let { change ->
            ReviewChange(change) { panel.confirm(activity, change) }
        }
        CloudPeoplePage.Discard -> roster.pending?.let { change ->
            CloudHint("This clears the retry for ${change.user.displayName} on this phone. It cannot undo a change on the server. Check the current permission before making another change.")
            DangerButton("Forget local retry") { panel.discard(activity, change) }
        }
    }
}

@Composable
private fun PeopleList(panel: LibraryUsers, roster: UserRoster) {
    roster.pending?.let {
        CloudSection("Unconfirmed change")
        CloudRow("Review pending change", it.user.displayName) { panel.show(CloudPeoplePage.Retry) }
        CloudRow("Forget local retry…", danger = true) { panel.show(CloudPeoplePage.Discard) }
    }
    val names = roster.people.groupingBy { it.displayName }.eachCount()
    for ((section, rows) in listOf(
        "You" to roster.people.filter { it.isOwner },
        "Other readers" to eligibleReaders(roster.people, requireNotNull(roster.status).profileId),
        "Pending invitations" to roster.people.filter { it.status == "pending" && !it.isOwner },
        "Revoked access" to roster.people.filter { it.revoked },
    )) {
        if (rows.isEmpty()) continue
        CloudSection(section)
        for (user in rows) {
            val suffix = if (names[user.displayName] == 1) "" else " · " + user.profileId.take(8)
            CloudRow(if (user.isOwner) "My profile" else user.displayName, user.summary() + suffix, Icons.Outlined.AccountCircle) {
                panel.show(CloudPeoplePage.Profile(user))
            }
        }
    }
    Button({ panel.addReader() }, Modifier.fillMaxWidth(), enabled = roster.pending == null) { Text("Invite") }
}

private fun LibraryUser.summary(): String {
    val permission = if (isOwner) "Owner" else ReaderRole.from(role).title
    val count = if (deviceCount == 1) "1 device" else "$deviceCount devices"
    return permission + " · " + if (status == "active") count else status.replaceFirstChar(Char::uppercase)
}

@Composable
private fun LinkedDevices(panel: LibraryUsers, roster: UserRoster, user: LibraryUser?) {
    val grants = roster.devices.filter { user == null || it.profileId == user.profileId }
    CloudSection("Devices")
    if (grants.isEmpty()) CloudHint("No linked devices")
    for (grant in grants.sortedByDescending { it.grantId == roster.here }) {
        val status = when {
            grant.revoked -> "Revoked"
            grant.grantId == roster.here -> "This phone"
            grant.isOwner -> "Owner profile"
            else -> ReaderRole.from(grant.role).title
        }
        CloudRow(grant.label, status, Icons.Default.PhoneAndroid) {
            panel.show(CloudPeoplePage.Device(user, grant))
        }
    }
    if (user == null || user.isOwner)
        CloudRow("Add my device", icon = Icons.Default.Add) { panel.addMyDevice() }
    else if (user.status == "active")
        CloudRow("Add device", "Keep this profile and permission", Icons.Default.Add, enabled = roster.pending == null) {
            panel.addReader(user)
        }
}

@Composable
private fun PermissionEditor(user: LibraryUser, roster: UserRoster, save: (UserChange) -> Unit) {
    val current = ReaderRole.from(user.role)
    var role by remember(user) { mutableStateOf(current) }
    CloudSection(user.displayName)
    CloudHint(if (user.deviceCount == 1) "This change applies to one linked device."
        else "Permission applies to all ${user.deviceCount} linked devices.")
    Column(Modifier.selectableGroup()) {
        for (option in ReaderRole.entries) {
            val selected = option == role
            Surface(Modifier.fillMaxWidth().padding(vertical = 2.dp), shape = MaterialTheme.shapes.large,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.selectable(selected, role = Role.RadioButton) { role = option }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RadioButton(selected = selected, onClick = null)
                    Column(Modifier.weight(1f)) {
                        Text(option.title + if (option == current) " · Current" else "", style = MaterialTheme.typography.titleSmall)
                        Text(option.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (role != current) PermissionImpact(role)
    Button({ save(UserChange(requireNotNull(roster.status), user, role.wire)) },
        Modifier.fillMaxWidth(), enabled = role != current && roster.pending == null) { Text("Save permission") }
}

@Composable
private fun PermissionImpact(role: ReaderRole) {
    CloudHint("Earlier transfers and edits will pause for review.")
    if (role == ReaderRole.GUEST) CloudHint("Reading history stays on the server. New activity stays on each device.")
}

@Composable
private fun ReviewChange(change: UserChange, confirm: () -> Unit) {
    val user = change.user
    CloudSection(user.displayName)
    CloudHint(user.summary() + " · " + user.profileId)
    if (change.role == null) {
        CloudHint("All linked devices and open invitations lose access. Existing downloads and reading history are kept. A new invitation creates a separate profile.")
        DangerButton("Revoke access", confirm)
    } else {
        val role = ReaderRole.from(change.role)
        CloudSection(ReaderRole.from(user.role).title + " → " + role.title)
        CloudHint(role.detail)
        PermissionImpact(role)
        Button(confirm, Modifier.fillMaxWidth()) { Text("Retry permission change") }
    }
}

@Composable
private fun DeviceDetails(device: OwnerGrant, here: Boolean) {
    CloudSection(device.label + if (here) " · This phone" else "")
    CloudHint(when {
        device.revoked -> "Revoked"
        device.isOwner -> "Owner profile"
        else -> ReaderRole.from(device.role).title
    })
    if (device.enrolledAtMillis > 0) CloudHint("Linked " + DateFormat.getDateTimeInstance().format(Date(device.enrolledAtMillis)))
    CloudHint("Issued by " + device.issuer)
    Text(device.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun DangerButton(label: String, action: () -> Unit) {
    Button(action, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError)) { Text(label) }
}
