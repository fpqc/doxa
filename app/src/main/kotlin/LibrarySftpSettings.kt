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
}

@Composable
internal fun SftpDialogs(sftp: LibrarySftp) {
    val remote = sftp.remote
    val activity = LocalActivity.current ?: return
    CloudAuthorizationLifecycle(sftp)
    val focus = sftp.transfers.focus
    var page by remember(sftp, sftp.accessPanel) {
        mutableStateOf(if (focus != null) CloudPage.TRANSFER else CloudPage.ACTIVITY)
    }
    LaunchedEffect(focus) {
        if (focus != null) {
            sftp.openCloudLibrary()
            page = CloudPage.TRANSFER
        }
    }
    LaunchedEffect(sftp) { sftp.onLibraryShown() }
    sftp.setupRemoval?.takeIf { sftp.message == null }?.let {
        SetupKeyDialog(sftp, activity, it)
        return
    }
    if (sftp.handoff.showing) {
        OwnerHandoffDialog(sftp.handoff, activity)
        return
    }
    if (sftp.administrators.showing) {
        AdministratorDialog(sftp.administrators)
        return
    }
    if (sftp.linking && sftp.message == null) {
        val readers = sftp.readers
        if (readers.showing) ReaderLinkDialog(readers, readers.ownerPanel, readers::dismiss) {
            readers.dismiss()
            sftp.linking = true
        }
        else OwnerLinksDialog(sftp)
        return
    }
    if (!sftp.setup && !sftp.accessPanel && sftp.message == null) CloudDialogs(sftp.client)
    if (sftp.accessPanel && !sftp.setup && remote.proposal == null && sftp.message == null) {
        CloudAdmin(sftp, page) { page = it }
        return
    }
    if (sftp.setup || !sftp.busy) remote.proposal?.takeIf { it.needsConfirmation }?.let { RemoteApproval(sftp, it); return }
    val catalog by sftp.catalog.collectAsState()
    if (sftp.setup) key(catalog.destination, sftp.formId) {
        val saved = (remote.state?.binding ?: sftp.enrollment.device?.binding ?: sftp.vault.admin?.binding ?: sftp.vault.device?.binding)?.run { SftpDestination(host, port, account, root, fingerprint) }
            ?: catalog.destination
        val mode = when {
            BuildConfig.FLAVOR != "libre" -> Mode.SFTP
            remote.state?.mode == Mode.RESTRICTED -> Mode.SHELL
            sftp.upgradeRequested -> Mode.SHELL
            else -> remote.state?.mode ?: Mode.SHELL
        }
        var pasted by remember { mutableStateOf("") }
        var paste by remember { mutableStateOf(false) }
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
        fun clearCredentials() {
            privateKey?.fill(0)
            privateKey = null
            password = ""
            pasted = ""
        }
        fun useSetupKey(action: (ByteArray) -> Unit) {
            val bytes = if (paste) pasted.encodeToByteArray() else privateKey ?: return
            try {
                action(bytes)
            } finally {
                bytes.fill(0)
                clearCredentials()
            }
        }
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) scope.launch {
                reading = true
                clearCredentials()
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
        var savePassword by remember(fingerprint, useKey, reuse) { mutableStateOf(false) }
        fun passwordSaver(target: SftpDestination): (suspend (String) -> Unit)? =
            if (savePassword && !useKey && !reuse) ({ value -> saveSshPassword(activity, target, value) }) else null
        val cancel = { if (!sftp.busy) sftp.cancelRequest() }
        CloudWindow(if (sftp.upgradeRequested) "Install Cloud Librarian" else "Set up with SSH", cancel) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        TextButton({ clearCredentials(); fingerprint = null }, enabled = !sftp.busy && !reading) { Text("Edit server") }
                    }
                    Text(fingerprint.orEmpty(), style = MaterialTheme.typography.bodySmall)
                }
                if (sftp.authorization.active()) {
                    TextButton(sftp::lockAdmin) { Text("Lock full access") }
                }
                if (fingerprint != null) {
                    Text("Full access can change every file the SSH account controls, including other keys. Use a dedicated library account. Setup ends before reading or transfers start.")
                    sftp.vault.admin?.let {
                        Text("If this key isn’t installed yet, add its public line to ~/.ssh/authorized_keys outside the Doxa section. To use your original login, uncheck Use saved Owner key.")
                        PublicLine("Owner key", it)
                        Row {
                            Checkbox(reuse, { value -> clearCredentials(); reuse = value }, enabled = !sftp.busy && !reading)
                            Text("Use saved Owner key")
                        }
                    }
                    if (!reuse) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!useKey, { clearCredentials(); useKey = false }, { Text("Password") }, enabled = !sftp.busy && !reading)
                            FilterChip(useKey, { clearCredentials(); useKey = true }, { Text("SSH key") }, enabled = !sftp.busy && !reading)
                        }
                        if (useKey) {
                            if (!hasSavedKey) {
                                TextButton({
                                    val target = SftpDestination(host.trim(), port.toInt(), user.trim(), folder.trim(), fingerprint)
                                    sftp.authenticate(activity, target) { sftp.generateAdmin(target) }
                                }, enabled = !sftp.busy) { Text("Generate an Owner key on this device") }
                            }
                            OutlinedButton({ clearCredentials(); picker.launch(arrayOf("*/*")); paste = false }, enabled = !reading && !sftp.busy) {
                                Text(if (privateKey == null) "Choose private key" else "Change private key")
                            }
                            TextButton({ clearCredentials(); paste = !paste }, enabled = !sftp.busy && !reading) { Text(if (paste) "Use file" else "Paste private key") }
                            if (paste) OutlinedTextField(pasted, { if (it.length <= 131072) pasted = it }, enabled = !sftp.busy,
                                visualTransformation = PasswordVisualTransformation(), label = { Text("RSA or P-256 key") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), maxLines = 3)
                        }
                        OutlinedTextField(password, { password = it }, enabled = !sftp.busy,
                            label = { Text(if (useKey) "Passphrase (optional)" else "Setup password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                        val target = SftpDestination(host.trim(), port.toInt(), user.trim(), folder.trim(), fingerprint)
                        val vault = sftp.vault
                        val allowInstall = mode == Mode.SHELL && !sftp.connected && !sftp.invitedOwner.pending &&
                            (!vault.hasAdmin || vault.admin?.canInstallFromSetup(target) == true)
                        if (useKey) {
                            Text("This keyfile or pasted key is for setup only. Doxa doesn’t save it or its passphrase.")
                            val ready = !sftp.busy && !reading && (if (paste) pasted.isNotBlank() else privateKey != null)
                            if (allowInstall) AddOwnerKey(target, ready, usingKey = true) {
                                sftp.authorization.lock()
                                sftp.authenticate(activity, target) {
                                    if (useKey && !reuse && fingerprint == target.fingerprint) {
                                        useSetupKey { sftp.installOwnerKey(target, password, setupKey = it) }
                                    }
                                }
                            }
                        } else key(target) {
                            SshPasswordOptions(activity, target, !sftp.busy, password.isNotEmpty(),
                                allowInstall = allowInstall,
                                save = savePassword, setSave = { savePassword = it },
                                fill = { if (!sftp.busy && !useKey && !reuse && fingerprint == target.fingerprint) password = it },
                                onInstall = {
                                    sftp.authorization.lock()
                                    sftp.authenticate(activity, target) {
                                        if (!useKey && !reuse && fingerprint == target.fingerprint) {
                                            sftp.installOwnerKey(target, password, onSaved = passwordSaver(target))
                                            password = ""
                                        }
                                    }
                                })
                        }
                    }
                }
                if (sftp.busy) LinearProgressIndicator()
            }
            Button({
                val target = SftpDestination(host.trim(), port.toInt(), user.trim(), folder.trim(), fingerprint)
                when {
                    fingerprint == null -> sftp.connect(target, "", mode = mode) { fingerprint = it }
                    else -> sftp.authenticate(activity, target) {
                        if (useKey && !reuse) {
                            useSetupKey { sftp.connect(target, password, it, mode) {} }
                        } else {
                            sftp.connect(target, if (reuse) "" else password, mode = mode, reuse = reuse,
                                onPasswordAccepted = passwordSaver(target)) {}
                            clearCredentials()
                        }
                    }
                }
            }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), enabled = !sftp.busy && host.isNotBlank() && user.isNotBlank() && folder.startsWith("/") &&
                (port.toIntOrNull() ?: 0) in 1..65535 && !reading && folder.trim() != "/" &&
                (fingerprint == null || reuse || if (useKey) (if (paste) pasted.isNotBlank() else privateKey != null) else password.isNotEmpty())) {
                Text(when {
                    fingerprint == null -> "Check server"
                    editable -> "Trust and connect"
                    else -> "Connect"
                })
            }
        }
    }
    sftp.message?.let { message ->
        AlertDialog(
            onDismissRequest = { sftp.message = null },
            text = { Text(message) },
            confirmButton = { TextButton({ sftp.message = null }) { Text("OK") } },
        )
    }
}
