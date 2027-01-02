package io.github.fpqc.doxa

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.cloudlibrary.SshAddress
import io.github.fpqc.doxa.cloudlibrary.SshRoutes
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PublicLine(title: String, key: CloudKey, reviewing: Boolean = false) {
    var expanded by remember(key) { mutableStateOf(false) }
    val protection = keyProtectionLabel(key.hardware)
    if (!reviewing) CloudRow(title, if (expanded) safeStringResource(R.string.cl_setup_hide_details)
        else safeStringResource(R.string.cl_setup_view_details, protection),
        Icons.Default.Lock) { expanded = !expanded }
    if (!reviewing && !expanded) return
    if (key.full) Text(safeStringResource(R.string.cl_setup_public_line_hint))
    val line = remember(key) {
        val label = listOf(key.binding.account, android.os.Build.MODEL, BuildConfig.FLAVOR,
            BuildConfig.BUILD_TYPE, if (key.full) "Owner" else "SFTP").joinToString(" - ") {
            it.replace(Regex("[^A-Za-z0-9._-]+"), "_").take(30)
        }
        key.line() + " Doxa: $label"
    }
    SelectionContainer {
        Column {
            Text(protection + " · " + key.fingerprint)
            Text(line, style = MaterialTheme.typography.bodySmall)
        }
    }
    val context = LocalContext.current
    TextButton({
        context.getSystemService(android.content.ClipboardManager::class.java)
            .setPrimaryClip(android.content.ClipData.newPlainText(title, line))
    }) { Text(safeStringResource(R.string.cl_setup_copy_public)) }
    ExportPublicKeyButton(line)
}

@Composable
internal fun CloudAccount(sftp: LibrarySftp, page: CloudPage, go: (CloudPage) -> Unit) {
    val vault = sftp.vault
    val state = sftp.remote.state
    val ready = !sftp.busy && !sftp.client.working
    val binding = state?.binding ?: vault.admin?.binding ?: sftp.enrollment.device?.binding ?: vault.device?.binding
    key(sftp, page, binding) {
        val removal = remember { mutableStateOf<Removal?>(null) }
        DisposableEffect(removal) { onDispose { removal.value = null } }
        RemovalDialog(sftp, ready, removal)
        when (page) {
            CloudPage.CONNECTION -> ConnectionPage(sftp, ready, removal, go)
            CloudPage.KEYS -> DeviceKeysPage(sftp, ready, removal)
            CloudPage.SHARING -> SharingPage(sftp, ready, go)
            else -> error("Expected a connection, sharing or key screen")
        }
    }
}

private enum class Removal { PROFILE_ONLY, CONNECTION, SFTP_KEY, OWNER_KEY }

@Composable
private fun RemovalDialog(sftp: LibrarySftp, ready: Boolean, removal: MutableState<Removal?>) {
    val vault = sftp.vault
    var forget by removal
    if (forget == Removal.PROFILE_ONLY) {
        AlertDialog(onDismissRequest = { forget = null },
            title = { Text(safeStringResource(R.string.cl_forget_only)) },
            text = { Text(safeStringResource(R.string.cl_keep_keys)) },
            confirmButton = { TextButton({
                forget = null
                sftp.forgetProfileOnly()
            }, enabled = ready) { Text(safeStringResource(R.string.cl_forget_only)) } },
            dismissButton = { TextButton({ forget = null }) { Text(safeStringResource(R.string.cl_setup_cancel)) } })
    }
    forget?.takeUnless { it == Removal.PROFILE_ONLY }?.let { item ->
        val owner = vault.admin?.takeUnless { item == Removal.SFTP_KEY }
        val unknown = item != Removal.SFTP_KEY && vault.hasAdmin && owner == null
        val generated = owner?.ownsServerEntry == true
        val activity = LocalActivity.current
        var absent by remember(item, owner) { mutableStateOf(false) }
        var exclusive by remember(item, owner) { mutableStateOf(false) }
        val remoteRemoval = generated && !absent
        val question = when (item) {
            Removal.SFTP_KEY -> R.string.cl_setup_remove_sftp_question
            Removal.OWNER_KEY -> R.string.cl_setup_remove_owner_question
            else -> R.string.cl_setup_remove_connection_question
        }
        AlertDialog(onDismissRequest = { forget = null }, title = { Text(safeStringResource(question)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item != Removal.SFTP_KEY && vault.hasAdmin) {
                        Text(safeStringResource(R.string.cl_setup_last_owner),
                            color = MaterialTheme.colorScheme.error)
                        if (generated && owner != null) {
                            with(owner.binding) { Text("$account@$host:$port") }
                            Text(safeStringResource(R.string.cl_setup_retire_owner))
                        } else if (unknown) {
                            Text(safeStringResource(R.string.cl_setup_unknown_key))
                        } else {
                            Text(safeStringResource(R.string.cl_setup_supplied_key))
                        }
                    } else Text(safeStringResource(R.string.cl_setup_permanent_key))
                    if (item != Removal.OWNER_KEY && vault.device != null)
                        Text(safeStringResource(R.string.cl_setup_remove_sftp_line))
                    if (item != Removal.SFTP_KEY && vault.pairedGrant != null)
                        Text(safeStringResource(R.string.cl_setup_remove_reading))
                    if (item != Removal.OWNER_KEY) vault.device?.let { PublicLine(safeStringResource(R.string.cl_setup_sftp_key), it, reviewing = true) }
                    owner?.let { PublicLine(safeStringResource(R.string.cl_setup_owner_key), it, reviewing = true) }
                    Text(if (item == Removal.CONNECTION) safeStringResource(R.string.cl_setup_remove_all)
                        else safeStringResource(R.string.cl_setup_keep_profile))
                    if (remoteRemoval) KeyHelperConsent()
                    if (remoteRemoval) Row {
                        Checkbox(exclusive, { exclusive = it })
                        Text(safeStringResource(R.string.cl_setup_exclusive_remove))
                    }
                    if (generated || unknown) Row {
                        Checkbox(absent, { absent = it; exclusive = false })
                        Text(safeStringResource(R.string.cl_setup_checked_absent))
                    }
                }
            }, dismissButton = { TextButton({ forget = null }) { Text(safeStringResource(R.string.cl_setup_cancel)) } },
            confirmButton = {
                val allow = ready && (!unknown || absent) && (!remoteRemoval || (exclusive && activity != null))
                TextButton({
                    when {
                        item == Removal.SFTP_KEY -> { forget = null; sftp.clearSignIn() }
                        remoteRemoval -> {
                            val target = requireNotNull(owner).binding.destination()
                            sftp.authenticate(requireNotNull(activity), target, forRetirement = true) {
                                if (forget == item && vault.admin == owner && exclusive && !absent) {
                                    forget = null
                                    sftp.forgetAccess(owner, item == Removal.CONNECTION, false, sftp.authorization.guard(target))
                                }
                            }
                        }
                        else -> {
                            forget = null
                            sftp.forgetAccess(owner, item == Removal.CONNECTION, absent)
                        }
                    }
                }, enabled = allow) {
                    Text(safeStringResource(when {
                        remoteRemoval -> R.string.cl_setup_remove_remote
                        item == Removal.CONNECTION -> R.string.cl_setup_remove_connection
                        else -> R.string.cl_setup_remove_local
                    }), color = MaterialTheme.colorScheme.error)
                }
            })
    }
}

@Composable
private fun ConnectionPage(
    sftp: LibrarySftp, ready: Boolean, removal: MutableState<Removal?>, go: (CloudPage) -> Unit,
) {
    var forget by removal
    val reconnectActivity = LocalActivity.current
    val vault = sftp.vault
    val state = sftp.remote.state
    val binding = state?.binding ?: vault.admin?.binding ?: sftp.enrollment.device?.binding ?: vault.device?.binding
    CloudSection(safeStringResource(R.string.cl_setup_server))
    if (binding != null) {
        val verified = remember(binding, sftp.routeRevision) {
            with(binding) { SshRoutes.lookup(host, port, account, fingerprint) }
        }
        val route = verified.address
        sftp.changedServer?.takeIf { it.first == binding }?.second?.let { next ->
            val cancel = { sftp.changedServer = null }
            AlertDialog(onDismissRequest = cancel,
                title = { Text(safeStringResource(R.string.cl_changed_server)) },
                text = { SelectionContainer { Text(safeStringResource(R.string.cl_changed_check,
                    next.address.host, next.address.port.toString(), verified.fingerprint, next.fingerprint)) } },
                confirmButton = { TextButton({ sftp.changeAddress(binding, next.address, next) }, enabled = ready) {
                    Text(safeStringResource(R.string.cl_changed_trust))
                } }, dismissButton = { TextButton(cancel) { Text(safeStringResource(R.string.cl_setup_cancel)) } })
        }
        var editing by remember(route) { mutableStateOf(false) }
        CloudRow(route.host, safeStringResource(R.string.cl_setup_account_port,
            binding.account, route.port.toString()), Icons.Default.Edit, ready && !sftp.connected) { editing = true }
        if (editing) {
            var host by remember { mutableStateOf(route.host) }
            var port by remember { mutableStateOf(route.port.toString()) }
            val address = runCatching { SshAddress(host.trim(), port.toInt()) }.getOrNull()
            AlertDialog(onDismissRequest = { editing = false },
                title = { Text(safeStringResource(R.string.cl_setup_edit_server)) },
                text = {
                    Column {
                        CloudHostFields(host, { host = it }, port, { port = it })
                        Text(safeStringResource(R.string.cl_route_check))
                    }
                }, confirmButton = {
                    TextButton({
                        editing = false
                        sftp.changeAddress(binding, requireNotNull(address))
                    }, enabled = address != null && ready) { Text(safeStringResource(R.string.cl_setup_check_server)) }
                }, dismissButton = {
                    TextButton({ editing = false }) { Text(safeStringResource(R.string.cl_setup_cancel)) }
                })
        }
        CloudRow(safeStringResource(R.string.cl_setup_folder), binding.root, Icons.Default.Folder)
        var details by remember(binding) { mutableStateOf(false) }
        CloudRow(safeStringResource(R.string.cl_setup_details),
            safeStringResource(R.string.cl_setup_details_hint), Icons.Default.Info) { details = !details }
        if (details) SelectionContainer {
            Column {
                CloudHint(verified.fingerprint)
                CloudHint(binding.libraryId)
            }
        }
    }
    CloudSection(safeStringResource(R.string.cl_setup_session))
    if (sftp.connected) {
        CloudRow(safeStringResource(if (state?.isOwnerFallback == true) R.string.cl_setup_finish_sftp else R.string.cl_setup_disconnect),
            safeStringResource(R.string.cl_setup_keep_sign_in), ImageVector.vectorResource(R.drawable.cloud_off), ready) {
            sftp.disconnect()
        }
    } else if (state?.needsUpgradeLink(sftp.enrollment.device != null) == true) {
        CloudRow(safeStringResource(R.string.cl_setup_finish_setup), safeStringResource(R.string.cl_setup_verify_upgrade),
            Icons.Default.PhoneAndroid, ready) { sftp.linking = true }
    } else if (state?.isOwnerFallback == true) {
        CloudRow(safeStringResource(R.string.cl_setup_personal), safeStringResource(R.string.cl_setup_review_session), Icons.Default.Folder,
            ready && sftp.handoff.available) { go(CloudPage.SHARING) }
    } else {
        if (state == null && sftp.enrollment.verified && sftp.enrollment.device != null)
            CloudRow(safeStringResource(R.string.cl_setup_reconnect), safeStringResource(R.string.cl_setup_use_saved),
                Icons.Default.Refresh, ready) { sftp.useOwner() }
        if (sftp.canResume()) CloudRow(safeStringResource(R.string.cl_setup_reconnect),
            safeStringResource(R.string.cl_setup_use_saved), Icons.Default.Refresh, ready) {
            sftp.reconnect(activity = reconnectActivity)
        }
        sftp.reconnectError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!sftp.readers.saved && state?.readerRole == null)
            CloudRow(safeStringResource(R.string.cl_setup_set_up), safeStringResource(R.string.cl_setup_check_owner), Icons.Default.Lock, ready) {
                sftp.setup = true
            }
    }
    if (state != null) {
        CloudSection(safeStringResource(R.string.cl_setup_remove_section))
        if (!state.isOwnerFallback) {
            CloudRow(safeStringResource(R.string.cl_forget_only), safeStringResource(R.string.cl_keep_keys),
                Icons.Default.Lock, ready) { forget = Removal.PROFILE_ONLY }
        }
        CloudRow(safeStringResource(R.string.cl_remove_with_keys), safeStringResource(R.string.cl_setup_review_removal),
            Icons.Default.Delete, ready, danger = true) { forget = Removal.CONNECTION }
    }
}

@Composable
private fun SharingPage(sftp: LibrarySftp, ready: Boolean, go: (CloudPage) -> Unit) {
    val state = sftp.remote.state
    val personal = state?.mode == Mode.SFTP
    CloudSection(safeStringResource(if (personal) R.string.cl_setup_personal else R.string.cl_setup_librarian))
    if (personal) CloudHint(safeStringResource(R.string.cl_setup_personal_hint))
    else CloudHint(safeStringResource(R.string.cl_setup_disconnect_hint))
    if (sftp.connected) {
        CloudRow(safeStringResource(R.string.cl_setup_connection), safeStringResource(R.string.cl_setup_disconnect_first),
            Icons.Default.Cloud) { go(CloudPage.CONNECTION) }
    } else if (sftp.handoff.available) {
        CloudRow(safeStringResource(R.string.cl_setup_sharing), safeStringResource(R.string.cl_setup_sharing_hint),
            Icons.Default.Share, ready, onClick = sftp.handoff::open)
    } else if (personal && state?.isOwnerFallback == false && BuildConfig.FLAVOR == "libre") {
        CloudRow(safeStringResource(R.string.cl_setup_install), safeStringResource(R.string.cl_setup_install_hint),
            Icons.Default.Cloud, ready, onClick = sftp::upgrade)
    } else CloudHint(safeStringResource(R.string.cl_setup_use_owner))
}

@Composable
private fun DeviceKeysPage(sftp: LibrarySftp, ready: Boolean, removal: MutableState<Removal?>) {
    var forget by removal
    val reconnectActivity = LocalActivity.current
    val vault = sftp.vault
    val state = sftp.remote.state
    UserAccessEntry(sftp)
    if (state?.readerRole != null || sftp.readers.saved) {
        CloudRow(safeStringResource(R.string.cl_setup_keys), safeStringResource(R.string.cl_setup_keys_hint), Icons.Default.PhoneAndroid, ready,
            onClick = sftp.readers::openReader)
        CloudHint(safeStringResource(R.string.cl_setup_ask_owner))
        return
    }
    val device = vault.device
    if (vault.legacy) CloudHint(safeStringResource(R.string.cl_setup_legacy))
    if (device != null) {
        val incompatible = state?.binding != device.binding || state.mode != Mode.SFTP || device.purpose != Mode.SFTP
        PublicLine(safeStringResource(R.string.cl_setup_sftp_key), device)
        if (incompatible) CloudHint(safeStringResource(R.string.cl_setup_previous_key))
        else {
            if (!vault.verified) CloudHint(safeStringResource(R.string.cl_setup_install_sftp))
            if (!sftp.connected && sftp.enrollment.device == null)
                CloudRow(safeStringResource(if (vault.verified) R.string.cl_setup_reconnect else R.string.cl_setup_verify_connect),
                    icon = Icons.Default.Refresh, enabled = ready) { sftp.reconnect(activity = reconnectActivity) }
        }
    } else if (sftp.files.saved != null) {
        CloudRow(safeStringResource(R.string.cl_setup_forget_file), safeStringResource(R.string.cl_setup_forget_file_hint),
            enabled = ready) { sftp.forgetPersonalFile() }
    } else if (!vault.saved && state?.mode == Mode.SFTP && !state.isOwnerFallback) {
        CloudRow(safeStringResource(R.string.cl_setup_generate_sftp), safeStringResource(R.string.cl_setup_generate_sftp_hint),
            Icons.Default.Lock, ready) { sftp.createDevice(state.binding) }
    }
    if (vault.saved && device == null && !vault.legacy)
        CloudHint(safeStringResource(R.string.cl_setup_unavailable_sftp))
    vault.admin?.let { PublicLine(safeStringResource(R.string.cl_setup_owner_key), it) }
    sftp.enrollment.device?.takeIf(vault::pairedWith)?.let { companion ->
        val security by produceState(safeStringResource(R.string.cl_setup_checking_keystore), companion) {
            value = withContext(Dispatchers.IO) {
                try {
                    keyProtectionLabel(vault.companionSecurity(companion))
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    cloudText(R.string.cl_setup_security_failed)
                }
            }
        }
        Text(safeStringResource(R.string.cl_setup_reading_key), style = MaterialTheme.typography.titleMedium)
        SelectionContainer { Text(security + " · " + companion.fingerprint) }
        if (!vault.pairVerified)
            CloudRow(safeStringResource(R.string.cl_setup_finish_setup),
                safeStringResource(R.string.cl_setup_verify_reading), Icons.Default.PhoneAndroid, ready) {
                sftp.linking = true
            }
    }
    if (sftp.administrators.available) {
        CloudRow(safeStringResource(when {
            vault.pendingAdministrator != null -> R.string.cl_setup_verify_owner
            vault.hasAdmin -> R.string.cl_enroll_authorize_ssh
            else -> R.string.cl_setup_request_full
        }),
            safeStringResource(if (sftp.connected) R.string.cl_setup_review_full else R.string.cl_setup_reconnect_first),
            Icons.Default.Add, ready && sftp.connected, onClick = sftp.administrators::open)
    }
    if (vault.saved || vault.hasAdmin) CloudSection(safeStringResource(R.string.cl_setup_remove_section))
    if (vault.saved) CloudRow(safeStringResource(R.string.cl_setup_remove_sftp), enabled = ready, danger = true) { forget = Removal.SFTP_KEY }
    if (vault.hasAdmin) CloudRow(safeStringResource(R.string.cl_setup_remove_owner), safeStringResource(R.string.cl_setup_remove_owner_hint),
        enabled = ready, danger = true) { forget = Removal.OWNER_KEY }
}
