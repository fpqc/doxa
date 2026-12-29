package io.github.fpqc.doxa

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import android.view.ViewConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.graphics.vector.ImageVector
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

// Pixel capture of a partial pull: 22 px to go on release, 9 px at 100 ms,
// 3 px at 190 ms. Ease out immediately so release never pauses or overshoots.
private val drawerRelease = Easing { time ->
    val left = 1f - time
    1f - left * left * left * left * left
}

private class SelectionDrawerMotion {
    var travel = 0f
    var fraction by mutableFloatStateOf(0f)
        private set
    val open by derivedStateOf { fraction == 1f }
    var animation: Job? = null

    fun stop() = animation?.cancel()

    fun drag(delta: Float) {
        if (travel > 0f) fraction = (fraction - delta / travel).coerceIn(0f, 1f)
    }

    suspend fun settle(open: Boolean, reduceMotion: Boolean) {
        val target = if (open) 1f else 0f
        if (reduceMotion || fraction == target) fraction = target
        else animate(fraction, target, animationSpec = tween(600, easing = drawerRelease)) { value, _ ->
            fraction = if (kotlin.math.abs(target - value) * travel < .5f) target else value
        }
    }
}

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
    val (finished, unfinished) = selected.partition { it.readingStatus(marks) == ReadStatusFilter.COMPLETED }
    val mixed = finished.isNotEmpty() && unfinished.isNotEmpty()
    val notice = rememberCloudLibraryNotice()
    val demo = LocalCloudLibraryDemo.current?.takeIf { it.enabled }
    val reduceMotion = io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy().reduceMotion
    val sftp = LocalSftp.current
    val primary = sftp?.client
    val restricted = demo == null && primary?.canManageLibrary == false
    val readOnly = restricted && selected.all { primary?.record(it.bookId) != null }
    val mixedAccess = restricted && !readOnly && selected.any { primary?.record(it.bookId) != null }
    val personalOnly = primary?.manager?.provider?.state?.let {
        it.profileKey != null && it.mode == io.github.fpqc.doxa.cloudlibrary.v3.Mode.SFTP
    } == true && selected.any { primary?.record(it.bookId) != null }
    val downloadedBookIds = LocalDownloadedIds.current
    fun transfer(book: RecentFileItem) = demo?.state(book.bookId, book.libraryTransfer(downloadedBookIds)) ?: book.libraryTransfer(downloadedBookIds)
    var showMore by remember(selected.map { it.bookId }) { mutableStateOf(false) }
    val catalog = sftp?.catalog?.collectAsState()?.value
    val eligible = selected.filterNot {
        demo == null && transfer(it) == LibraryTransfer.UPLOAD && catalog?.separateImport(it) == true
    }
    val actions = buildList {
        val offline = demo == null && primary?.liveCatalog != true
        if (offline && primary?.library != null) {
            add(LibraryShortcut("Reconnect", Icons.Default.Cloud) { sftp?.requireSignIn() })
        } else if (!offline) addAll(transferShortcuts(eligible.map(::transfer).filter {
            (it != LibraryTransfer.UPLOAD || !restricted) &&
                (demo != null || it != LibraryTransfer.DOWNLOADED || onRemoveDownloads != null)
        }) { action ->
            val group = eligible.filter { transfer(it) == action }
            when {
                demo != null -> group.forEach { demo.play(it.bookId, action, reduceMotion) }
                action == LibraryTransfer.DOWNLOADED && onRemoveDownloads != null -> onRemoveDownloads(group)
                sftp != null && action != LibraryTransfer.DOWNLOADED -> {
                    sftp.request(group)
                    onTransferred()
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
        add(LibraryShortcut("More", Icons.Default.MoreVert) { showMore = true })
    }
    if (showMore) {
        val secondary = buildList {
            add(LibraryShortcut("Pin / unpin", Icons.Default.PushPin, onPin))
            add(LibraryShortcut("Tags", Icons.Default.Tag, onTag))
            add(LibraryShortcut("Select all", Icons.Default.SelectAll, onSelectAll))
            onInfo?.let { add(LibraryShortcut("Book info", Icons.Default.Info, it)) }
            onSave?.let { add(LibraryShortcut("Export original", Icons.Default.Save, it)) }
            if (primary != null && primary.liveCatalog && selected.size == 1) {
                val row = selected.single()
                if (primary.record(row.bookId) != null) {
                    if (primary.canSyncReading)
                        add(LibraryShortcut("Refresh reading data", Icons.Default.Check) { primary.refreshBook(row) })
                    if (row.isAvailable && primary.canManageLibrary &&
                        (EmbeddedEbookMetadataExtractor.canExtractEmbeddedCover(row.type) || row.type == FileType.PDF))
                        add(LibraryShortcut("Re-extract metadata", Icons.Default.Info) { primary.extractionPrompt=row })
                    add(LibraryShortcut("Hide", Icons.Default.Close) { primary.hide(row.bookId, true); onTransferred() })
                    if (row.isAvailable && row.bookId !in downloadedBookIds && !readOnly)
                        add(LibraryShortcut("Verify upload", Icons.Default.Check) { primary.verifyPrompt = row })
                    primary.reading.conflicts.filter { it.id == row.bookId }.forEach { conflict ->
                        add(LibraryShortcut("Note conflict", Icons.Default.Info) { primary.reading.reviewing = conflict })
                    }
                }
            }
            onShare?.let { add(LibraryShortcut("Share", Icons.Default.Share, it)) }
            onExportAnnotations?.let { add(LibraryShortcut("Export annotations", Icons.Default.Share, it)) }
        }
        AlertDialog(
            onDismissRequest = { showMore = false },
            title = { Text("More actions") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (action in secondary) {
                        Row(
                            Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                showMore = false
                                action.run()
                            }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Icon(action.icon, null)
                            Text(action.title, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ showMore = false }) { Text("Done") } },
        )
    }
    val context = LocalContext.current
    val history = remember { context.getSharedPreferences("library_shelf_shortcuts", Context.MODE_PRIVATE) }
    val recent = remember(shelves) {
        shelves.filter { it.type == ShelfType.MANUAL && SharedLibraryEditor.canMutateShelf(it.id) }
            .sortedByDescending { history.getLong(it.id, 0L) }.take(8)
    }
    val screen = LocalConfiguration.current.screenHeightDp.dp
    val peek = screen * .30f
    val motion = remember(selected.map { it.bookId }) { SelectionDrawerMotion() }
    val scope = rememberCoroutineScope()
    DisposableEffect(motion) { onDispose { motion.stop() } }
    val expanded = motion.open
    val scroll = key(motion) { rememberScrollState() }
    val fling = ViewConfiguration.get(context).scaledMinimumFlingVelocity.toFloat()
    fun settle(open: Boolean) {
        motion.stop()
        motion.animation = scope.launch {
            if (!open) scroll.scrollTo(0)
            motion.settle(open, reduceMotion)
        }
    }
    BackHandler(enabled = expanded) { settle(false) }
    Surface(
        Modifier.fillMaxWidth().testTag("LibrarySelectionSheet")
            .draggable(
                rememberDraggableState { motion.drag(it) }, Orientation.Vertical,
                onDragStarted = { motion.stop() },
                onDragStopped = { velocity ->
                    settle(when {
                        velocity < -fling -> true
                        velocity > fling -> false
                        else -> motion.fraction >= .5f
                    })
                },
            ),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        // Measure the same content at both stops. Reveal it from the bottom
        // without rebuilding the shortcut row or losing its horizontal position.
        Column(
            Modifier.fillMaxWidth().clipToBounds()
                .layout { measurable, constraints ->
                    val start = peek.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
                    val limit = (screen * .76f).roundToPx().coerceIn(start, constraints.maxHeight)
                    val content = measurable.measure(constraints.copy(minHeight = start, maxHeight = limit))
                    motion.travel = (content.height - start).toFloat()
                    layout(content.width, start + (motion.travel * motion.fraction).roundToInt()) {
                        content.place(0, 0)
                    }
                }
                .navigationBarsPadding()
        ) {
            val handle = if (expanded) "Collapse actions" else "Expand actions"
            Box(
                Modifier.fillMaxWidth().height(40.dp).semantics {
                    contentDescription = handle
                    if (expanded) collapse { settle(false); true }
                    else expand { settle(true); true }
                }.testTag("SelectionHandle"),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(48.dp, 5.dp).background(MaterialTheme.colorScheme.onSurfaceVariant,
                    androidx.compose.foundation.shape.CircleShape))
            }
            Column(Modifier.verticalScroll(scroll, enabled = expanded && scroll.maxValue > 0)) {
                Column(Modifier.heightIn(min = (peek - 40.dp).coerceAtLeast(0.dp))) {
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
                }
                if (!inShelf && mixedAccess) {
                    if (expanded) Text("Select only cloud books to remove downloads and hide them, or only local books to delete them.",
                        modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                } else if (!inShelf && personalOnly && demo == null) {
                    if (expanded) Text("Permanent cloud deletion requires Cloud Librarian. You can remove downloads or hide books.",
                        modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                } else Column(if (expanded) Modifier else Modifier.clearAndSetSemantics { }) {
                    HorizontalDivider(Modifier.padding(16.dp))
                    TextButton(
                        if (readOnly && !inShelf) ({ primary?.hidePrompt = selected }) else onDelete, enabled = expanded, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Default.Delete, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (inShelf) "Remove from shelf" else if (readOnly) "Delete on this device and hide" else "Permanently delete")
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
    var acknowledged by remember(books) { mutableStateOf(false) }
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
                if (!blocked && cloudHost == null) {
                    Row {
                        Checkbox(acknowledged, { acknowledged = it })
                        Text("I understand this cannot be undone")
                    }
                }
                if (!blocked && originals.isNotEmpty()) {
                    Text("Original files in linked folders will also be deleted:", Modifier.padding(top = 12.dp))
                    originals.forEach { Text(it.displayName) }
                }
            }
        },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
        confirmButton = {
            TextButton(if (blocked) notice else confirm, enabled = blocked || cloudHost != null || acknowledged, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text("Permanently delete")
            }
        },
    )
}

@Composable
internal fun CloseDownloadsDialog(
    downloads: List<RecentFileItem>,
    openIds: Set<String>,
    dismiss: () -> Unit,
    close: (String) -> Unit,
    remove: (List<RecentFileItem>) -> Unit,
) {
    val open = downloads.filter { it.bookId in openIds }.distinctBy { it.bookId }
    val subject = when (open.size) {
        0 -> "The selected books are now closed."
        1 -> "“${open.single().cardTitle()}” is open. Doxa will close it before removing the download."
        else -> "Doxa will close ${open.size} open books before removing the selected downloads."
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (downloads.size == 1) "Remove download?" else "Remove ${downloads.size} downloads?") },
        text = { Text("$subject Cloud Library will keep your reading progress, annotations, and a copy of each book.") },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
        confirmButton = {
            TextButton({
                dismiss()
                open.forEach { close(it.bookId) }
                remove(downloads)
            }) { Text(if (open.isEmpty()) "Remove" else "Close and remove") }
        },
    )
}
