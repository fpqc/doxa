package io.github.fpqc.doxa

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import java.text.DateFormat
import java.util.Date

@Composable
internal fun CloudActivityContent(
    sftp: LibrarySftp,
    page: CloudPage,
    go: (CloudPage) -> Unit,
    close: () -> Unit,
) {
    val client = sftp.client
    when (page) {
        CloudPage.ACTIVITY -> ActivityRows(sftp, go)
        CloudPage.TRANSFER -> TransferDetails(sftp, close)
        CloudPage.PREFERENCES -> if (client.canManageLibrary) TransferPreferences(client)
        CloudPage.HEALTH, CloudPage.VERIFY, CloudPage.ISSUES -> CloudHealthContent(client, page, go)
        else -> Unit
    }
}

@Composable
private fun ActivityRows(sftp: LibrarySftp, go: (CloudPage) -> Unit) {
    val client = sftp.client
    val transfers = sftp.transfers
    val active = transfers.active
    val pending = transfers.rows.values.filter { it.step != TransferStep.COMPLETE }
        .sortedWith(compareBy({ it.id != active }, { it.step == TransferStep.QUEUED }, { it.title }))
    val recent = transfers.recent.filter { (transfers.rows[it.id]?.step ?: TransferStep.COMPLETE) == TransferStep.COMPLETE }
    if (pending.isNotEmpty()) {
        CloudSection(if (active == null) cloudText(R.string.cl_lib_pending) else cloudText(R.string.cl_lib_in_progress))
        var limit by remember(client.library) { mutableIntStateOf(12) }
        pending.take(limit).forEach { TransferRow(it, transfers, go) }
        if (pending.size > limit) {
            CloudRow(cloudText(R.string.cl_lib_show_more_transfers), cloudText(R.string.cl_lib_remaining, pending.size - limit), Icons.Default.ExpandMore) { limit += 12 }
        }
    }
    if (recent.isNotEmpty()) {
        CloudSection(cloudText(R.string.cl_lib_recent))
        recent.forEach { TransferRow(it, transfers, go) }
    }
    if (pending.isEmpty() && recent.isEmpty()) CloudHint(cloudText(R.string.cl_lib_your_uploads_and_downloads_will_appear_here))
    CloudSection(cloudText(R.string.cl_lib_library))
    val inventory = client.index
    val title = inventory?.books?.size?.let { if (it == 1) cloudText(R.string.cl_lib_1_book) else cloudText(R.string.cl_lib_books, it) } ?: cloudText(R.string.cl_lib_refresh_library)
    val updated = inventory?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it.checked)) }
    val ready = sftp.connected && !sftp.busy && !client.refreshing
    CloudRow(title, updated?.let { cloudText(R.string.cl_lib_last_updated, it) }, Icons.Default.Refresh, enabled = ready) {
        client.pullInventory()
    }
    client.catalogMessage?.let { CloudHint(it) }
    if (active == null && !client.refreshing) LibraryProgress(client)
    if (client.canManageLibrary) {
        val settings = if (sftp.remote.state?.mode == Mode.SFTP) cloudText(R.string.cl_lib_wi_fi_imports_and_verification) else cloudText(R.string.cl_lib_wi_fi_and_imports)
        CloudRow(cloudText(R.string.cl_lib_transfer_preferences), settings, Icons.Default.Settings) { go(CloudPage.PREFERENCES) }
        if (!sftp.hasCloudServer) {
            CloudRow(cloudText(R.string.cl_lib_library_health), cloudText(R.string.cl_lib_rebuild_or_verify), Icons.Default.Info) { go(CloudPage.HEALTH) }
        }
    } else if (!client.canSyncReading) {
        CloudHint(cloudText(R.string.cl_lib_progress_annotations_and_shelves_stay_on_this_phone))
    }
    if (client.reading.conflicts.isNotEmpty()) CloudSection(cloudText(R.string.cl_lib_note_conflicts))
    for (note in client.reading.conflicts) {
        CloudRow(sftp.catalog.value.books[note.id]?.name ?: cloudText(R.string.cl_lib_note), cloudText(R.string.cl_lib_review_versions), Icons.Default.Info) {
            client.reading.reviewing = note
        }
    }
    if (client.hidden.isNotEmpty()) CloudSection(cloudText(R.string.cl_lib_hidden_books))
    for (id in client.hidden) {
        CloudRow(sftp.catalog.value.books[id]?.name ?: id.take(12), cloudText(R.string.cl_lib_unhide), Icons.Default.Visibility) {
            client.hide(id, false)
        }
    }
}

@Composable
private fun TransferRow(row: TransferView, display: TransferDisplay, go: (CloudPage) -> Unit) {
    val pending = row.step != TransferStep.COMPLETE
    val summary = if (pending) row.phase else if (row.upload) cloudText(R.string.cl_lib_upload_complete) else cloudText(R.string.cl_lib_download_complete)
    val progress = if (row.step == TransferStep.ACTIVE && row.total > 0)
        " · " + ((row.bytes.toDouble() / row.total).coerceIn(0.0, 1.0) * 100).toInt() + "%" else ""
    val icon = if (!pending) Icons.Default.DownloadDone else if (row.upload) Icons.Default.Upload else Icons.Default.Download
    CloudRow(row.title, summary + progress, icon) {
        display.focus = row.id
        go(CloudPage.TRANSFER)
    }
}

@Composable
private fun TransferDetails(sftp: LibrarySftp, close: () -> Unit) {
    val display = sftp.transfers
    val row = display.find(display.focus)
    if (row == null) {
        CloudHint(cloudText(R.string.cl_lib_this_transfer_has_left_recent_activity_return_to))
        return
    }
    val client = sftp.client
    val context = LocalContext.current
    val upload = row.upload
    val action = if (upload) cloudText(R.string.cl_lib_upload) else cloudText(R.string.cl_lib_download)
    val icon = if (upload) Icons.Default.Upload else Icons.Default.Download
    when (row.step) {
        TransferStep.COMPLETE -> {
            CloudRow(row.title, cloudText(R.string.cl_lib_complete, action), icon)
            val catalog by sftp.catalog.collectAsState()
            val book = catalog.books[row.id]
            if (sftp.connected && client.liveCatalog && book != null && catalog.verified[row.id] == book.id) {
                CloudRow(cloudText(R.string.cl_lib_original_bytes_verified), cloudText(R.string.cl_lib_the_remote_file_matches_this_device), Icons.Default.Check)
            }
            if (row.total > 0) CloudHint(Formatter.formatFileSize(context, row.total))
        }
        TransferStep.ACTIVE -> {
            CloudRow(row.title, row.phase, icon)
            if (row.total > 0) {
                LinearProgressIndicator(progress = { (row.bytes.toFloat() / row.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth())
                CloudHint(buildString {
                    append(Formatter.formatShortFileSize(context, row.bytes))
                    append(" / " + Formatter.formatShortFileSize(context, row.total))
                    if (row.rate > 0) append(" · " + Formatter.formatShortFileSize(context, row.rate) + "/s")
                })
            } else LinearProgressIndicator(Modifier.fillMaxWidth())
            CloudRow(if (upload) cloudText(R.string.cl_lib_cancel_upload) else cloudText(R.string.cl_lib_cancel_download),
                if (upload) cloudText(R.string.cl_lib_keep_the_local_file) else cloudText(R.string.cl_lib_keep_the_remote_file), Icons.Default.Close,
                enabled = client.working && display.active == row.id) {
                if (display.active == row.id) client.cancel()
            }
        }
        TransferStep.FAILED, TransferStep.WAITING, TransferStep.QUEUED -> {
            CloudRow(row.title, action, icon)
            CloudHint(row.phase)
            if (upload && !client.canManageLibrary) {
                CloudHint(cloudText(R.string.cl_lib_only_a_manager_or_owner_can_upload_your))
                CloudRow(cloudText(R.string.cl_lib_reconnect), icon = Icons.Default.Refresh,
                    enabled = sftp.connected && !client.working && !sftp.busy) { client.pullInventory() }
            } else {
                val label = when {
                    !sftp.connected -> cloudText(R.string.cl_lib_sign_in_to_resume)
                    row.step == TransferStep.FAILED -> cloudText(R.string.cl_lib_retry)
                    else -> cloudText(R.string.cl_lib_resume)
                }
                CloudRow(label, icon = Icons.Default.Refresh, enabled = !client.working && !sftp.busy) {
                    if (display.find(row.id) === row) {
                        close()
                        client.retryTransfer(row.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferPreferences(client: PrimaryLibrary) {
    CloudSection(cloudText(R.string.cl_lib_when_i_add_a_book))
    val key = client.pref("import")
    var choice by remember(client, key) { mutableStateOf(client.prefs.getString(key, null)) }
    Column(Modifier.selectableGroup()) {
        for ((value, label) in listOf(null to cloudText(R.string.cl_lib_ask_each_time), "device" to cloudText(R.string.cl_lib_only_on_this_device), "upload" to cloudText(R.string.cl_lib_upload_to_cloud))) {
            val selected = value == choice
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(selected, role = Role.RadioButton) {
                if (client.canManageLibrary && client.pref("import") == key) {
                    client.prefs.edit().putString(key, value).apply()
                    choice = value
                }
            }.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected, onClick = null)
                Text(label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    CloudSection(cloudText(R.string.cl_lib_transfers_81241))
    TransferSwitch(client, "wifi", cloudText(R.string.cl_lib_upload_only_on_wi_fi))
    if (client.manager.state?.mode == Mode.SFTP) {
        TransferSwitch(client, "verify", cloudText(R.string.cl_lib_verify_sftp_uploads_automatically_on_wi_fi))
        CloudHint(cloudText(R.string.cl_lib_verification_reads_the_entire_file_back_from_the))
    }
}

@Composable
private fun TransferSwitch(client: PrimaryLibrary, name: String, label: String) {
    val key = client.pref(name)
    var checked by remember(client, key) { mutableStateOf(client.enabled(name)) }
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch) {
        if (client.canManageLibrary && client.pref(name) == key) {
            client.remember(name, it)
            checked = it
        }
    }.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
    }
}
