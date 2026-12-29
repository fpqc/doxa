package io.github.fpqc.doxa

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderDevice
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.launch

/** Owner and self invitations share one secure, single-use display. */
@Composable
internal fun ReaderLinkDialog(link: ReaderLinks, owner: Boolean, onDismiss: () -> Unit, onSelf: () -> Unit) {
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    val device = link.device
    val request = link.request
    val pending = link.pending
    val display = remember(link) { InvitationDisplay() }
    LifecycleStartEffect(display) {
        display.active = true
        onStopOrDispose {
            display.active = false
            display.clear()
        }
    }
    LaunchedEffect(pending) { if (pending == null) display.clear() }
    var forget by remember(link, owner, request, device) { mutableStateOf(false) }
    val dismiss = { if (!link.busy) onDismiss() }
    val title = when {
        forget -> safeStringResource(R.string.cl_enroll_remove_key_title)
        owner -> safeStringResource(R.string.cl_enroll_invite_person)
        else -> safeStringResource(R.string.cl_enroll_keys)
    }
    CloudWindow(title, { if (forget) forget = false else dismiss() }) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            val viewport = maxHeight
            val scroll = rememberScrollState()
            LaunchedEffect(pending, device, forget, link.message, link.receipt) { scroll.scrollTo(0) }
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (link.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                link.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                when {
                    forget -> {
                        Text(safeStringResource(R.string.cl_enroll_remove_reading))
                        Button({
                            scope.launch {
                                link.clear()
                                if (!link.saved) onDismiss()
                            }
                        }, enabled = !link.busy, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                            Text(safeStringResource(R.string.cl_enroll_remove_key))
                        }
                    }
                    owner && pending != null -> {
                        Text(pending.displayName + " · " + ReaderRole.from(pending.role).title, style = MaterialTheme.typography.titleMedium)
                        SingleScanInvitation(pending.invitationId, link.receipt, display, viewport,
                            link.busy || activity == null, link.message != null,
                            refresh = { activity?.let { link.checkInvitation(it, pending, cancel = false) } },
                            cancel = { activity?.let { link.checkInvitation(it, pending, cancel = true) } },
                            forget = { scope.launch { link.forgetInvitation(pending) } })
                    }
                    owner -> {
                        InvitationResult(link.receipt?.state)
                        EnrollmentRecipient(myself = false, enabled = !link.busy, switch = onSelf)
                        ChooseReader(link)
                        if (!link.existingMode || link.recovery != null) {
                            val review = link.review
                            if (link.existingMode && review.role != ReaderRole.GUEST)
                                Text(safeStringResource(R.string.cl_enroll_share_data))
                            Text(safeStringResource(R.string.cl_enroll_show_private, review.role.title))
                            if (activity == null) Text(safeStringResource(R.string.cl_enroll_reopen_owner))
                            Button({
                                if (activity != null) link.issue(activity, review, display)
                            }, Modifier.fillMaxWidth(), enabled = !link.busy && activity != null && link.canIssue) {
                                Text(safeStringResource(R.string.cl_enroll_show_invite))
                            }
                        }
                    }
                    else -> {
                        if (device != null) {
                            if (!link.verified) Text(safeStringResource(R.string.cl_enroll_saved_key))
                            if (device.role != "guest") Text(safeStringResource(R.string.cl_enroll_privacy))
                            request?.let { Text(safeStringResource(R.string.cl_enroll_current_phone, it.label), style = MaterialTheme.typography.titleSmall) }
                            ReaderDetails(device)
                            DeviceKeySecurity(device.linkIdentity(), ownerProfile = false)
                            Button({ scope.launch { link.connect() } }, enabled = !link.busy) {
                                Text(safeStringResource(R.string.cl_enroll_verify_access))
                            }
                        } else {
                            Text(safeStringResource(R.string.cl_enroll_orphan_key))
                        }
                        if (link.attached) {
                            Text(safeStringResource(R.string.cl_enroll_remove_connection))
                        } else if (request != null) {
                            TextButton({ forget = true }, enabled = !link.busy) { Text(safeStringResource(R.string.cl_enroll_remove_key)) }
                        }
                    }
                }
            }
        }
    }
}

internal enum class ReaderRole(val wire: String, private val titleId: Int, private val detailId: Int) {
    GUEST("guest", R.string.cl_enroll_guest, R.string.cl_enroll_guest_detail),
    FRIEND("friend", R.string.cl_enroll_friend, R.string.cl_enroll_friend_detail),
    MANAGER("manager", R.string.cl_enroll_manager, R.string.cl_enroll_manager_detail);
    val title get() = cloudText(titleId)
    val detail get() = cloudText(detailId)

    companion object {
        fun from(wire: String) = requireNotNull(entries.singleOrNull { it.wire == wire }) { "Invalid reader role" }
    }
}

@Composable
private fun ChooseReader(link: ReaderLinks) {
    val activity = LocalActivity.current
    val existing = link.existingMode
    val ready = !link.busy
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!existing, { if (existing) link.changeRecipient() }, label = { Text(safeStringResource(R.string.cl_enroll_new_person)) },
            enabled = ready, modifier = Modifier.weight(1f))
        FilterChip(existing, { if (!existing && activity != null) link.loadReaders(activity) },
            label = { Text(safeStringResource(R.string.cl_enroll_existing_person)) }, enabled = ready && activity != null, modifier = Modifier.weight(1f))
    }
    if (!existing) {
        ReaderForm(link)
        return
    }
    val users = link.choices
    val selected = link.recovery
    if (!users.isNullOrEmpty()) {
        var choosing by remember(users) { mutableStateOf(false) }
        Box(Modifier.fillMaxWidth()) {
            OutlinedButton({ choosing = true }, enabled = ready, modifier = Modifier.fillMaxWidth()) {
                Text(selected?.displayName ?: safeStringResource(R.string.cl_enroll_choose_person), Modifier.weight(1f))
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                for (user in users) {
                    DropdownMenuItem(text = {
                        Column {
                            Text(user.displayName)
                            Text(safeStringResource(R.string.cl_enroll_permission_id, ReaderRole.from(user.role).title, user.profileId.take(8)),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }, onClick = { choosing = false; link.selectReader(user) }, enabled = ready)
                }
            }
        }
    } else if (users != null) {
        Text(safeStringResource(R.string.cl_enroll_no_people))
    }
    if (selected != null) {
        val role = ReaderRole.from(selected.role)
        Text(selected.displayName + " · " + role.title, style = MaterialTheme.typography.titleMedium)
        Text(role.detail, style = MaterialTheme.typography.bodySmall)
        Text(safeStringResource(R.string.cl_enroll_profile_value, selected.profileId), style = MaterialTheme.typography.bodySmall)
    }
    if (ready && activity != null) TextButton({ link.loadReaders(activity) }) {
        Text(if (users == null && selected == null) safeStringResource(R.string.cl_enroll_load_people) else safeStringResource(R.string.cl_enroll_refresh_people))
    }
}

@Composable
private fun ReaderForm(link: ReaderLinks) {
    val draft = link.draft
    OutlinedTextField(draft.name, { link.editDraft(draft.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text(safeStringResource(R.string.cl_enroll_person_name)) },
        enabled = !link.busy, singleLine = true, isError = draft.invalid,
        supportingText = if (draft.invalid) ({ Text(safeStringResource(R.string.cl_enroll_shorter_name)) }) else null)
    Text(safeStringResource(R.string.cl_enroll_permission), style = MaterialTheme.typography.titleSmall)
    Column(Modifier.selectableGroup()) {
        for (option in listOf(ReaderRole.MANAGER, ReaderRole.FRIEND, ReaderRole.GUEST)) {
            Row(Modifier.fillMaxWidth().selectable(draft.role == option, enabled = !link.busy, role = Role.RadioButton,
                onClick = { link.editDraft(draft.copy(role = option)) }).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RadioButton(draft.role == option, onClick = null, enabled = !link.busy)
                Column {
                    Text(option.title, style = MaterialTheme.typography.titleSmall)
                    Text(option.detail, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun ReaderDetails(device: ReaderDevice) {
    val role = ReaderRole.from(device.role)
    Text(role.title, style = MaterialTheme.typography.titleMedium)
    Text(role.detail)
    with(device.binding) {
        Text(safeStringResource(R.string.cl_enroll_ssh_server, "$account@$host:$port", root))
        Text(safeStringResource(R.string.cl_enroll_reader_details, fingerprint, libraryId, device.profileId, device.fingerprint),
            style = MaterialTheme.typography.bodySmall)
    }
}
