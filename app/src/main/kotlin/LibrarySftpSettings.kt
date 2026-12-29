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
                null -> if (sftp.vault.saved || sftp.enrollment.verified || sftp.readers.resumes(state)) "Disconnected · Sign-in saved" else "Sign in to reconnect"
            })
            state.readerRole?.let { Text("Reader access · " + it.replaceFirstChar(Char::uppercase)) }
            sftp.reconnectError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            val ready = !sftp.busy && !sftp.client.working
            if (sftp.connected) {
                TextButton(sftp::disconnect, enabled = ready) { Text(if (state.isOwnerFallback) "Finish personal SFTP session" else "Disconnect and keep profile") }
            } else if (when {
                state.isOwnerFallback -> false
                state.readerRole != null -> sftp.readers.resumes(state)
                state.mode == Mode.RESTRICTED -> sftp.enrollment.verified
                else -> sftp.vault.verified
            }) {
                Button({ sftp.reconnect() }, enabled = ready) { Text("Reconnect") }
            }
            if (state.isOwnerFallback) Text("Personal SFTP · One writing device at a time. Use Manage access to reconnect or resume sharing.")
            else if (BuildConfig.FLAVOR == "libre" && !sftp.connected && state.mode == Mode.SFTP)
                TextButton(sftp::upgrade, enabled = ready) { Text("Install Cloud Librarian") }
            CloudOptions(sftp.client)
        }
        if (sftp.invitedOwner.pending) {
            Button({ sftp.linking = true }, Modifier.fillMaxWidth(), enabled = !sftp.busy) {
                Text("Finish Owner setup")
            }
            return@Column
        }
        if (remote.state == null && !sftp.readers.saved) CloudProviderOptions(sftp::requireSignIn)
        if (remote.state != null || sftp.enrollment.device != null || sftp.vault.saved || sftp.vault.hasAdmin)
            Button({ sftp.accessPanel = true }, enabled = !sftp.busy && !sftp.client.working) { Text("Manage access") }
        if (sftp.readers.saved || remote.readerRole != null) {
            OutlinedButton(sftp.readers::openReader, Modifier.fillMaxWidth(), enabled = !sftp.busy && !sftp.client.working) {
                Text(if (sftp.readers.verified) "Reader access" else "Finish joining as a reader")
            }
            if (sftp.readers.canLink)
                OutlinedButton(sftp.readers::openLinks, Modifier.fillMaxWidth(),
                    enabled = !sftp.busy && !sftp.client.working) { Text("Link devices") }
        } else if (remote.state?.mode != Mode.SFTP || sftp.enrollment.device != null) {
            OutlinedButton({ sftp.linking = true }, Modifier.fillMaxWidth(),
                enabled = !sftp.busy && !sftp.client.working) {
                Text(if (sftp.users.canManage) "Enroll new device" else "Link devices")
            }
            if (remote.state == null && sftp.enrollment.device == null)
                Text("Use Link devices to join a library or add this phone to your existing profile.")
        }
    }
}

@Composable
private fun PublicLine(title: String, key: CloudKey) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    if (key.full) Text("Keep this login outside the Doxa section in ~/.ssh/authorized_keys so device changes leave your shell access intact.")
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
    ExportPublicKeyButton(key.line())
}

@Composable
private fun ManageAccess(sftp: LibrarySftp) {
    val vault = sftp.vault
    val state = sftp.remote.state
    val ready = !sftp.busy && !sftp.client.working
    var forget by remember { mutableStateOf<String?>(null) }
    val close = { sftp.accessPanel = false }
    forget?.let { item ->
        val owner = vault.admin?.takeUnless { item == "device key" }
        val unknown = item != "device key" && vault.hasAdmin && owner == null
        val generated = owner?.ownsServerEntry == true
        val activity = LocalActivity.current
        var absent by remember(item, owner) { mutableStateOf(false) }
        var exclusive by remember(item, owner) { mutableStateOf(false) }
        val remoteRemoval = generated && !absent
        AlertDialog(onDismissRequest = { forget = null }, title = { Text("Forget $item?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item != "device key" && vault.hasAdmin) {
                        Text("If this is your last working Owner key, you may have to repeat manual setup. Test another Owner login before continuing.",
                            color = MaterialTheme.colorScheme.error)
                        if (generated && owner != null) {
                            with(owner.binding) { Text("$account@$host:$port") }
                            Text("Doxa will remove this generated public key from authorized_keys, then permanently delete its private key from this phone. Existing SSH sessions stay open.")
                        } else if (unknown) {
                            Text("This phone can’t identify the old key. Check the server manually before clearing this entry.")
                        } else {
                            Text("This key was supplied separately. Forgetting the local copy leaves the original file and server entry untouched.")
                        }
                    } else Text("Deleting a key on this device is permanent. Keep another way to sign in.")
                    if (item != "Owner key" && vault.device != null)
                        Text("Remove the matching SFTP device line from authorized_keys separately.")
                    if (item != "device key" && vault.pairedGrant != null)
                        Text("This also deletes the paired reading key and ends everyday access on this phone. Revoke its device grant separately. Other phones keep their access.")
                    if (item != "Owner key") vault.device?.let { PublicLine("Device key", it) }
                    owner?.let { PublicLine("Owner key", it) }
                    Text(if (item == "connection") "All saved keys and the profile will be forgotten. Downloaded books stay."
                        else "Your connection profile and downloaded books stay.")
                    if (remoteRemoval) KeyHelperConsent()
                    if (remoteRemoval) Row {
                        Checkbox(exclusive, { exclusive = it })
                        Text("No one else is editing SSH keys. Remove the exact public line shown above.")
                    }
                    if (generated || unknown) Row {
                        Checkbox(absent, { absent = it; exclusive = false })
                        Text("I checked the server. This key was never installed or has already been removed.")
                    }
                }
            }, dismissButton = { TextButton({ forget = null }) { Text("Cancel") } },
            confirmButton = {
                val allow = ready && (!unknown || absent) && (!remoteRemoval || (exclusive && activity != null))
                TextButton({
                    when {
                        item == "device key" -> { forget = null; sftp.clearSignIn() }
                        remoteRemoval -> {
                            val target = requireNotNull(owner).binding.destination()
                            sftp.authenticate(requireNotNull(activity), target, forRetirement = true) {
                                if (forget == item && vault.admin == owner && exclusive && !absent) {
                                    forget = null
                                    sftp.forgetAccess(owner, item == "connection", false, sftp.authorization.guard(target))
                                }
                            }
                        }
                        else -> {
                            forget = null
                            sftp.forgetAccess(owner, item == "connection", absent)
                        }
                    }
                }, enabled = allow) {
                    Text(if (remoteRemoval) "Remove and forget" else "Forget locally", color = MaterialTheme.colorScheme.error)
                }
            })
        return
    }
    AlertDialog(onDismissRequest = close, title = { Text("Manage access") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (sftp.handoff.available) {
                OutlinedButton(sftp.handoff::open, Modifier.fillMaxWidth(), enabled = ready && !sftp.connected) {
                    Text("Switch between sharing and personal SFTP")
                }
                if (sftp.connected) Text("Disconnect this phone first. Finish any pending transfers before switching writers.")
            }
            UserAccessEntry(sftp)
            if (state?.readerRole != null) {
                Text("Your reader key is saved on this phone. Ask the library owner to change or revoke access.")
                TextButton({ forget = "connection" }, enabled = ready) { Text("Forget connection and keep files") }
                return@Column
            }
            if (sftp.users.canManage) {
                OutlinedButton({ sftp.linking = true }, Modifier.fillMaxWidth(), enabled = ready) {
                    Text("Enroll new device")
                }
            }
            if (sftp.administrators.available) {
                Button(sftp.administrators::open, Modifier.fillMaxWidth(), enabled = ready) {
                    Text("Add an Owner key")
                }
                if (vault.pendingAdministrator != null)
                    Text("Your new Owner key is waiting for verification. Open Add an Owner key to finish.")
            }
            val device = vault.device
            if (vault.legacy) Text("Your old imported key is disabled. Remove the saved copy and link a device key. Your books and pending transfers stay here.")
            if (device != null) {
                val incompatible = state?.binding != device.binding || state.mode != Mode.SFTP || device.purpose != Mode.SFTP
                if (incompatible)
                    Text("This device key is for the previous setup. Remove the old line on the server, forget this device key and generate a replacement.")
                else if (!vault.verified)
                    Text("Ask the server owner to add this entire line to authorized_keys for ${device.binding.account}@${device.binding.host}. Verify the connection afterward.")
                if (device.purpose == Mode.SFTP) Text("Use a dedicated SFTP account confined to the library. This line alone does not limit which files the account can access.")
                PublicLine("Device key", device)
                Button({ sftp.reconnect() }, enabled = ready && !sftp.connected && !incompatible) {
                    Text(if (vault.verified) "Reconnect" else "Verify device access")
                }
            } else if (!vault.saved && state?.mode == Mode.SFTP && !state.isOwnerFallback) {
                Text("Generate a device key for everyday reading. The private key stays in Android Keystore. You’ll install one public line on the server.")
                Button({ sftp.createDevice(state.binding) }, enabled = ready) { Text("Generate device key") }
            }
            if (vault.saved) {
                if (device == null && !vault.legacy) Text("Device key unavailable. Forget this key and enroll again.")
                TextButton({ forget = "device key" }, enabled = ready) { Text("Forget device key") }
            }
            vault.admin?.let { PublicLine("Owner key", it) }
            sftp.enrollment.device?.takeIf(vault::pairedWith)?.let { companion ->
                val security by produceState("Checking Android Keystore…", companion) {
                    value = withContext(Dispatchers.IO) {
                        try {
                            vault.companionSecurity(companion)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            "Can’t read the security level. Check Android Keystore."
                        }
                    }
                }
                Text("Paired reading key", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(security + " · " + companion.fingerprint) }
                if (!vault.pairVerified)
                    Text("Setup pending. Verify this phone’s reading key in Link devices.")
            }
            if (vault.hasAdmin) TextButton({ forget = "Owner key" }, enabled = ready) { Text("Forget Owner key") }
            TextButton({ close(); sftp.setup = true }, enabled = ready && !sftp.connected) { Text("SSH setup and Cloud Librarian") }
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
    if (sftp.users.showing) {
        UserAccessDialog(sftp.users)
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
    if (sftp.accessPanel && remote.proposal == null && sftp.message == null) ManageAccess(sftp)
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
        AlertDialog(
            onDismissRequest = cancel,
            properties = androidx.compose.ui.window.DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
            title = { Text(if (sftp.upgradeRequested) "Install Cloud Librarian" else "Cloud Library · SSH") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            },
            dismissButton = { TextButton(cancel, enabled = !sftp.busy) { Text("Cancel") } },
            confirmButton = {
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
                }, enabled = !sftp.busy && host.isNotBlank() && user.isNotBlank() && folder.startsWith("/") &&
                    (port.toIntOrNull() ?: 0) in 1..65535 && !reading && folder.trim() != "/" &&
                    (fingerprint == null || reuse || if (useKey) (if (paste) pasted.isNotBlank() else privateKey != null) else password.isNotEmpty())) {
                    Text(when {
                        fingerprint == null -> "Check server"
                        editable -> "Trust and connect"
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
