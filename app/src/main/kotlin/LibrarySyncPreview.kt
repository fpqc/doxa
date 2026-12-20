package io.github.fpqc.doxa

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
internal enum class LibraryTransfer(val action: String, val icon: ImageVector, val location: String) {
    UPLOAD("Sync to remote", Icons.Default.ArrowUpward, "On this device"),
    DOWNLOAD("Download to this device", Icons.Default.ArrowDownward, "Online"),
    SYNCED("Remove download", Icons.Default.RemoveCircleOutline, "File synced and available offline"),
}

internal fun RecentFileItem.libraryTransfer() =
    if (isAvailable && !isOpdsStream()) LibraryTransfer.UPLOAD else LibraryTransfer.DOWNLOAD

@Composable
internal fun rememberSyncNotice(): () -> Unit {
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
                    Text(stringResource(R.string.library_sync_pending), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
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
    transfer: LibraryTransfer = if (downloading) LibraryTransfer.DOWNLOAD else book.libraryTransfer(),
    onRequest: () -> Unit = rememberSyncNotice(),
    overlay: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    if (transfer == LibraryTransfer.SYNCED) {
        Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Check, transfer.location, tint = colors.primary)
        }
        return
    }
    val reduceMotion = rememberReaderMotionPolicy().reduceMotion
    var pulse by remember(book.bookId, transfer) { mutableStateOf(false) }
    if (pulse) LaunchedEffect(Unit) {
        delay(850)
        pulse = false
    }
    IconButton(
        onClick = {
            pulse = true
            onRequest()
        },
        modifier = modifier.size(48.dp).testTag("Transfer_${book.bookId}"),
    ) {
        val plate = if (overlay) Modifier.background(colors.surfaceContainer.copy(alpha = .94f), CircleShape) else Modifier
        Box(Modifier.size(34.dp).then(plate), contentAlignment = Alignment.Center) {
            // Give tap feedback without inventing a percentage or transitioning to a success state.
            if (downloading || pulse) {
                if (reduceMotion) {
                    CircularProgressIndicator(progress = { 1f }, modifier = Modifier.size(32.dp), strokeWidth = 2.dp)
                } else {
                    CircularProgressIndicator(Modifier.size(32.dp), color = colors.primary, strokeWidth = 2.dp)
                }
            }
            val action = if (downloading) stringResource(R.string.status_downloading) else transfer.action
            Icon(transfer.icon, "$action, ${book.cardTitle()}", tint = if (colors.surface.luminance() < .45f) Color(0xFFA8ABB2) else Color(0xFF60636A))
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
    request: () -> Unit,
): List<LibraryShortcut> {
    val counts = transfers.groupingBy { it }.eachCount()
    return counts.map { (transfer, count) ->
        val label = when {
            transfer == LibraryTransfer.SYNCED && count > 1 -> "Remove downloads"
            transfer == LibraryTransfer.DOWNLOAD -> "Download"
            else -> transfer.action
        }
        LibraryShortcut(if (counts.size > 1) "$label ($count)" else label, transfer.icon, request)
    }
}

@Composable
internal fun StoragePreview() {
    val notice = rememberSyncNotice()
    Column(Modifier.padding(horizontal = 20.dp)) {
        for (label in listOf("All", "Local", "Online", "Online-downloaded")) {
            FilterChip(label == "All", notice, { Text(label) })
        }
        Text(stringResource(R.string.library_sync_pending), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun LibrarySyncSettings() {
    val notice = rememberSyncNotice()
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.library_sync_pending), color = MaterialTheme.colorScheme.primary)
        OutlinedButton(notice, Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Cloud, null)
            Spacer(Modifier.width(8.dp))
            Text("Connect remote library")
        }
        Text("Storage policy", style = MaterialTheme.typography.titleMedium)
        for (mode in listOf("On demand", "Keep offline", "Mirror")) {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = notice).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(mode == "On demand", null)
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
                Text("Always sync new local books", style = MaterialTheme.typography.titleSmall)
                Text("Upload local files to the selected remote folder when you add them to your library.",
                    style = MaterialTheme.typography.bodySmall)
            }
            Switch(false, null)
        }
        HorizontalDivider()
        Text("File controls preview", style = MaterialTheme.typography.titleMedium)
        for (state in LibraryTransfer.entries) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (state == LibraryTransfer.SYNCED) state.location else state.action, Modifier.weight(1f))
                LibraryTransferControl(
                    RecentFileItem("preview-$state", null, FileType.EPUB, "Preview", 0L),
                    downloading = false, transfer = state,
                )
            }
        }
        TextButton(notice) { Text("Remove download") }
        HorizontalDivider()
        Text("Recovery controls preview", style = MaterialTheme.typography.titleMedium)
        Text("Missing file or lost access", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            for (action in listOf("Locate", "Retry", "Reconnect")) {
                TextButton(notice) { Text(action) }
            }
        }
        OutlinedButton(notice, Modifier.fillMaxWidth()) { Text("Review conflict") }
        OutlinedButton(notice, Modifier.fillMaxWidth()) { Text("Retry blocked deletion") }
    }
}
