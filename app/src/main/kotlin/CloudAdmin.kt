package io.github.fpqc.doxa

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyInvitation

internal fun LibrarySftp.openCloudLibrary() {
    accessPanel = true
}

@Composable
internal fun CloudWindow(title: String, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = back, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn,
    )) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 620.dp).fillMaxSize()) {
                    Row(Modifier.heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(back) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                        }
                        Text(title, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
                    }
                    content()
                }
            }
        }
    }
}

@Composable
private fun CloudHeader(sftp: LibrarySftp) {
    val state = sftp.remote.state
    val name = state?.binding?.root?.substringAfterLast('/') ?: "Connect a library"
    val role = when {
        state?.readerRole != null -> ReaderRole.from(state.readerRole!!).title
        state?.mode == Mode.SFTP -> "Personal SFTP"
        sftp.users.canManage -> "Owner"
        else -> "Reduced access"
    }
    val detail = when {
        state == null -> "Keep your books on a server you control."
        !sftp.connected -> "Offline · " + state.binding.host
        else -> "Connected · " + role
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        CloudTile(if (sftp.connected) Icons.Default.Cloud else ImageVector.vectorResource(R.drawable.cloud_off))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CloudAdmin(sftp: LibrarySftp, requested: CloudPage, navigate: (CloudPage) -> Unit) {
    val users = sftp.users
    val state = sftp.remote.state
    val permissions = CloudNavigation(state != null, sftp.hasCloudServer,
        state?.mode == Mode.RESTRICTED && (users.canListOwn || state.readerRole != null),
        sftp.client.canManageLibrary)
    val page = permissions.visible(requested)
    val roster = users.showing && (if (users.admin) users.canManage else users.canListOwn)
    LaunchedEffect(roster, users.showing, users.busy) {
        if (!roster && users.showing && !users.busy) users.close()
    }
    val root = page in permissions.tabs && !roster
    val closed = {
        sftp.authorization.lock()
        sftp.transfers.focus = null
        sftp.accessPanel = false
    }
    var openedFrom by remember(sftp) { mutableStateOf<CloudPage?>(null) }
    fun go(next: CloudPage) {
        openedFrom = page
        if (next != CloudPage.TRANSFER) sftp.transfers.focus = null
        navigate(permissions.visible(next))
    }
    fun back() {
        if (roster) users.back() else permissions.parent(page, openedFrom)?.let(::go) ?: closed()
    }
    // A demotion must not leave a suspended maintenance screen that returns on a later promotion.
    LaunchedEffect(requested, page) { if (requested != page) go(page) }
    val title = when {
        roster -> users.pageTitle
        root -> stringResource(R.string.cloud_library_title)
        else -> page.title
    }
    CloudWindow(title, ::back) {
        val refresh = page == CloudPage.ACTIVITY && !roster && sftp.connected
        val pinHeader = root && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 500
        if (pinHeader) CloudHeader(sftp)
        if (root && permissions.tabs.size > 1) {
            PrimaryTabRow(selectedTabIndex = permissions.tabs.indexOf(page)) {
                for (tab in permissions.tabs) Tab(page == tab, { go(tab) },
                    text = { Text(if (tab == CloudPage.PEOPLE && !users.canManage) "My profile" else tab.title) })
            }
        }
        if (sftp.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        key(page, if (roster) users.pageKey else null) {
            PullToRefreshBox(
                isRefreshing = refresh && sftp.client.refreshing,
                onRefresh = { if (refresh && !sftp.busy) sftp.client.pullInventory() },
                enabled = refresh && !sftp.busy,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    if (root && !pinHeader) CloudHeader(sftp)
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                        when {
                            roster -> UserAccessContent(users)
                            page == CloudPage.ACTIVITY -> {
                                CloudLanding(sftp, ::go)
                                if (state != null && !permissions.people && !permissions.server) PhoneLinks(sftp, ::go)
                                if (state != null) CloudActivityContent(sftp, page, ::go, closed)
                            }
                            page == CloudPage.PEOPLE -> {
                                CloudPeopleContent(sftp)
                                if (!permissions.server) PhoneLinks(sftp, ::go)
                            }
                            page == CloudPage.SERVER || page == CloudPage.STATUS -> CloudServerContent(sftp, page, ::go)
                            page == CloudPage.KEYS || page == CloudPage.CONNECTION || page == CloudPage.SHARING ->
                                CloudAccount(sftp, page, ::go)
                            else -> CloudActivityContent(sftp, page, ::go, closed)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhoneLinks(sftp: LibrarySftp, go: (CloudPage) -> Unit) {
    CloudSection("This phone")
    CloudRow("Connection", sftp.remote.state?.binding?.host, Icons.Default.Cloud) { go(CloudPage.CONNECTION) }
    CloudRow("Keys on this phone", icon = Icons.Default.Lock) { go(CloudPage.KEYS) }
}

@Composable
private fun CloudLanding(sftp: LibrarySftp, go: (CloudPage) -> Unit) {
    val state = sftp.remote.state
    val ready = !sftp.busy && !sftp.client.working
    val hasKeys = sftp.enrollment.device != null || sftp.vault.saved || sftp.vault.hasAdmin
    val reader = sftp.readers.saved || sftp.remote.readerRole != null
    sftp.remote.restoreError?.let {
        Text(it, color = MaterialTheme.colorScheme.error)
        return
    }
    when {
        sftp.invitedOwner.pending -> CloudRow("Finish Owner setup", "Verify the new key and connect",
            Icons.Default.Lock, ready) { sftp.linking = true }
        state == null && reader -> CloudRow("Finish joining", "Review this phone’s reader access",
            Icons.Default.PhoneAndroid, ready, onClick = sftp.readers::openReader)
        state == null && !hasKeys -> {
            var scanning by remember { mutableStateOf(false) }
            CloudSection("I have an invitation")
            CloudRow("Scan invitation", "Use the code on the other phone", Icons.Default.PhoneAndroid, ready) { scanning = true }
            if (scanning) CloudJoinScanner(onScan = { frame ->
                scanning = false
                sftp.linking = true
                if (OwnerKeyInvitation.recognizes(frame)) sftp.invitedOwner.scan(frame)
                else sftp.enrollment.scan(frame)
            }, onDismiss = { scanning = false })
            CloudSection("I manage the server")
            CloudRow("Set up with SSH", "Use an existing account or recover access", Icons.Default.Lock, ready) {
                sftp.requireSignIn()
            }
            CloudHint("Doxa does not provide a hosting account.")
        }
        state == null -> {
            if (sftp.enrollment.device != null)
                CloudRow("Finish linking", "Review this device’s reading key", Icons.Default.PhoneAndroid, ready) { sftp.linking = true }
            CloudRow("Set up with SSH", "Continue with this phone’s key", Icons.Default.Lock, ready) { sftp.setup = true }
            CloudRow("Keys on this phone", icon = Icons.Default.Lock) { go(CloudPage.KEYS) }
        }
        !sftp.connected -> {
            CloudHint("Downloaded books are available. Transfers are paused.")
            sftp.reconnectError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            when {
                state.needsUpgradeLink(sftp.enrollment.device != null) ->
                    CloudRow("Finish linking", "Verify the reading key to complete the Cloud Librarian upgrade",
                        Icons.Default.PhoneAndroid, ready) { sftp.linking = true }
                state.isOwnerFallback -> CloudRow("Personal SFTP", "Review the writing device before connecting",
                    Icons.Default.Folder, ready) { go(CloudPage.SHARING) }
                sftp.canResume() -> Button({ sftp.reconnect() }, Modifier.fillMaxWidth(), enabled = ready) { Text("Reconnect") }
                reader -> CloudRow("Reader access", "Finish linking this phone", Icons.Default.PhoneAndroid, ready,
                    onClick = sftp.readers::openReader)
                state.mode == Mode.RESTRICTED && sftp.enrollment.device != null ->
                    CloudRow("Finish linking", "Review the reading key", Icons.Default.PhoneAndroid, ready) { sftp.linking = true }
                state.mode == Mode.SFTP && !sftp.vault.verified -> CloudRow("Set up a device key",
                    "Verify this phone for everyday reading", Icons.Default.Lock, ready) { go(CloudPage.KEYS) }
                else -> CloudRow("Sign in with SSH", icon = Icons.Default.Lock, enabled = ready) { sftp.setup = true }
            }
            if (sftp.hasCloudServer || sftp.users.canListOwn || state.readerRole != null)
                CloudRow("Review connection", state.binding.host, Icons.Default.Cloud) { go(CloudPage.CONNECTION) }
        }
        state.mode == Mode.SFTP -> CloudHint("Use only one writing device at a time.")
    }
}
