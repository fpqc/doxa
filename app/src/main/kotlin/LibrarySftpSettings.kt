package io.github.fpqc.doxa

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.text.selection.SelectionContainer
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
            if (sftp.connected) {
                TextButton(sftp::disconnect, enabled = ready) { Text("Disconnect and keep profile") }
            } else if (sftp.vault.verified) {
                Button({ sftp.reconnect() }, enabled = ready) { Text("Reconnect") }
            }
            if (BuildConfig.FLAVOR == "libre" && state.mode == Mode.SFTP)
                TextButton(sftp::upgrade, enabled = ready) { Text("Install Cloud Librarian") }
            CloudOptions(sftp.client)
        }
        if (remote.state == null) CloudProviderOptions(sftp::requireSignIn)
        if (remote.state != null || sftp.vault.saved || sftp.vault.hasAdmin)
            Button({ sftp.accessPanel = true }, enabled = !sftp.busy && !sftp.client.working) { Text("Manage access") }
        OwnerLinkPreview(enabled = !sftp.busy && !sftp.client.working)
    }
}

@Composable
private fun PublicLine(title: String, key: CloudKey) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    SelectionContainer {
        Column {
            Text(key.hardware + " · " + key.fingerprint)
            Text(key.line(), style = MaterialTheme.typography.bodySmall)
        }
    }
    val context = LocalContext.current
    TextButton({
        context.getSystemService(android.content.ClipboardManager::class.java)
            .setPrimaryClip(android.content.ClipData.newPlainText(title, key.line()))
    }) { Text("Copy public key line") }
}

@Composable
private fun ManageAccess(sftp: LibrarySftp) {
    val vault = sftp.vault
    val state = sftp.remote.state
    val ready = !sftp.busy && !sftp.client.working
    var forget by remember { mutableStateOf<String?>(null) }
    val close = { sftp.accessPanel = false }
    forget?.let { item ->
        AlertDialog(onDismissRequest = { forget = null }, title = { Text("Forget $item?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Deleting a key on this device is permanent. Keep another way to sign in. To revoke access, remove the matching authorized_keys line on the server and close existing sessions.")
                    if (item != "Full-access key") vault.device?.let { PublicLine("Device key", it) }
                    if (item != "device key") vault.admin?.let { PublicLine("Full-access key", it) }
                    Text(if (item == "connection") "Both keys and the profile will be forgotten. Downloaded books stay."
                        else "Your connection profile and downloaded books stay.")
                }
            }, dismissButton = { TextButton({ forget = null }) { Text("Cancel") } },
            confirmButton = { TextButton({
                when (item) {
                    "connection" -> { close(); sftp.forgetRemote() }
                    "device key" -> sftp.clearSignIn()
                    else -> sftp.clearAdmin()
                }
                forget = null
            }, enabled = ready) { Text("Forget", color = MaterialTheme.colorScheme.error) } })
        return
    }
    AlertDialog(onDismissRequest = close, title = { Text("Manage access") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val device = vault.device
            if (vault.legacy) Text("Your old imported key is disabled. Remove the saved copy and link a device key. Your books and pending transfers stay here.")
            if (device != null) {
                val incompatible = state != null && ((state.mode == Mode.SFTP) != (device.purpose == Mode.SFTP) ||
                    (sftp.remote.deviceLauncher != null && device.launcher != sftp.remote.deviceLauncher))
                if (incompatible)
                    Text("This device key is for the previous setup. Remove the old line on the server, forget this device key and generate a replacement.")
                else if (!vault.verified)
                    Text("Ask the server owner to add this entire line to authorized_keys for ${device.binding.account}@${device.binding.host}. Verify the connection afterward.")
                if (device.purpose == Mode.SFTP) Text("Use a dedicated SFTP account confined to the library. This line alone does not limit which files the account can access.")
                PublicLine("Device key", device)
                Button({ sftp.reconnect() }, enabled = ready && !sftp.connected && !incompatible) {
                    Text(if (vault.verified) "Reconnect" else "Verify device access")
                }
            } else if (!vault.saved && state != null) {
                val plain = state.mode == Mode.SFTP
                Text("Generate a device key for everyday reading. The private key stays in Android Keystore. You’ll install one public line on the server.")
                if (plain || sftp.remote.deviceLauncher != null) {
                    Button({ sftp.createDevice(state.binding, if (plain) Mode.SFTP else Mode.RESTRICTED,
                        sftp.remote.deviceLauncher) }, enabled = ready) { Text("Generate device key") }
                } else Text("Open SSH setup to check Cloud Librarian or enter the verified executable path.")
            }
            if (vault.saved) {
                if (device == null && !vault.legacy) Text("Device key unavailable. Forget this key and enroll again.")
                TextButton({ forget = "device key" }, enabled = ready) { Text("Forget device key") }
            }
            vault.admin?.let { PublicLine("Full-access key", it) }
            if (vault.hasAdmin) TextButton({ forget = "Full-access key" }, enabled = ready) { Text("Forget Full-access key") }
            TextButton({ close(); sftp.setup = true }, enabled = ready) { Text("SSH setup and Cloud Librarian") }
            if (state != null) TextButton({ forget = "connection" }, enabled = ready) { Text("Forget connection and keep files") }
        }
    }, confirmButton = { TextButton(close) { Text("Done") } })
}

@Composable
internal fun SftpDialogs(sftp: LibrarySftp) {
    val remote = sftp.remote
    val activity = LocalActivity.current ?: return
    CloudAuthorizationLifecycle(sftp)
    LaunchedEffect(sftp) { sftp.onLibraryShown() }
    if (!sftp.setup && !sftp.accessPanel && sftp.message == null) CloudDialogs(sftp.client)
    if (sftp.accessPanel && remote.proposal == null && sftp.message == null) ManageAccess(sftp)
    if (sftp.setup || !sftp.busy) remote.proposal?.takeIf { it.needsConfirmation }?.let { RemoteApproval(sftp, it); return }
    val catalog by sftp.catalog.collectAsState()
    if (sftp.setup) key(catalog.destination, sftp.formId) {
        val saved = (remote.state?.binding ?: sftp.vault.admin?.binding ?: sftp.vault.device?.binding)?.run { SftpDestination(host, port, account, root, fingerprint) }
            ?: catalog.destination
        val mode = when {
            remote.state?.mode == Mode.RESTRICTED -> Mode.SHELL
            BuildConfig.FLAVOR != "libre" -> Mode.SFTP
            sftp.upgradeRequested -> Mode.SHELL
            else -> remote.state?.mode ?: Mode.SHELL
        }
        var id by remember { mutableStateOf(remote.state?.binding?.libraryId.orEmpty()) }
        var launcher by remember { mutableStateOf(remote.deviceLauncher.orEmpty()) }
        var manual by remember { mutableStateOf(remote.state == null && !sftp.vault.saved && !sftp.vault.hasAdmin) }
        var plain by remember { mutableStateOf(mode == Mode.SFTP) }
        var save by remember { mutableStateOf(false) }
        var pasted by remember { mutableStateOf("") }
        var paste by remember { mutableStateOf(false) }
        var removal by remember { mutableStateOf<ArtifactRecord?>(null) }
        val editable = saved.fingerprint == null
        var host by remember { mutableStateOf(saved.host) }
        var port by remember { mutableStateOf(saved.port.toString()) }
        var user by remember { mutableStateOf(saved.user) }
        var folder by remember { mutableStateOf(saved.folder) }
        var password by remember { mutableStateOf("") }
        val hasSavedKey = sftp.vault.admin != null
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
            title = { Text(if (sftp.upgradeRequested) "Install Cloud Librarian" else "Cloud Library · SSH") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!manual) for (item in remote.state?.installed.orEmpty()) {
                        FilterChip(removal == item, { removal = if (removal == item) null else item }, {
                            Text("Uninstall Cloud Librarian " + item.digest.take(12))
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
                    if (sftp.authorization.active()) {
                        TextButton(sftp::lockAdmin) { Text("Lock full access") }
                    }
                    if (fingerprint != null && !sftp.vault.saved && removal == null && !sftp.upgradeRequested) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(manual, { manual = true }, { Text("Link device") })
                            FilterChip(!manual, { manual = false }, { Text("Set up server") })
                        }
                    }
                    if (fingerprint != null && manual) {
                        Text("For an existing v3 library, use its ID from library.json. For a new library, choose Set up server.")
                        OutlinedTextField(id, { id = it }, enabled = remote.state == null, label = { Text("Library ID") })
                        if (BuildConfig.FLAVOR == "libre" && remote.state == null) Row {
                            Checkbox(plain, { plain = it })
                            Text("SFTP-only account without Cloud Librarian")
                        }
                        if (!plain) OutlinedTextField(launcher, { launcher = it }, label = { Text("Absolute path to doxa-remote") })
                    } else if (fingerprint != null) {
                        Text("Full access can change every file the SSH account controls, including other keys. Use a dedicated library account. Setup ends before reading or transfers start.")
                        sftp.vault.admin?.let {
                            PublicLine("Full-access key", it)
                            Row {
                                Checkbox(reuse, { value -> reuse = value })
                                Text("Use saved Full-access key")
                            }
                        }
                        if (!reuse) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(!useKey, { useKey = false; password = "" }, { Text("Password") })
                                FilterChip(useKey, { useKey = true; password = "" }, { Text("SSH key") })
                            }
                            if (useKey) {
                                if (!hasSavedKey) {
                                    TextButton({
                                        val target = SftpDestination(host.trim(), port.toInt(), user.trim(), folder.trim(), fingerprint)
                                        sftp.authenticate(activity, target) { sftp.generateAdmin(target) }
                                    }, enabled = !sftp.busy) { Text("Generate and save Full-access key") }
                                }
                                OutlinedButton({ picker.launch(arrayOf("*/*")); paste = false }, enabled = !reading && !sftp.busy) {
                                    Text(if (privateKey == null) "Choose private key" else "Change private key")
                                }
                                TextButton({ paste = !paste; pasted = "" }) { Text(if (paste) "Use file" else "Paste private key") }
                                if (paste) OutlinedTextField(pasted, { if (it.length <= 131072) pasted = it },
                                    visualTransformation = PasswordVisualTransformation(), label = { Text("RSA or P-256 key") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), maxLines = 3)
                                if (!hasSavedKey) Row {
                                    Checkbox(save, { save = it })
                                    Text("Save this Full-access key in Android Keystore")
                                }
                            }
                            OutlinedTextField(password, { password = it }, enabled = !sftp.busy,
                                label = { Text(if (useKey) "Passphrase (optional)" else "Setup password") }, singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                            Text("Passwords and passphrases are never saved.")
                        }
                    }
                    if (sftp.busy) LinearProgressIndicator()
                }
            },
            dismissButton = { TextButton(cancel, enabled = !sftp.busy) { Text("Cancel") } },
            confirmButton = {
                Button({
                    val target = SftpDestination(host.trim(), port.toInt(), user.trim(), folder.trim(), fingerprint)
                    when {
                        fingerprint == null -> sftp.connect(target, "", mode = mode) { fingerprint = it }
                        manual -> {
                            val binding = runCatching { target.adminBinding().copy(libraryId = id.trim()) }.getOrNull()
                            if (binding == null) sftp.message = "Check the absolute folder and library UUID in library.json."
                            else sftp.createDevice(binding, if (plain) Mode.SFTP else Mode.RESTRICTED, launcher.trim().takeUnless { plain })
                        }
                        else -> sftp.authenticate(activity, target) {
                            val bytes = if (!useKey || reuse) null else if (paste) pasted.encodeToByteArray() else privateKey
                            sftp.connect(target, if (reuse) "" else password, bytes, mode, removal, reuse,
                                save && useKey && !reuse && !hasSavedKey) {}
                            bytes?.fill(0)
                            privateKey?.fill(0)
                            privateKey = null
                            password = ""
                            pasted = ""
                        }
                    }
                }, enabled = !sftp.busy && host.isNotBlank() && user.isNotBlank() && folder.startsWith("/") &&
                    (port.toIntOrNull() ?: 0) in 1..65535 && !reading && folder.trim() != "/" &&
                    (fingerprint == null || if (manual) id.isNotBlank() && (plain || launcher.isNotBlank())
                        else reuse || if (useKey) (if (paste) pasted.isNotBlank() else privateKey != null) else password.isNotEmpty())) {
                    Text(when {
                        fingerprint == null -> "Check server"
                        manual -> "Trust and generate device key"
                        editable -> "Trust and connect"
                        removal != null -> "Review removal"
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
