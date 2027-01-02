package io.github.fpqc.doxa

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.LocalActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextDirection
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
internal fun CloudHostFields(host: String, setHost: (String) -> Unit, port: String, setPort: (String) -> Unit) {
    // Keep all five port digits visible. Wrap the fields together with their labels
    // instead of squeezing the host or recreating a focused input when the IME opens.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val portWidth = 32.dp + 60.dp * scale
        val gap = 8.dp
        val available = maxWidth
        val stack = maxWidth < portWidth + gap + 156.dp * scale
        val address = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap)) {
            OutlinedTextField(host, setHost, Modifier.width(if (stack) available else available - portWidth - gap),
                textStyle = address, label = { Text(safeStringResource(R.string.cl_setup_host)) }, singleLine = true)
            OutlinedTextField(port, setPort, Modifier.width(if (stack) available else portWidth),
                textStyle = address, label = { Text(safeStringResource(R.string.cl_setup_port)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
    }
}

@Composable
internal fun CloudLoginMethods(useKey: Boolean, enabled: Boolean, select: (Boolean) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!useKey, { select(false) }, { Text(safeStringResource(R.string.cl_setup_password)) }, enabled = enabled)
        FilterChip(useKey, { select(true) }, { Text(safeStringResource(R.string.cl_setup_key_file)) }, enabled = enabled)
    }
}

@Composable
internal fun CloudProviderOptions(onSftp: () -> Unit) {
    Button(onClick = onSftp, modifier = Modifier.fillMaxWidth()) { Text(safeStringResource(R.string.cl_setup_ssh)) }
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
    LaunchedEffect(sftp) { sftp.onLibraryShown(activity) }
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
    if (!sftp.busy) remote.proposal?.takeIf { it.needsConfirmation }?.let { RemoteApproval(sftp, it); return }
    val catalog by sftp.catalog.collectAsState()
    if (sftp.setup) {
        val saved = (remote.state?.binding ?: sftp.enrollment.device?.binding ?: sftp.vault.admin?.binding ?: sftp.vault.device?.binding)?.run { SftpDestination(host, port, account, root, fingerprint) }
            ?: catalog.destination
        val mode = when {
            BuildConfig.FLAVOR != "libre" -> Mode.SFTP
            remote.state?.mode == Mode.RESTRICTED -> Mode.SHELL
            sftp.upgradeRequested -> Mode.SHELL
            else -> remote.state?.mode ?: Mode.SHELL
        }
        key(sftp, saved, sftp.formId, mode) {
            val credentials = remember { SetupCredentials(sftp.lastKey, saved.fingerprint) }
            DisposableEffect(credentials) { onDispose { credentials.dispose() } }
            credentials.SetupForm(sftp, activity, saved, mode)
        }
    }
    sftp.message?.let { message ->
        AlertDialog(
            onDismissRequest = { sftp.message = null },
            text = { Text(message) },
            confirmButton = { TextButton({ sftp.message = null }) { Text(safeStringResource(R.string.cl_setup_ok)) } },
        )
    }
}

/** One form owns only its transient sign-in material. Never save this in a Bundle. */
internal class SetupCredentials(initialKey: Boolean, initialFingerprint: String? = null) {
    var fingerprint by mutableStateOf(initialFingerprint)
    var useKey by mutableStateOf(initialKey)
    var password by mutableStateOf("")
    var pasted by mutableStateOf("")
    var paste by mutableStateOf(false)
    var privateKey by mutableStateOf<ByteArray?>(null)
    var selectedUri by mutableStateOf<android.net.Uri?>(null)
    var rememberFile by mutableStateOf(false)
    var reading by mutableStateOf(false)
    var active = true
        private set

    fun dispose() {
        active = false
        clearCredentials()
    }

    fun clearCredentials() {
        privateKey?.fill(0)
        privateKey = null
        selectedUri = null
        rememberFile = false
        password = ""
        pasted = ""
    }
    fun useSetupKey(action: (ByteArray) -> Unit) {
        if (!active) return
        val bytes = if (paste) pasted.encodeToByteArray() else privateKey ?: return
        try {
            action(bytes)
        } finally {
            bytes.fill(0)
            clearCredentials()
        }
    }
}

@Composable
private fun SetupCredentials.rememberKeyPicker(sftp: LibrarySftp): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && active) scope.launch {
            reading = true
            clearCredentials()
            var loaded: ByteArray? = null
            try {
                // A cancelled dispatcher handoff can discard the return value. Retain
                // ownership until the active form has actually received the bytes.
                withContext(Dispatchers.IO) { loaded = context.readSftpKey(uri) }
                if (active) {
                    privateKey = loaded
                    selectedUri = uri
                    loaded = null
                }
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                if (active) sftp.message = cloudText(R.string.cl_setup_readable_key)
            } finally {
                loaded?.fill(0)
                reading = false
            }
        }
    }
    return { clearCredentials(); paste = false; picker.launch(arrayOf("*/*")) }
}

@Composable
private fun SetupCredentials.SetupForm(
    sftp: LibrarySftp, activity: android.app.Activity, saved: SftpDestination, mode: Mode,
) {
    val remote = sftp.remote
    val chooseKey = rememberKeyPicker(sftp)
    val editable = saved.fingerprint == null
    var host by remember { mutableStateOf(saved.host) }
    var port by remember { mutableStateOf(saved.port.toString()) }
    var user by remember { mutableStateOf(saved.user) }
    var customFolder by remember { mutableStateOf(saved.folder != "/" && saved.folder != HOME_LIBRARY) }
    var path by remember { mutableStateOf(if (customFolder) saved.folder else "") }
    val folder = if (customFolder) path else HOME_LIBRARY
    val hasSavedKey = sftp.vault.admin != null
    var reuse by remember(hasSavedKey) { mutableStateOf(hasSavedKey) }
    val canEdit = editable && fingerprint == null && !sftp.busy
    var savePassword by remember(fingerprint, useKey, reuse) { mutableStateOf(false) }
    fun passwordSaver(target: SftpDestination): (suspend (String) -> Unit)? =
        if (savePassword && !useKey && !reuse) ({ value -> saveSshPassword(activity, target, value) }) else null
    val target = SftpDestination(host.trim(), port.toIntOrNull() ?: 22, user.trim(), folder.trim(), fingerprint)
    val allowInstall = fingerprint != null && !reuse && !rememberFile && mode == Mode.SHELL &&
        !sftp.connected && !sftp.invitedOwner.pending && !sftp.readers.saved && remote.readerRole == null &&
        (!sftp.vault.hasAdmin || sftp.vault.admin?.canInstallFromSetup(target) == true)
    var once by remember(target, reuse, useKey, rememberFile) { mutableStateOf(false) }
    val cancel = { if (!sftp.busy) sftp.cancelRequest() }
    CloudWindow(safeStringResource(if (sftp.upgradeRequested) R.string.cl_setup_install else R.string.cl_setup_set_up), cancel) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canEdit) {
                CloudHostFields(host, { host = it }, port, { port = it })
                OutlinedTextField(user, { user = it }, label = { Text(safeStringResource(R.string.cl_setup_username)) }, singleLine = true)
                Row {
                    Checkbox(customFolder, { customFolder = it })
                    Text(safeStringResource(R.string.cl_setup_custom_folder))
                }
                if (customFolder) OutlinedTextField(path, { path = it }, label = { Text(safeStringResource(R.string.cl_setup_absolute_path)) }, singleLine = true,
                    supportingText = { Text(safeStringResource(R.string.cl_setup_dedicated)) })
            } else Text("$user@$host:$port" + if (customFolder) folder else "/~/Library", style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr))
            if (fingerprint != null) {
                if (editable) {
                    Text(safeStringResource(R.string.cl_setup_verify_fingerprint))
                    TextButton({ clearCredentials(); fingerprint = null }, enabled = !sftp.busy && !reading) { Text(safeStringResource(R.string.cl_setup_edit_server)) }
                }
                Text(fingerprint.orEmpty(), style = MaterialTheme.typography.bodySmall)
            }
            if (sftp.authorization.active()) {
                TextButton(sftp::lockAdmin) { Text(safeStringResource(R.string.cl_setup_lock_full)) }
            }
            if (fingerprint != null && !hasSavedKey && mode == Mode.SHELL) {
                for (source in sftp.servers?.otherOwners().orEmpty()) {
                    TextButton({
                        sftp.authenticate(activity, target) {
                            if (!active || fingerprint != target.fingerprint) return@authenticate
                            sftp.vault.reuseOwner(source, target.adminBinding())
                            clearCredentials()
                        }
                    }, enabled = !sftp.busy) {
                        Text(safeStringResource(R.string.cl_reuse_owner, source.binding.host))
                    }
                }
            }
            if (fingerprint != null) {
                CredentialInputs(sftp, activity, target, reuse, hasSavedKey, chooseKey,
                    setReuse = { reuse = it }, savePassword = savePassword, setSave = { savePassword = it })
                if (!reuse && allowInstall) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(once, { once = it }, enabled = !reading && !sftp.busy)
                    Text(safeStringResource(R.string.cl_login_once))
                }
            }
            if (sftp.busy) LinearProgressIndicator()
        }
        val ready = !sftp.busy && host.isNotBlank() && user.isNotBlank() && folder.startsWith("/") &&
            (port.toIntOrNull() ?: 0) in 1..65535 && !reading && folder.trim() != "/" &&
            (fingerprint == null || reuse || if (useKey) (if (paste) pasted.isNotBlank() else privateKey != null) else password.isNotEmpty())
        if (allowInstall && !once) {
            AddOwnerKey(target, ready, usingKey = useKey) {
                sftp.authorization.lock()
                sftp.authenticate(activity, target) {
                    if (active && !reuse && fingerprint == target.fingerprint) {
                        if (useKey) useSetupKey { sftp.installOwnerKey(target, password, setupKey = it) }
                        else {
                            sftp.installOwnerKey(target, password, onSaved = passwordSaver(target))
                            password = ""
                        }
                    }
                }
            }
        } else Button({
            when {
                fingerprint == null -> sftp.connect(target, "", mode = mode) { if (active) fingerprint = it }
                else -> sftp.authenticate(activity, target) {
                    if (!active || fingerprint != target.fingerprint) return@authenticate
                    if (useKey && !reuse) {
                        val file = selectedUri?.takeIf { rememberFile && !paste }
                        useSetupKey {
                            sftp.connect(target, password, it, if (file == null) mode else Mode.SFTP,
                                personalFile = file?.let { uri -> activity to uri }) {}
                        }
                    } else {
                        sftp.connect(target, if (reuse) "" else password, mode = mode, reuse = reuse,
                            onPasswordAccepted = passwordSaver(target)) {}
                        clearCredentials()
                    }
                }
            }
        }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), enabled = ready) {
            Text(when {
                fingerprint == null -> safeStringResource(R.string.cl_setup_check_server)
                editable -> safeStringResource(R.string.cl_setup_trust)
                else -> safeStringResource(R.string.cl_setup_connect)
            })
        }
    }
}

@Composable
private fun SetupCredentials.CredentialInputs(
    sftp: LibrarySftp, activity: android.app.Activity, target: SftpDestination,
    reuse: Boolean, hasSavedKey: Boolean, chooseKey: () -> Unit,
    setReuse: (Boolean) -> Unit, savePassword: Boolean, setSave: (Boolean) -> Unit,
) {
    val remote = sftp.remote
    Text(safeStringResource(R.string.cl_setup_full_warning))
    sftp.vault.admin?.let {
        Text(safeStringResource(R.string.cl_setup_original_login))
        PublicLine(safeStringResource(R.string.cl_setup_owner_key), it)
        Row {
            Checkbox(reuse, { value -> clearCredentials(); setReuse(value) }, enabled = !sftp.busy && !reading)
            Text(safeStringResource(R.string.cl_setup_use_owner_key))
        }
    }
    if (!reuse) {
        CloudLoginMethods(useKey, enabled = !sftp.busy && !reading) {
            clearCredentials()
            useKey = it
        }
        if (useKey) {
            if (!hasSavedKey) {
                TextButton({
                    sftp.authenticate(activity, target) { if (active && fingerprint == target.fingerprint) sftp.generateAdmin(target) }
                }, enabled = !sftp.busy) { Text(safeStringResource(R.string.cl_setup_generate_owner)) }
            }
            OutlinedButton(chooseKey, enabled = !reading && !sftp.busy) {
                Text(safeStringResource(if (privateKey == null) R.string.cl_setup_choose_key_file
                    else R.string.cl_setup_change_key_file))
            }
            TextButton({ clearCredentials(); paste = !paste }, enabled = !sftp.busy && !reading) {
                Text(safeStringResource(if (paste) R.string.cl_setup_use_file else R.string.cl_setup_paste))
            }
            if (paste) OutlinedTextField(pasted, { if (it.length <= 131072) pasted = it }, enabled = !sftp.busy,
                visualTransformation = PasswordVisualTransformation(), label = { Text(safeStringResource(R.string.cl_setup_key_type)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), maxLines = 3)
        }
        OutlinedTextField(password, { password = it }, enabled = !sftp.busy,
            label = { Text(safeStringResource(if (useKey) R.string.cl_setup_passphrase else R.string.cl_setup_password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        if (useKey) {
            if (selectedUri != null && !sftp.vault.saved && !sftp.upgradeRequested &&
                remote.state?.mode != Mode.RESTRICTED && remote.state?.isOwnerFallback != true) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(rememberFile, { rememberFile = it }, enabled = !sftp.busy && !reading)
                    Text(safeStringResource(R.string.cl_setup_remember_file))
                }
            }
            Text(safeStringResource(if (rememberFile) R.string.cl_setup_file_scope else R.string.cl_setup_temporary_file))
        } else key(target) {
            SshPasswordOptions(activity, target, !sftp.busy,
                save = savePassword, setSave = setSave,
                fill = { if (!sftp.busy && !useKey && !reuse && active && fingerprint == target.fingerprint) password = it })
        }
    }
}
