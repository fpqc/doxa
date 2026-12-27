package io.github.fpqc.doxa

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.fpqc.doxa.cloudlibrary.v3.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun CloudProviderOptions(onSftp: () -> Unit) {
    Button(onClick = onSftp, modifier = Modifier.fillMaxWidth()) { Text("SSH") }
    OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth(), enabled = false) {
        Text("Calibre · Coming soon")
    }
}

@Composable
internal fun SftpSettings(sftp: LibrarySftp) {
    val remote = sftp.remote
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        remote.restoreError?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            return@Column
        }
        remote.state?.let { state ->
            with(state.binding) { Text("$account@$host:$port$root") }
            Text(when (remote.provider?.readOnly) {
                true -> "Connected read-only"
                false -> "Connected"
                null -> if (sftp.vault.saved) "Disconnected · Sign-in saved" else "Sign in to reconnect"
            })
            sftp.reconnectError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            val ready = !sftp.busy && !sftp.client.working
            var forget by remember(state) { mutableStateOf<Boolean?>(null) }
            forget?.let { removeProfile ->
                val cancel = { forget = null }
                AlertDialog(
                    onDismissRequest = cancel,
                    title = { Text(if (removeProfile) "Forget connection and delete SSH key?" else "Permanently delete SSH key?") },
                    text = {
                        Text("This permanently deletes Doxa’s copy of the SSH key for ${state.binding.account}@${state.binding.host} from Android Keystore. You can’t undo this. Keep the original private key file if you’ll need it again. " +
                            if (removeProfile) "The connection profile will also be removed. Downloaded files stay on this device."
                            else "Your connection profile and downloads will stay on this device.")
                    },
                    confirmButton = {
                        TextButton({
                            cancel()
                            if (removeProfile) sftp.forgetRemote() else sftp.clearSignIn()
                        }, enabled = ready) { Text(if (removeProfile) "Forget and delete key" else "Delete key", color = MaterialTheme.colorScheme.error) }
                    },
                    dismissButton = { TextButton(cancel) { Text("Cancel") } }
                )
            }
            if (sftp.connected) {
                TextButton(sftp::disconnect, enabled = ready) { Text("Disconnect and keep profile") }
            }
            if (sftp.vault.saved) {
                Button({ sftp.reconnect() }, enabled = ready) { Text("Reconnect") }
                TextButton({ forget = false }, enabled = ready) { Text("Delete saved SSH key") }
            }
            if (BuildConfig.FLAVOR == "libre" && state.mode == Mode.SFTP) {
                TextButton(sftp::upgrade, enabled = ready) { Text("Install helper") }
            }
            CloudOptions(sftp.client)
            Button({ sftp.setup = true }, enabled = !sftp.busy && !sftp.client.working) { Text(if (sftp.vault.saved) "Change sign-in or manage helper" else "Sign in or manage helper") }
            TextButton({ if (sftp.vault.saved) forget = true else sftp.forgetRemote() }, enabled = ready) { Text("Forget connection and keep files") }
        } ?: CloudProviderOptions(sftp::refresh)
    }
}

@Composable
internal fun SftpDialogs(sftp: LibrarySftp) {
    val remote = sftp.remote
    LaunchedEffect(sftp) { sftp.onLibraryShown() }
    if (!sftp.setup && sftp.message == null) CloudDialogs(sftp.client)
    if (sftp.setup || !sftp.busy) remote.proposal?.takeIf { it.needsConfirmation }?.let { RemoteApproval(sftp, it); return }
    val catalog by sftp.catalog.collectAsState()
    if (sftp.setup) key(catalog.destination) {
        val saved = remote.state?.binding?.run { SftpDestination(host, port, account, root, fingerprint) }
            ?: catalog.destination
        val mode = when {
            remote.state?.mode == Mode.RESTRICTED -> Mode.RESTRICTED
            BuildConfig.FLAVOR != "libre" -> Mode.SFTP
            sftp.upgradeRequested -> Mode.SHELL
            else -> remote.state?.mode ?: Mode.SHELL
        }
        val id = remote.state?.binding?.libraryId.orEmpty()
        var removal by remember { mutableStateOf<ArtifactRecord?>(null) }
        val editable = saved.fingerprint == null
        var host by remember { mutableStateOf(saved.host) }
        var port by remember { mutableStateOf(saved.port.toString()) }
        var user by remember { mutableStateOf(saved.user) }
        var folder by remember { mutableStateOf(saved.folder) }
        var password by remember { mutableStateOf("") }
        val hasSavedKey = sftp.vault.saved && remote.state != null
        var reuse by remember(hasSavedKey) { mutableStateOf(hasSavedKey) }
        var useKey by remember { mutableStateOf(sftp.lastKey) }
        var privateKey by remember { mutableStateOf<ByteArray?>(null) }
        var reading by remember { mutableStateOf(false) }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) scope.launch {
                reading = true
                privateKey?.fill(0)
                privateKey = null
                password = ""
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
            title = { Text(if (sftp.upgradeRequested) "Install helper" else "Cloud Library · SSH") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (remote.state?.mode != Mode.RESTRICTED) for (item in remote.state?.installed.orEmpty()) {
                        FilterChip(removal == item, { removal = if (removal == item) null else item }, {
                            Text("Uninstall helper " + item.digest.take(12))
                        }, enabled = !sftp.busy)
                    }
                    if (canEdit) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(host, { host = it }, Modifier.weight(1f), label = { Text("Host") }, singleLine = true)
                            OutlinedTextField(port, { port = it }, Modifier.width(92.dp), label = { Text("Port") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                        }
                        OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true)
                        OutlinedTextField(folder, { folder = it }, label = { Text("Absolute folder path") }, singleLine = true,
                            supportingText = { Text("Use a dedicated folder that already exists.") })
                    } else Text("$user@$host:$port$folder")
                    if (fingerprint != null) {
                        if (editable) {
                            Text("Verify this fingerprint before connecting.")
                            TextButton({ fingerprint = null }, enabled = !sftp.busy) { Text("Edit server") }
                        }
                        Text(fingerprint.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                    if (hasSavedKey) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Checkbox(reuse, { reuse = it }, enabled = !reading && !sftp.busy)
                            Text("Use saved SSH key")
                        }
                    }
                    if (!reuse) {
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
                        if (removal == null) {
                            Text(if (hasSavedKey) "This sign-in is temporary. To replace your saved key, delete it first in Cloud Library settings."
                                else if (useKey) "Android Keystore saves RSA and P-256 keys. The passphrase is used once."
                                else "Passwords last for this session only.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (sftp.busy) LinearProgressIndicator()
                }
            },
            dismissButton = { TextButton(cancel, enabled = !sftp.busy) { Text("Cancel") } },
            confirmButton = {
                Button({
                    val target = SftpDestination(host.trim(), port.toInt(), user.trim(), folder.trim(), fingerprint)
                    if (reuse) sftp.configureWithSavedKey(mode, removal)
                    else sftp.connect(target, if (fingerprint == null) "" else password, if (useKey && fingerprint != null) privateKey else null, mode, id.trim(), removal) { fingerprint = it }
                }, enabled = !sftp.busy && host.isNotBlank() && user.isNotBlank() && folder.startsWith("/") &&
                    (port.toIntOrNull() ?: 0) in 1..65535 && !reading &&
                    folder.trim() != "/" &&
                    (fingerprint == null || reuse || (mode != Mode.RESTRICTED || useKey && id.isNotBlank()) &&
                        if (useKey) privateKey != null else password.isNotEmpty())) {
                    Text(when {
                        fingerprint == null -> "Check server"
                        editable -> "Trust and connect"
                        removal != null -> "Review removal"
                        sftp.upgradeRequested -> "Check server"
                        else -> "Connect"
                    })
                }
            },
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
