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
        CloudSection(if (active == null) "Pending" else "In progress")
        var limit by remember(client.library) { mutableIntStateOf(12) }
        pending.take(limit).forEach { TransferRow(it, transfers, go) }
        if (pending.size > limit) {
            CloudRow("Show more transfers", "${pending.size - limit} remaining", Icons.Default.ExpandMore) { limit += 12 }
        }
    }
    if (recent.isNotEmpty()) {
        CloudSection("Recent")
        recent.forEach { TransferRow(it, transfers, go) }
    }
    if (pending.isEmpty() && recent.isEmpty()) CloudHint("Your uploads and downloads will appear here.")
    CloudSection("Library")
    val inventory = client.index
    val title = inventory?.books?.size?.let { if (it == 1) "1 book" else "$it books" } ?: "Refresh library"
    val updated = inventory?.let { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it.checked)) }
    val ready = sftp.connected && !sftp.busy && !client.refreshing
    CloudRow(title, updated?.let { "Last updated $it" }, Icons.Default.Refresh, enabled = ready) {
        client.pullInventory()
    }
    client.catalogMessage?.let { CloudHint(it) }
    if (active == null && !client.refreshing) LibraryProgress(client)
    if (client.canManageLibrary) {
        val settings = if (sftp.remote.state?.mode == Mode.SFTP) "Wi-Fi, imports and verification" else "Wi-Fi and imports"
        CloudRow("Transfer preferences", settings, Icons.Default.Settings) { go(CloudPage.PREFERENCES) }
        if (!sftp.hasCloudServer) {
            CloudRow("Library health", "Rebuild or verify", Icons.Default.Info) { go(CloudPage.HEALTH) }
        }
    } else if (!client.canSyncReading) {
        CloudHint("Progress, annotations and shelves stay on this phone.")
    }
    if (client.reading.conflicts.isNotEmpty()) CloudSection("Note conflicts")
    for (note in client.reading.conflicts) {
        CloudRow(sftp.catalog.value.books[note.id]?.name ?: "Note", "Review versions", Icons.Default.Info) {
            client.reading.reviewing = note
        }
    }
    if (client.hidden.isNotEmpty()) CloudSection("Hidden books")
    for (id in client.hidden) {
        CloudRow(sftp.catalog.value.books[id]?.name ?: id.take(12), "Unhide", Icons.Default.Visibility) {
            client.hide(id, false)
        }
    }
}

@Composable
private fun TransferRow(row: TransferView, display: TransferDisplay, go: (CloudPage) -> Unit) {
    val pending = row.step != TransferStep.COMPLETE
    val summary = if (pending) row.phase else if (row.upload) "Upload complete" else "Download complete"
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
        CloudHint("This transfer has left recent activity. Return to the library to check the book.")
        return
    }
    val client = sftp.client
    val context = LocalContext.current
    val upload = row.upload
    val action = if (upload) "Upload" else "Download"
    val icon = if (upload) Icons.Default.Upload else Icons.Default.Download
    when (row.step) {
        TransferStep.COMPLETE -> {
            CloudRow(row.title, "$action complete", icon)
            val catalog by sftp.catalog.collectAsState()
            val book = catalog.books[row.id]
            if (sftp.connected && client.liveCatalog && book != null && catalog.verified[row.id] == book.id) {
                CloudRow("Original bytes verified", "The remote file matches this device.", Icons.Default.Check)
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
            CloudRow(if (upload) "Cancel upload" else "Cancel download",
                if (upload) "Keep the local file" else "Keep the remote file", Icons.Default.Close,
                enabled = client.working && display.active == row.id) {
                if (display.active == row.id) client.cancel()
            }
        }
        TransferStep.FAILED, TransferStep.WAITING, TransferStep.QUEUED -> {
            CloudRow(row.title, action, icon)
            CloudHint(row.phase)
            if (upload && !client.canManageLibrary) {
                CloudHint("Only a Manager or Owner can upload. Your local copy is safe.")
                CloudRow("Refresh access", icon = Icons.Default.Refresh,
                    enabled = sftp.connected && !client.working && !sftp.busy) { client.pullInventory() }
            } else {
                val label = when {
                    !sftp.connected -> "Sign in to resume"
                    row.step == TransferStep.FAILED -> "Retry"
                    else -> "Resume"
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
    CloudSection("When I add a book")
    val key = client.pref("import")
    var choice by remember(client, key) { mutableStateOf(client.prefs.getString(key, null)) }
    Column(Modifier.selectableGroup()) {
        for ((value, label) in listOf(null to "Ask each time", "device" to "Only on this device", "upload" to "Upload to cloud")) {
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
    CloudSection("Transfers")
    TransferSwitch(client, "wifi", "Upload only on Wi-Fi")
    if (client.manager.state?.mode == Mode.SFTP) {
        TransferSwitch(client, "verify", "Verify SFTP uploads automatically on Wi-Fi")
        CloudHint("Verification reads the entire file back from the server.")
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
