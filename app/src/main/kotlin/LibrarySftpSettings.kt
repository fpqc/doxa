package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.BulkDownload
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun SftpSettings(sftp: LibrarySftp) {
    val catalog by sftp.catalog.collectAsState()
    val server = catalog.destination
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("SFTP library", style = MaterialTheme.typography.titleMedium)
        if (server.fingerprint != null) {
            Text("${server.user}@${server.host}:${server.port}${server.folder}")
            Text("${catalog.books.size} books · " + if (sftp.connected) "Connected" else "Sign in to refresh")
        }
        Text("Browse the catalog and download books on demand. Downloaded books stay on this device.")
        if (sftp.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button({ sftp.refresh() }, Modifier.fillMaxWidth(), enabled = !sftp.busy) {
            Text(if (sftp.connected) "Refresh catalog" else if (server.fingerprint == null) "Add cloud library" else "Connect to SFTP")
        }
        if (catalog.libraryId != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Use tar for bulk downloads")
                    Text("Runs tar over SSH on a trusted server. Uses SFTP if tar is unavailable.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = catalog.bulkDownload == BulkDownload.TAR,
                    onCheckedChange = { sftp.bulkDownload(if (it) BulkDownload.TAR else BulkDownload.SFTP) },
                    enabled = !sftp.busy,
                )
            }
        }
        if (sftp.connected && catalog.legacy) {
            var confirm by remember { mutableStateOf(false) }
            TextButton({ confirm = true }, enabled = !sftp.busy) { Text("Upgrade remote catalog") }
            if (confirm) AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text("Upgrade remote catalog?") },
                text = { Text("Pause other writers first. Doxa will download and re-upload each book to a new folder. Allow space for a second copy on the server and one book on this device. Older clients will keep using the original folder. Changes there won’t appear in the new catalog.") },
                confirmButton = { TextButton({ confirm = false; sftp.migrate() }) { Text("Upgrade") } },
                dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
            )
        }
        if (server.fingerprint != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Automatically upload new books")
                    Text("Upload new imports to this folder when connected.", style = MaterialTheme.typography.bodySmall)
                }
                Switch(catalog.autoSince != null, sftp::autoUpload, enabled = !sftp.busy && sftp.connected)
            }
            TextButton(sftp::forget, enabled = !sftp.busy) { Text("Forget server and keep local books") }
        }
    }
}

@Composable
internal fun SftpDialogs(sftp: LibrarySftp) {
    val catalog by sftp.catalog.collectAsState()
    if (sftp.setup) key(catalog.destination) {
        val saved = catalog.destination
        val editable = saved.fingerprint == null
        var host by remember { mutableStateOf(saved.host) }
        var port by remember { mutableStateOf(saved.port.toString()) }
        var user by remember { mutableStateOf(saved.user) }
        var folder by remember { mutableStateOf(saved.folder) }
        var password by remember { mutableStateOf("") }
        var fingerprint by remember { mutableStateOf(saved.fingerprint) }
        val canEdit = editable && fingerprint == null && !sftp.busy
        val cancel = { if (!sftp.busy) sftp.cancelRequest() }
        AlertDialog(
            onDismissRequest = cancel,
            title = { Text("Connect to SFTP") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (canEdit) {
                        OutlinedTextField(host, { host = it }, label = { Text("Host") }, singleLine = true)
                        OutlinedTextField(port, { port = it }, label = { Text("Port") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true)
                        OutlinedTextField(folder, { folder = it }, label = { Text("Absolute folder path") }, singleLine = true)
                    } else Text("$user@$host:$port$folder")
                    if (fingerprint != null) {
                        if (editable) Text("Check this fingerprint with your server administrator before trusting it.")
                        Text(fingerprint.orEmpty(), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(password, { password = it }, enabled = !sftp.busy,
                            label = { Text("Password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                        Text("Password stays in memory for this session.", style = MaterialTheme.typography.bodySmall)
                    }
                    if (sftp.busy) LinearProgressIndicator()
                }
            },
            dismissButton = { TextButton(cancel, enabled = !sftp.busy) { Text("Cancel") } },
            confirmButton = {
                Button({
                    val target = SftpDestination(host.trim(), port.toInt(), user.trim(), folder.trim(), fingerprint)
                    sftp.connect(target, password) { fingerprint = it }
                }, enabled = !sftp.busy && host.isNotBlank() && user.isNotBlank() && folder.startsWith("/") &&
                    (port.toIntOrNull() ?: 0) in 1..65535 && (fingerprint == null || password.isNotEmpty())) {
                    Text(when {
                        fingerprint == null -> "Check server"
                        editable -> "Trust and connect"
                        else -> "Connect"
                    })
                }
            },
        )
    } else if (sftp.pending.isNotEmpty() && sftp.connected && !sftp.busy) {
        AlertDialog(
            onDismissRequest = sftp::cancelRequest,
            title = { Text(if (sftp.pending.first().isAvailable) "Upload to cloud" else "Download") },
            text = { Text("Transfer ${sftp.pending.size} book(s) with ${catalog.destination.host}?") },
            confirmButton = { TextButton(sftp::confirm) { Text("Continue") } },
            dismissButton = { TextButton(sftp::cancelRequest) { Text("Cancel") } },
        )
    }
    sftp.message?.let { message ->
        AlertDialog(
            onDismissRequest = { sftp.message = null },
            text = { Text(message) },
            confirmButton = { TextButton({ sftp.message = null }) { Text("OK") } },
        )
    }
}
