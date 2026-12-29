package io.github.fpqc.doxa

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy
import kotlinx.coroutines.delay

// Visual contracts only. Availability never proves that two copies match.
internal enum class LibraryTransfer(private val actionId: Int, val icon: ImageVector, private val locationId: Int) {
    UPLOAD(R.string.cl_lib_upload_to_cloud, Icons.Default.Upload, R.string.cl_lib_local_only),
    DOWNLOAD(R.string.cl_lib_download, Icons.Default.Download, R.string.cl_lib_cloud_only),
    DOWNLOADED(R.string.cl_lib_remove_download, Icons.Default.RemoveCircleOutline, R.string.cl_lib_downloaded);

    val action get() = cloudText(actionId)
    val location get() = cloudText(locationId)
}

internal val LocalDownloadedIds = staticCompositionLocalOf<Set<String>> { emptySet() }

internal val LibraryTransfer.storageLabel: String get() = location

internal fun RecentFileItem.libraryTransfer(downloadedBookIds: Set<String> = emptySet()) = when {
    !isAvailable || isOpdsStream() -> LibraryTransfer.DOWNLOAD
    bookId in downloadedBookIds -> LibraryTransfer.DOWNLOADED
    else -> LibraryTransfer.UPLOAD
}

@Composable
internal fun rememberCloudLibraryNotice(): () -> Unit {
    var open by remember { mutableStateOf(false) }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            text = {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painterResource(R.drawable.doxa_tan_construction),
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1.5f),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.cloud_library_pending), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
                }
            },
            confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
    return { open = true }
}

@Composable
internal fun LibraryTransferControl(
    book: RecentFileItem,
    downloading: Boolean,
    modifier: Modifier = Modifier,
    transfer: LibraryTransfer = if (downloading) LibraryTransfer.DOWNLOAD else book.libraryTransfer(LocalDownloadedIds.current),
    onRequest: () -> Unit = rememberCloudLibraryNotice(),
    overlay: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val reduceMotion = rememberReaderMotionPolicy().reduceMotion
    val demo = LocalCloudLibraryDemo.current?.takeIf { it.enabled && !downloading }
    val shown = demo?.state(book.bookId, transfer) ?: transfer
    val ring = demo?.progress(book.bookId)
    val sftp = LocalSftp.current?.takeIf { demo == null && !downloading && !book.bookId.startsWith("preview-") }
    val client = sftp?.client
    if (client != null && sftp?.connected == true && book.coverImagePath == null) {
        LaunchedEffect(client, book.bookId, client.record(book.bookId)?.scope) { client.loadCover(book.bookId) }
    }
    val plate = if (overlay) Modifier.background(colors.surfaceContainer.copy(alpha = .94f), CircleShape) else Modifier
    val entry = sftp?.transfers?.rows?.get(book.bookId)
    val catalog = sftp?.catalog?.collectAsState()?.value
    // Cached membership is useful offline, but cannot attest to a live upload.
    val unconfirmed = demo == null && !downloading && !book.bookId.startsWith("preview-") &&
        sftp?.client?.liveCatalog != true && shown != LibraryTransfer.DOWNLOAD &&
        (entry == null || entry.step == TransferStep.COMPLETE)
    if (!unconfirmed && entry != null && (entry.step != TransferStep.COMPLETE || shown == LibraryTransfer.DOWNLOADED)) {
        TransferBadge(entry, modifier.then(plate)) { sftp?.transfers?.focus = book.bookId }
        return
    }
    val hidden = shown == LibraryTransfer.UPLOAD &&
        (client?.canManageLibrary == false || catalog?.separateImport(book) == true)
    if (hidden) {
        if (!overlay && catalog != null) Spacer(modifier.size(48.dp))
        return
    }
    val checking = unconfirmed && sftp != null && (sftp.client.refreshing || (sftp.busy && sftp.deviceLogin) ||
        (sftp.connected && sftp.client.working))
    val retained = rememberRetainedTransferIcon(book.bookId, catalog, shown, !unconfirmed, checking)
    if (unconfirmed && !retained) {
        if (!overlay && catalog != null) Spacer(modifier.size(48.dp))
        return
    }
    // A refresh may replace the SSH session. Paint the previous glyph, but never
    // carry over an action or announce a verified download until revalidation.
    if (retained || shown == LibraryTransfer.DOWNLOADED) {
        val animate = !retained && demo != null && transfer != shown && !reduceMotion
        val scale = remember(book.bookId, animate) { Animatable(if (animate) .55f else 1f) }
        if (animate) LaunchedEffect(scale) { scale.animateTo(1f, spring(dampingRatio = .62f)) }
        val description = when {
            retained -> null
            demo != null -> cloudText(R.string.cl_lib_demo_download, book.cardTitle())
            else -> shown.location
        }
        StaticTransferIcon(shown, modifier, plate, description, Modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        })
        return
    }
    var pulse by remember(book.bookId, transfer) { mutableStateOf(false) }
    if (pulse) LaunchedEffect(Unit) {
        delay(850)
        pulse = false
    }
    IconButton(
        onClick = {
            if (demo != null) demo.play(book.bookId, shown, reduceMotion)
            else if (sftp != null) sftp.request(listOf(book))
            else {
                pulse = true
                onRequest()
            }
        },
        modifier = modifier.size(48.dp).testTag("Transfer_${book.bookId}"),
    ) {
        Box(Modifier.size(34.dp).then(plate), contentAlignment = Alignment.Center) {
            if (ring != null) {
                CircularProgressIndicator(
                    progress = { ring.value },
                    modifier = Modifier.size(32.dp).testTag("DemoRing_" + book.bookId),
                    color = colors.primary, strokeWidth = 2.dp,
                )
            } else if (downloading || pulse) {
                if (reduceMotion) {
                    CircularProgressIndicator(progress = { 1f }, modifier = Modifier.size(32.dp), strokeWidth = 2.dp)
                } else {
                    CircularProgressIndicator(Modifier.size(32.dp), color = colors.primary, strokeWidth = 2.dp)
                }
            }
            val action = if (downloading) stringResource(R.string.status_downloading) else shown.action
            Icon(shown.icon, cloudText(R.string.cl_lib_label_and_value, action, book.cardTitle()), tint = transferArrowColor())
        }
    }
}

@Composable
private fun transferArrowColor() = if (MaterialTheme.colorScheme.surface.luminance() < .45f)
    Color(0xFFA8ABB2) else Color(0xFF60636A)

// Only retain an icon that was on screen for this book in this library. A cold
// start, failed login, changed destination or different row has nothing to retain.
@Composable
internal fun rememberRetainedTransferIcon(
    bookId: String, catalog: SftpCatalog?, shown: LibraryTransfer, confirmed: Boolean, checking: Boolean,
): Boolean {
    var visible by remember(bookId, catalog?.destination, catalog?.libraryId, shown) { mutableStateOf(false) }
    val retain = !confirmed && checking && visible
    SideEffect { visible = confirmed || retain }
    return retain
}

@Composable
internal fun StaticTransferIcon(
    shown: LibraryTransfer, modifier: Modifier, plate: Modifier, description: String?, icon: Modifier = Modifier,
) {
    val check = shown == LibraryTransfer.DOWNLOADED
    Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).then(plate), contentAlignment = Alignment.Center) {
            Icon(if (check) Icons.Default.DownloadDone else shown.icon, contentDescription = description, modifier = icon,
                tint = if (check) MaterialTheme.colorScheme.primary else transferArrowColor())
        }
    }
}

@Composable
internal fun LibraryGridBook(
    book: RecentFileItem,
    downloading: Boolean,
    selected: Boolean,
    card: @Composable () -> Unit,
) {
    Box {
        card()
        // Leave the top corner to the selection check and the bottom edge to progress badges.
        Box(Modifier.fillMaxWidth().aspectRatio(.74f)) {
            LibraryTransferControl(
                book, downloading,
                Modifier.align(if (selected) Alignment.CenterEnd else Alignment.TopEnd)
                    .padding(1.dp),
                overlay = true,
            )
        }
    }
}

internal fun transferShortcuts(
    transfers: List<LibraryTransfer>,
    request: (LibraryTransfer) -> Unit,
): List<LibraryShortcut> {
    val counts = transfers.groupingBy { it }.eachCount()
    return counts.map { (transfer, count) ->
        val label = when {
            transfer == LibraryTransfer.DOWNLOADED && count > 1 -> cloudText(R.string.cl_lib_remove_downloads)
            else -> transfer.action
        }
        LibraryShortcut(if (counts.size > 1) cloudText(R.string.cl_lib_label_and_value_2cd91, label, count) else label, transfer.icon) { request(transfer) }
    }
}

@Composable
internal fun StoragePreview() {
    val notice = rememberCloudLibraryNotice()
    Column(Modifier.padding(horizontal = 20.dp)) {
        for (label in listOf(cloudText(R.string.cl_lib_all), cloudText(R.string.cl_lib_local_only), cloudText(R.string.cl_lib_cloud_only), cloudText(R.string.cl_lib_downloaded))) {
            FilterChip(label == cloudText(R.string.cl_lib_all), notice, { Text(label) })
        }
        Text(stringResource(R.string.cloud_library_pending), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun CloudLibrarySettings() {
    val notice = rememberCloudLibraryNotice()
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.cloud_library_pending), color = MaterialTheme.colorScheme.primary)
        val demo = LocalCloudLibraryDemo.current
        CloudProviderOptions(notice)
        Text(cloudText(R.string.cl_lib_storage_policy), style = MaterialTheme.typography.titleMedium)
        for (mode in listOf(cloudText(R.string.cl_lib_on_demand), cloudText(R.string.cl_lib_keep_offline), cloudText(R.string.cl_lib_mirror))) {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = notice).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(mode == cloudText(R.string.cl_lib_on_demand), null)
                Spacer(Modifier.width(12.dp))
                Text(mode)
            }
        }
        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Switch, onClick = notice).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(cloudText(R.string.cl_lib_automatically_upload_new_books), style = MaterialTheme.typography.titleSmall)
                Text(cloudText(R.string.cl_lib_upload_local_files_to_the_selected_remote_folder),
                    style = MaterialTheme.typography.bodySmall)
            }
            Switch(false, null)
        }
        HorizontalDivider()
        Text(cloudText(R.string.cl_lib_file_controls_preview), style = MaterialTheme.typography.titleMedium)
        for (state in LibraryTransfer.entries) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (state == LibraryTransfer.DOWNLOADED) state.location else state.action, Modifier.weight(1f))
                LibraryTransferControl(
                    RecentFileItem("preview-$state", null, FileType.EPUB, cloudText(R.string.cl_lib_preview), 0L),
                    downloading = false, transfer = state,
                )
            }
        }
        TextButton({
            if (demo?.enabled == true) demo.play("preview-DOWNLOADED", LibraryTransfer.DOWNLOADED, false) else notice()
        }) { Text(cloudText(R.string.cl_lib_remove_download)) }
        HorizontalDivider()
        Text(cloudText(R.string.cl_lib_recovery_controls_preview), style = MaterialTheme.typography.titleMedium)
        Text(cloudText(R.string.cl_lib_missing_file_or_lost_access), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            for (action in listOf(cloudText(R.string.cl_lib_locate), cloudText(R.string.cl_lib_retry), cloudText(R.string.cl_lib_reconnect))) {
                TextButton(notice) { Text(action) }
            }
        }
        OutlinedButton(notice, Modifier.fillMaxWidth()) { Text(cloudText(R.string.cl_lib_review_conflict)) }
        OutlinedButton(notice, Modifier.fillMaxWidth()) { Text(cloudText(R.string.cl_lib_retry_blocked_deletion)) }
    }
}
