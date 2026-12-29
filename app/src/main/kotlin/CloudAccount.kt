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
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PublicLine(title: String, key: CloudKey, reviewing: Boolean = false) {
    var expanded by remember(key) { mutableStateOf(false) }
    if (!reviewing) CloudRow(title, if (expanded) "Hide public details" else key.hardware + " · View public details",
        Icons.Default.Lock) { expanded = !expanded }
    if (!reviewing && !expanded) return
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
internal fun CloudAccount(sftp: LibrarySftp, page: CloudPage, go: (CloudPage) -> Unit) {
    val vault = sftp.vault
    val state = sftp.remote.state
    val ready = !sftp.busy && !sftp.client.working
    var forget by remember(state?.binding) { mutableStateOf<String?>(null) }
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
                    if (item != "Owner key") vault.device?.let { PublicLine("Device key", it, reviewing = true) }
                    owner?.let { PublicLine("Owner key", it, reviewing = true) }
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
    }
    when (page) {
        CloudPage.CONNECTION -> {
            val binding = state?.binding
            CloudSection("Server")
            if (binding != null) {
                CloudRow(binding.host, binding.account + " · Port " + binding.port, Icons.Default.Lock)
                CloudRow("Folder", binding.root, Icons.Default.Folder)
                var details by remember(binding) { mutableStateOf(false) }
                CloudRow("Details", "Server fingerprint and library ID", Icons.Default.Info) { details = !details }
                if (details) SelectionContainer {
                    Column {
                        CloudHint(binding.fingerprint)
                        CloudHint(binding.libraryId)
                    }
                }
            }
            CloudSection("Session")
            if (sftp.connected) {
                CloudRow(if (state?.isOwnerFallback == true) "Finish personal SFTP session" else "Disconnect",
                    "Keep this phone’s sign-in and downloads", ImageVector.vectorResource(R.drawable.cloud_off), ready) {
                    sftp.disconnect()
                }
            } else if (state?.needsUpgradeLink(sftp.enrollment.device != null) == true) {
                CloudRow("Finish linking", "Verify the reading key to complete the Cloud Librarian upgrade",
                    Icons.Default.PhoneAndroid, ready) { sftp.linking = true }
            } else if (state?.isOwnerFallback == true) {
                CloudRow("Personal SFTP", "Review access before starting a session", Icons.Default.Folder,
                    ready && sftp.handoff.available) { go(CloudPage.SHARING) }
            } else {
                if (sftp.canResume()) CloudRow("Reconnect", "Use this phone’s saved key", Icons.Default.Refresh, ready) {
                    sftp.reconnect()
                }
                sftp.reconnectError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (!sftp.readers.saved && state?.readerRole == null)
                    CloudRow("Set up with SSH", "Check the server or recover Owner access", Icons.Default.Lock, ready) {
                        sftp.setup = true
                    }
            }
            if (state != null) {
                CloudSection("Remove from this phone")
                CloudRow("Forget connection…", "Review which keys will be removed. Downloaded books stay.",
                    Icons.Default.Delete, ready, danger = true) { forget = "connection" }
            }
        }
        CloudPage.SHARING -> {
            val personal = state?.mode == Mode.SFTP
            CloudSection(if (personal) "Personal SFTP" else "Cloud Librarian")
            if (personal) CloudHint("Only one device should write at a time. Invitations are unavailable in this mode.")
            else CloudHint("Disconnecting this phone leaves sharing active for everyone else.")
            if (sftp.connected) {
                CloudRow("Connection", "Disconnect this phone before changing how the library is shared",
                    Icons.Default.Cloud) { go(CloudPage.CONNECTION) }
            } else if (sftp.handoff.available) {
                CloudRow("Review sharing", "Check the server and active devices before changing access",
                    Icons.Default.Share, ready, onClick = sftp.handoff::open)
            } else if (personal && state?.isOwnerFallback == false && BuildConfig.FLAVOR == "libre") {
                CloudRow("Install Cloud Librarian", "Review the installation and sharing options",
                    Icons.Default.Cloud, ready, onClick = sftp::upgrade)
            } else CloudHint("Use a phone with the paired Owner key to review or resume sharing.")
        }
        CloudPage.KEYS -> {
            UserAccessEntry(sftp)
            if (state?.readerRole != null || sftp.readers.saved) {
                CloudRow("Reader access", "Review this phone’s reader key", Icons.Default.PhoneAndroid, ready,
                    onClick = sftp.readers::openReader)
                CloudHint("Ask the library owner to change your permissions.")
                return
            }
            val device = vault.device
            if (vault.legacy) CloudHint("Remove the old imported key and link a device key. Downloads stay here.")
            if (device != null) {
                val incompatible = state?.binding != device.binding || state.mode != Mode.SFTP || device.purpose != Mode.SFTP
                PublicLine("Device key", device)
                if (incompatible) CloudHint("This key belongs to a previous setup. Remove its old server entry before forgetting it.")
                else {
                    if (!vault.verified) CloudHint("Install the complete public line in authorized_keys for this account before verifying. Use a dedicated account confined to this library.")
                    if (!sftp.connected && sftp.enrollment.device == null)
                        CloudRow(if (vault.verified) "Reconnect" else "Verify device access",
                            icon = Icons.Default.Refresh, enabled = ready) { sftp.reconnect() }
                }
            } else if (!vault.saved && state?.mode == Mode.SFTP && !state.isOwnerFallback) {
                CloudRow("Generate device key", "The private key stays in Android Keystore. Install the public line on your server.",
                    Icons.Default.Lock, ready) { sftp.createDevice(state.binding) }
            }
            if (vault.saved && device == null && !vault.legacy)
                CloudHint("Device key unavailable. Forget this key and enroll again.")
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
                    CloudRow("Finish linking", "Verify this phone’s reading key", Icons.Default.PhoneAndroid, ready) {
                        sftp.linking = true
                    }
            }
            if (sftp.administrators.available) {
                CloudRow(if (vault.pendingAdministrator != null) "Finish Owner key verification" else "Add an Owner key",
                    if (sftp.connected) "Review full SSH access" else "Reconnect to continue",
                    Icons.Default.Add, ready && sftp.connected, onClick = sftp.administrators::open)
            }
            if (vault.saved || vault.hasAdmin) CloudSection("Remove from this phone")
            if (vault.saved) CloudRow("Forget device key…", enabled = ready, danger = true) { forget = "device key" }
            if (vault.hasAdmin) CloudRow("Forget Owner key…", "Review the server entry and paired reading key",
                enabled = ready, danger = true) { forget = "Owner key" }
        }
        else -> error("Expected a connection, sharing or key screen")
    }
}
