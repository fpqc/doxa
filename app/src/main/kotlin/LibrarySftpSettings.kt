package io.github.fpqc.doxa

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.fpqc.doxa.cloudlibrary.BulkDownload
import io.github.fpqc.doxa.cloudlibrary.v3.*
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
internal fun CloudProviderOptions(onSftp: () -> Unit) {
    Button(onClick = onSftp, modifier = Modifier.fillMaxWidth()) { Text("SFTP") }
    OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth(), enabled = false) {
        Text("Calibre · Coming soon")
    }
}

@Composable
internal fun SftpSettings(sftp: LibrarySftp) {
    sftp.remote?.let { remote ->
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            remote.state?.let { state ->
                with(state.binding) { Text("$account@$host:$port$root") }
                Text(when (remote.provider?.readOnly) {
                    true -> "Connected read-only"
                    false -> "Connected"
                    null -> "Sign in to reconnect"
                })
                sftp.client?.let { CloudOptions(it) }
                Button({ sftp.setup = true }, enabled = !sftp.busy && sftp.client?.working != true) { Text("Connect or manage helper") }
                TextButton(sftp::forgetRemote, enabled = !sftp.busy && sftp.client?.working != true) { Text("Forget connection and keep files") }
            } ?: CloudProviderOptions(sftp::refresh)
        }
        return
    }
    val catalog by sftp.catalog.collectAsState()
    val server = catalog.destination
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (server.fingerprint == null) {
            CloudProviderOptions(sftp::refresh)
            return@Column
        }
        Text("SFTP library", style = MaterialTheme.typography.titleMedium)
        Text("${server.user}@${server.host}:${server.port}${server.folder}")
        Text("${catalog.books.size} books · " + if (sftp.connected) "Connected" else "Sign in to refresh")
        Text("Browse the catalog and download books on demand. Downloaded books stay on this device.")
        if (sftp.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button({ sftp.refresh() }, Modifier.fillMaxWidth(), enabled = !sftp.busy) {
            Text(if (sftp.connected) "Refresh catalog" else "Connect to SFTP")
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

@Composable
internal fun SftpDialogs(sftp: LibrarySftp) {
    val remote = sftp.remote
    if (!sftp.setup && sftp.message == null) sftp.client?.let { CloudDialogs(it) }
    remote?.proposal?.let { RemoteApproval(sftp, it); return }
    val catalog by sftp.catalog.collectAsState()
    if (sftp.setup) key(catalog.destination) {
        val saved = remote?.state?.binding?.run { SftpDestination(host, port, account, root, fingerprint) }
            ?: catalog.destination
        var mode by remember { mutableStateOf(remote?.state?.mode ?: Mode.SFTP) }
        var id by remember { mutableStateOf(remote?.state?.binding?.libraryId.orEmpty()) }
        var removal by remember { mutableStateOf<ArtifactRecord?>(null) }
        val editable = saved.fingerprint == null
        var host by remember { mutableStateOf(saved.host) }
        var port by remember { mutableStateOf(saved.port.toString()) }
        var user by remember { mutableStateOf(saved.user) }
        var folder by remember { mutableStateOf(saved.folder) }
        var password by remember { mutableStateOf("") }
        var useKey by remember { mutableStateOf(false) }
        var privateKey by remember { mutableStateOf<ByteArray?>(null) }
        var reading by remember { mutableStateOf(false) }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) scope.launch {
                reading = true
                privateKey?.fill(0)
                privateKey = null
                try {
                    privateKey = withContext(Dispatchers.IO) {
                        require(uri.scheme == "content")
                        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                            val buffer = ByteArray(128 * 1024 + 1)
                            try {
                                var size = 0
                                while (size < buffer.size) {
                                    val n = input.read(buffer, size, buffer.size - size)
                                    if (n < 0) break
                                    size += n
                                }
                                require(size in 1 until buffer.size)
                                buffer.copyOf(size)
                            } finally { buffer.fill(0) }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    sftp.message = "Choose a readable SSH private key up to 128 KiB."
                } finally { reading = false }
            }
        }
        DisposableEffect(Unit) { onDispose { privateKey?.fill(0) } }
        var fingerprint by remember { mutableStateOf(saved.fingerprint) }
        val canEdit = editable && fingerprint == null && !sftp.busy
        val cancel = { if (!sftp.busy) sftp.cancelRequest() }
        AlertDialog(
            onDismissRequest = cancel,
            title = { Text(if (remote == null) "Connect to SFTP" else "Cloud Library") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (remote != null) {
                        Text("Use an existing, dedicated directory. An empty directory can become a new library.")
                        for (choice in Mode.entries) {
                            FilterChip(mode == choice && removal == null, { mode = choice; removal = null }, {
                                Text(when (choice) {
                                    Mode.SFTP -> "SFTP-only"
                                    Mode.SHELL -> "Shell · Detect automatically"
                                    Mode.RESTRICTED -> "Preinstalled restricted key"
                                })
                            }, enabled = !sftp.busy)
                        }
                        if (mode == Mode.RESTRICTED && editable)
                            OutlinedTextField(id, { id = it }, label = { Text("Library UUID") }, singleLine = true)
                        if (remote.state?.mode != Mode.RESTRICTED) for (item in remote.state?.installed.orEmpty()) {
                            FilterChip(removal == item, { removal = item }, {
                                Text("Uninstall helper " + item.digest.take(12))
                            }, enabled = !sftp.busy)
                        }
                    }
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (keyMode in listOf(false, true)) {
                                FilterChip(useKey == keyMode, {
                                    if (useKey != keyMode) {
                                        password = ""
                                        useKey = keyMode
                                    }
                                }, { Text(if (keyMode) "SSH key" else "Password") }, enabled = !reading && !sftp.busy)
                            }
                        }
                        if (useKey) OutlinedButton({ picker.launch(arrayOf("*/*")) }, enabled = !reading && !sftp.busy) {
                            Text(if (privateKey == null) "Choose private key" else "Change private key")
                        }
                        OutlinedTextField(password, { password = it }, enabled = !sftp.busy,
                            label = { Text(if (useKey) "Passphrase (optional)" else "Password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                        Text("Credentials stay in memory for this session.", style = MaterialTheme.typography.bodySmall)
                    }
                    if (sftp.busy) LinearProgressIndicator()
                }
            },
            dismissButton = { TextButton(cancel, enabled = !sftp.busy) { Text("Cancel") } },
            confirmButton = {
                Button({
                    val target = SftpDestination(host.trim(), port.toInt(), user.trim(), folder.trim(), fingerprint)
                    sftp.connect(target, password, if (useKey) privateKey else null, mode, id.trim(), removal) { fingerprint = it }
                }, enabled = !sftp.busy && host.isNotBlank() && user.isNotBlank() && folder.startsWith("/") &&
                    (port.toIntOrNull() ?: 0) in 1..65535 && !reading &&
                    (remote == null || folder.trim() != "/") &&
                    (fingerprint == null || (mode != Mode.RESTRICTED || useKey && id.isNotBlank()) &&
                        if (useKey) privateKey != null else password.isNotEmpty())) {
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
