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
import io.github.fpqc.doxa.cloudlibrary.SshRoutes
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyInvitation

internal fun LibrarySftp.openCloudLibrary() {
    accessPanel = true
}

@Composable
internal fun CloudWindow(title: String, back: () -> Unit, fullOwnerLink: Boolean = false,
    refresh: (() -> Unit)? = null, refreshEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = back, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = if (fullOwnerLink) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit,
    )) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 620.dp).fillMaxSize()) {
                    Row(Modifier.heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(back) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                        }
                        Text(title, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge)
                        if (refresh != null) IconButton(refresh, enabled = refreshEnabled) {
                            Icon(Icons.Default.Refresh, stringResource(R.string.cl_enroll_refresh))
                        }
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
    val name = state?.binding?.root?.substringAfterLast('/') ?: cloudText(R.string.cl_lib_connect_a_library)
    val role = when {
        state?.readerRole != null -> ReaderRole.from(state.readerRole!!).title
        state?.mode == Mode.SFTP -> cloudText(R.string.cl_lib_personal_sftp)
        sftp.users.canManage -> cloudText(R.string.cl_lib_owner)
        else -> cloudText(R.string.cl_lib_library_access_only)
    }
    val detail = when {
        state == null -> cloudText(R.string.cl_lib_keep_your_books_on_a_server_you_control)
        !sftp.connected -> cloudText(R.string.cl_lib_offline, state.binding.host)
        else -> cloudText(R.string.cl_lib_connected, role)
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
    val activity = androidx.activity.compose.LocalActivity.current
    val reload: (() -> Unit)? = when {
        roster -> if (activity != null && (users.page == CloudPeoplePage.List ||
            users.page == CloudPeoplePage.Invitations || users.page is CloudPeoplePage.Profile ||
            users.page is CloudPeoplePage.Device)) ({ users.refresh(activity) }) else null
        sftp.connected && (root || page == CloudPage.STATUS) -> ({ sftp.client.pullInventory() })
        else -> null
    }
    CloudWindow(title, ::back, refresh = reload,
        refreshEnabled = !sftp.busy && !users.busy && !sftp.client.working && !sftp.client.refreshing) {
        val refresh = page == CloudPage.ACTIVITY && !roster && sftp.connected
        val pinHeader = root && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 500
        if (pinHeader) CloudHeader(sftp)
        if (root && permissions.tabs.size > 1) {
            PrimaryTabRow(selectedTabIndex = permissions.tabs.indexOf(page)) {
                for (tab in permissions.tabs) Tab(page == tab, { go(tab) },
                    text = { Text(if (tab == CloudPage.PEOPLE && !users.canManage) cloudText(R.string.cl_lib_my_profile) else tab.title) })
            }
        }
        key(page, if (roster) users.pageKey else null) {
            CloudPageBody(
                busy = sftp.busy,
                refreshEnabled = refresh,
                refreshing = sftp.client.refreshing,
                onRefresh = { if (refresh && !sftp.busy) sftp.client.pullInventory() },
            ) {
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
        if (roster && users.admin && users.page == CloudPeoplePage.List && users.roster != null) {
            Button({ users.addReader() }, Modifier.fillMaxWidth().padding(16.dp),
                enabled = !users.busy && users.roster?.pending == null) {
                Text(stringResource(R.string.cl_enroll_invite_person))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColumnScope.CloudPageBody(
    busy: Boolean,
    refreshEnabled: Boolean,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = refreshEnabled && refreshing,
        onRefresh = onRefresh,
        enabled = refreshEnabled && !busy,
        modifier = Modifier.weight(1f).fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), content = content)
        // Reconnecting must not move the page under the user's finger.
        if (busy) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth())
    }
}

@Composable
private fun PhoneLinks(sftp: LibrarySftp, go: (CloudPage) -> Unit) {
    CloudSection(cloudText(R.string.cl_lib_this_phone))
    val address = remember(sftp, sftp.remote.state, sftp.routeRevision) {
        sftp.remote.state?.binding?.run { SshRoutes.lookup(host, port, account, fingerprint).address.host }
    }
    CloudRow(cloudText(R.string.cl_lib_connection), address, Icons.Default.Cloud) { go(CloudPage.CONNECTION) }
    CloudRow(cloudText(R.string.cl_lib_keys_on_this_phone), icon = Icons.Default.Lock) { go(CloudPage.KEYS) }
}

@Composable
private fun CloudLanding(sftp: LibrarySftp, go: (CloudPage) -> Unit) {
    val state = sftp.remote.state
    val ready = !sftp.busy && !sftp.client.working
    val activity = androidx.activity.compose.LocalActivity.current
    val hasKeys = sftp.enrollment.device != null || sftp.vault.saved || sftp.vault.hasAdmin
    val reader = sftp.readers.saved || sftp.remote.readerRole != null
    sftp.servers?.let { servers ->
        if (servers.ids.size > 1 || hasKeys || state != null) {
            var choosing by remember(sftp) { mutableStateOf(false) }
            var name by remember(sftp) { mutableStateOf("") }
            CloudRow(servers.name(servers.selected), safeStringResource(R.string.cl_switch_server), Icons.Default.Cloud,
                ready && !sftp.connected && state?.isOwnerFallback != true) { choosing = !choosing }
            if (choosing && ready && !sftp.connected) {
                for (id in servers.ids - servers.selected) {
                    CloudRow(servers.name(id), icon = Icons.Default.Cloud) { servers.select(id) }
                }
                OutlinedTextField(name, { name = it.take(80) }, singleLine = true,
                    label = { Text(safeStringResource(R.string.cl_server_name)) })
                TextButton({ servers.select(null, name.trim()) }, enabled = name.isNotBlank()) {
                    Text(safeStringResource(R.string.cl_add_server))
                }
            }
        }
    }
    sftp.remote.restoreError?.let {
        Text(it, color = MaterialTheme.colorScheme.error)
        return
    }
    when {
        sftp.invitedOwner.pending -> CloudRow(cloudText(R.string.cl_lib_finish_setup), cloudText(R.string.cl_lib_verify_the_new_key_and_connect),
            Icons.Default.Lock, ready) { sftp.linking = true }
        state == null && reader -> CloudRow(cloudText(R.string.cl_lib_finish_setup), cloudText(R.string.cl_lib_review_this_phone_s_library_access),
            Icons.Default.PhoneAndroid, ready, onClick = sftp.readers::openReader)
        state == null && !hasKeys -> {
            var scanning by remember { mutableStateOf(false) }
            CloudSection(cloudText(R.string.cl_lib_i_have_an_invitation))
            CloudRow(cloudText(R.string.cl_lib_scan_invitation), cloudText(R.string.cl_lib_use_the_code_on_the_other_phone), Icons.Default.PhoneAndroid, ready) { scanning = true }
            if (scanning) CloudJoinScanner(onScan = { frame ->
                scanning = false
                sftp.linking = true
                if (OwnerKeyInvitation.recognizes(frame)) sftp.invitedOwner.scan(frame)
                else sftp.enrollment.scan(frame)
            }, onDismiss = { scanning = false })
            CloudSection(cloudText(R.string.cl_lib_i_manage_the_server))
            CloudRow(cloudText(R.string.cl_lib_set_up_with_ssh), cloudText(R.string.cl_lib_use_an_existing_account_or_recover_access), Icons.Default.Lock, ready) {
                sftp.requireSignIn()
            }
            CloudHint(cloudText(R.string.cl_lib_doxa_does_not_provide_a_hosting_account))
        }
        state == null -> {
            if (sftp.enrollment.device != null)
                CloudRow(cloudText(R.string.cl_lib_finish_setup), cloudText(R.string.cl_lib_review_this_phone_s_reading_key), Icons.Default.PhoneAndroid, ready) { sftp.linking = true }
            CloudRow(cloudText(R.string.cl_lib_set_up_with_ssh), cloudText(R.string.cl_lib_continue_with_this_phone_s_key), Icons.Default.Lock, ready) { sftp.setup = true }
            CloudRow(cloudText(R.string.cl_lib_keys_on_this_phone), icon = Icons.Default.Lock) { go(CloudPage.KEYS) }
        }
        !sftp.connected -> {
            CloudHint(cloudText(R.string.cl_lib_downloaded_books_are_available_transfers_are_paused))
            sftp.reconnectError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            when {
                state.needsUpgradeLink(sftp.enrollment.device != null) ->
                    CloudRow(cloudText(R.string.cl_lib_finish_setup), cloudText(R.string.cl_lib_verify_the_reading_key_to_complete_the_cloud),
                        Icons.Default.PhoneAndroid, ready) { sftp.linking = true }
                state.isOwnerFallback -> CloudRow(cloudText(R.string.cl_lib_personal_sftp), cloudText(R.string.cl_lib_review_the_writing_device_before_connecting),
                    Icons.Default.Folder, ready) { go(CloudPage.SHARING) }
                sftp.canResume() -> Button({ sftp.reconnect(activity = activity) }, Modifier.fillMaxWidth(), enabled = ready) { Text(cloudText(R.string.cl_lib_reconnect)) }
                reader -> CloudRow(cloudText(R.string.cl_lib_my_profile), cloudText(R.string.cl_lib_finish_setup_on_this_phone), Icons.Default.PhoneAndroid, ready,
                    onClick = sftp.readers::openReader)
                state.mode == Mode.RESTRICTED && sftp.enrollment.device != null ->
                    CloudRow(cloudText(R.string.cl_lib_finish_setup), cloudText(R.string.cl_lib_review_the_reading_key), Icons.Default.PhoneAndroid, ready) { sftp.linking = true }
                state.mode == Mode.SFTP && !sftp.vault.verified -> CloudRow(cloudText(R.string.cl_lib_set_up_an_sftp_key),
                    cloudText(R.string.cl_lib_verify_this_phone_for_everyday_reading), Icons.Default.Lock, ready) { go(CloudPage.KEYS) }
                else -> CloudRow(cloudText(R.string.cl_lib_set_up_with_ssh), icon = Icons.Default.Lock, enabled = ready) { sftp.setup = true }
            }
            if (sftp.hasCloudServer || sftp.users.canListOwn || state.readerRole != null)
                CloudRow(cloudText(R.string.cl_lib_review_connection), state.binding.host, Icons.Default.Cloud) { go(CloudPage.CONNECTION) }
        }
        state.mode == Mode.SFTP -> CloudHint(cloudText(R.string.cl_lib_use_only_one_writing_device_at_a_time))
    }
}
