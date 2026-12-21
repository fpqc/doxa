package io.github.fpqc.doxa

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.fpqc.doxa.shared.SharedLibraryEditor
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.data.RecentFileItem

internal fun RecentFileItem.readingStatus(marks: Map<String, Boolean>): ReadStatusFilter {
    val progress = progressPercentage ?: 0f
    return when {
        marks[bookId] ?: (progress >= 100f) -> ReadStatusFilter.COMPLETED
        progress > 0f -> ReadStatusFilter.IN_PROGRESS
        else -> ReadStatusFilter.UNREAD
    }
}

internal class LibraryMarks(context: Context) {
    private val prefs = context.getSharedPreferences("library_finished", Context.MODE_PRIVATE)
    var values by mutableStateOf(prefs.all.mapNotNull { (id, value) ->
        (value as? Boolean)?.let { id to it }
    }.toMap())
        private set

    fun mark(books: List<RecentFileItem>, finished: Boolean) {
        val updates = books.associate { it.bookId to finished }
        val edit = prefs.edit()
        updates.forEach { (id, value) -> edit.putBoolean(id, value) }
        edit.apply()
        values = values + updates
    }

    // Once a manually reopened book moves off its last page, it can finish naturally again.
    fun resumeReading(books: List<RecentFileItem>) {
        val resumed = books.filter { values[it.bookId] == false && (it.progressPercentage ?: 0f) < 100f }
        if (resumed.isEmpty()) return
        val edit = prefs.edit()
        resumed.forEach { edit.remove(it.bookId) }
        edit.apply()
        values = values - resumed.map { it.bookId }.toSet()
    }
}

internal data class LibraryShortcut(val title: String, val icon: ImageVector, val run: () -> Unit)

@Composable
internal fun LibrarySelectionSheet(
    selected: List<RecentFileItem>,
    shelves: List<Shelf>,
    marks: Map<String, Boolean>,
    onFinish: (List<RecentFileItem>, Boolean) -> Unit,
    onShelf: (String) -> Unit,
    onSelectAll: () -> Unit,
    onPin: () -> Unit,
    onAddToShelf: () -> Unit,
    onTag: () -> Unit,
    onInfo: (() -> Unit)?,
    onSave: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onExportAnnotations: (() -> Unit)?,
    inShelf: Boolean,
    onDelete: () -> Unit,
    onCreateShelf: (() -> Unit)? = null,
    onCopy: (() -> Unit)? = null,
    onTransferred: () -> Unit = {},
    onRemoveDownloads: ((List<RecentFileItem>) -> Unit)? = null,
) {
    var expanded by remember(selected.map { it.bookId }) { mutableStateOf(false) }
    BackHandler(enabled = expanded) { expanded = false }
    val (finished, unfinished) = selected.partition { it.readingStatus(marks) == ReadStatusFilter.COMPLETED }
    val mixed = finished.isNotEmpty() && unfinished.isNotEmpty()
    val notice = rememberCloudLibraryNotice()
    val demo = LocalCloudLibraryDemo.current?.takeIf { it.enabled }
    val reduceMotion = io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy().reduceMotion
    val sftp = LocalSftp.current
    val downloadedBookIds = LocalDownloadedIds.current
    fun transfer(book: RecentFileItem) = demo?.state(book.bookId, book.libraryTransfer(downloadedBookIds)) ?: book.libraryTransfer(downloadedBookIds)
    val actions = buildList {
        addAll(transferShortcuts(selected.map(::transfer).filter { demo != null || it != LibraryTransfer.DOWNLOADED || onRemoveDownloads != null }) { action ->
            val group = selected.filter { transfer(it) == action }
            when {
                demo != null -> group.forEach { demo.play(it.bookId, action, reduceMotion) }
                action == LibraryTransfer.DOWNLOADED && onRemoveDownloads != null -> onRemoveDownloads(group)
                sftp != null && action != LibraryTransfer.DOWNLOADED -> {
                    sftp.request(group)
                    if (sftp.busy) onTransferred()
                }
                else -> notice()
            }
        })
        add(LibraryShortcut("Add to shelf", Icons.Default.Folder, onAddToShelf))
        if (unfinished.isNotEmpty()) {
            val title = if (mixed) "Mark as finished (${unfinished.size})" else "Mark as finished"
            add(LibraryShortcut(title, Icons.Default.Check) { onFinish(unfinished, true) })
        }
        if (finished.isNotEmpty()) {
            val title = if (mixed) "Mark not finished (${finished.size})" else "Mark not finished"
            add(LibraryShortcut(title, Icons.Default.Close) { onFinish(finished, false) })
        }
        if (selected.size == 1 && onCopy != null) {
            add(LibraryShortcut("Copy properties to…", Icons.Default.ContentCopy, onCopy))
        }
        add(LibraryShortcut("Pin / unpin", Icons.Default.PushPin, onPin))
        add(LibraryShortcut("Tags", Icons.Default.Tag, onTag))
        add(LibraryShortcut("Select all", Icons.Default.SelectAll, onSelectAll))
        onInfo?.let { add(LibraryShortcut("Book info", Icons.Default.Info, it)) }
        onSave?.let { add(LibraryShortcut("Save a copy", Icons.Default.Save, it)) }
        onShare?.let { add(LibraryShortcut("Share", Icons.Default.Share, it)) }
        onExportAnnotations?.let { add(LibraryShortcut("Export annotations", Icons.Default.Share, it)) }
    }
    val context = LocalContext.current
    val history = remember { context.getSharedPreferences("library_shelf_shortcuts", Context.MODE_PRIVATE) }
    val recent = remember(shelves) {
        shelves.filter { it.type == ShelfType.MANUAL && SharedLibraryEditor.canMutateShelf(it.id) }
            .sortedByDescending { history.getLong(it.id, 0L) }.take(8)
    }
    val screen = LocalConfiguration.current.screenHeightDp.dp
    val peek = screen * .30f
    val scroll = rememberScrollState()
    Surface(
        Modifier.fillMaxWidth().testTag("LibrarySelectionSheet")
            .pointerInput(expanded) {
                val threshold = 24.dp.toPx()
                var distance = 0f
                detectVerticalDragGestures(onDragStart = { distance = 0f }) { change, dy ->
                    change.consume()
                    distance += dy
                    if (!expanded && distance < -threshold) expanded = true
                    if (expanded && distance > threshold) expanded = false
                }
            },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        // Keep the surface anchored to the bottom while its content grows. Limit long
        // sheets without reserving empty space below the last action on short ones.
        Column(
            Modifier.fillMaxWidth()
                .then(if (reduceMotion) Modifier else Modifier.animateContentSize(tween(250)))
                .heightIn(min = peek, max = if (expanded) screen * .76f else peek)
                .navigationBarsPadding()
        ) {
            val handle = if (expanded) "Collapse actions" else "Expand actions"
            Box(
                Modifier.fillMaxWidth().height(40.dp).clickable(onClickLabel = handle, role = Role.Button) {
                    expanded = !expanded
                }.semantics { contentDescription = handle }.testTag("SelectionHandle"),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(48.dp, 5.dp).background(MaterialTheme.colorScheme.onSurfaceVariant,
                    androidx.compose.foundation.shape.CircleShape))
            }
            key(expanded) {
                Column(Modifier.verticalScroll(scroll, enabled = expanded && scroll.maxValue > 0)) {
                    if (expanded) selected.singleOrNull()?.let { item ->
                        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            ThemedBookCover(item, Modifier.size(52.dp, 76.dp), null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(item.cardTitle(), style = MaterialTheme.typography.titleMedium, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                                item.author?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                Text("${item.progressPercentValue()}% · ${transfer(item).location}",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    LazyRow(
                        Modifier.fillMaxWidth().testTag("LibraryShortcuts"),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        items(actions, key = { it.title }) { shortcut ->
                            Column(
                                Modifier.width(116.dp).clickable(role = Role.Button, onClick = shortcut.run)
                                    .padding(horizontal = 6.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(shortcut.icon, null)
                                Text(shortcut.title, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Add to shelf", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onAddToShelf) { Text("View all") }
                    }
                    if (recent.isEmpty() && onCreateShelf != null) {
                        TextButton(onCreateShelf, Modifier.padding(horizontal = 12.dp)) {
                            Icon(Icons.Default.Add, null)
                            Spacer(Modifier.width(8.dp))
                            Text("New shelf")
                        }
                    }
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(recent, key = { it.id }) { shelf ->
                            Column(Modifier.width(90.dp).clickable {
                                history.edit().putLong(shelf.id, System.currentTimeMillis()).apply()
                                onShelf(shelf.id)
                            }) {
                                val top = shelf.topBook
                                if (top != null) ThemedBookCover(top, Modifier.size(90.dp, 124.dp), null)
                                else Box(Modifier.size(90.dp, 124.dp), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Folder, null)
                                }
                                Text(shelf.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (expanded) {
                        HorizontalDivider(Modifier.padding(16.dp))
                        TextButton(
                            onDelete, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Icon(Icons.Default.Delete, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (inShelf) "Remove from shelf" else "Permanently delete")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryDeletionWarning(
    books: List<RecentFileItem>,
    hasCloudCopies: Boolean,
    dismiss: () -> Unit,
    confirm: () -> Unit,
    cloudHost: String? = null,
) {
    val originals = books.filter { it.sourceFolderUri != null }
    val remote = books.filter { it.libraryTransfer() == LibraryTransfer.DOWNLOAD }
    // Do not run the legacy deletion callback for any part of a remote or mixed selection.
    val blocked = cloudHost == null && (hasCloudCopies || remote.isNotEmpty())
    val notice = rememberCloudLibraryNotice()
    val subject = books.singleOrNull()?.cardTitle() ?: "${books.size} books"
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Permanently delete $subject?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val copies = when {
                    cloudHost != null && remote.size == books.size -> "cloud copies on $cloudHost"
                    cloudHost != null -> "device copies and cloud copies on $cloudHost"
                    remote.size == books.size -> "remote copies"
                    blocked -> "local and remote copies"
                    else -> "local copies"
                }
                if (blocked) {
                    Text(stringResource(R.string.cloud_library_pending), color = MaterialTheme.colorScheme.primary)
                    Text("Deletion would affect the $copies and all bookmarks and annotations. No files will be deleted.")
                    for (item in remote.ifEmpty { books }) Text(item.cardTitle(), style = MaterialTheme.typography.bodySmall)
                    TextButton(notice) { Text("Retry") }
                } else {
                    Text("This will delete the $copies, along with all bookmarks and annotations. This cannot be undone.")
                }
                if (!blocked && originals.isNotEmpty()) {
                    Text("Original files in linked folders will also be deleted:", Modifier.padding(top = 12.dp))
                    originals.forEach { Text(it.displayName) }
                }
            }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
        confirmButton = {
            TextButton(if (blocked) notice else confirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text("Permanently delete")
            }
        },
    )
}
