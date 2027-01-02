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
            add(LibraryShortcut(cloudText(R.string.cl_lib_reconnect), Icons.Default.Cloud) { sftp?.requireSignIn() })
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
        add(LibraryShortcut(cloudText(R.string.cl_lib_add_to_shelf), Icons.Default.Folder, onAddToShelf))
        if (unfinished.isNotEmpty()) {
            val title = if (mixed) cloudText(R.string.cl_lib_mark_as_finished, unfinished.size) else cloudText(R.string.cl_lib_mark_as_finished_a2305)
            add(LibraryShortcut(title, Icons.Default.Check) { onFinish(unfinished, true) })
        }
        if (finished.isNotEmpty()) {
            val title = if (mixed) cloudText(R.string.cl_lib_mark_not_finished, finished.size) else cloudText(R.string.cl_lib_mark_not_finished_99041)
            add(LibraryShortcut(title, Icons.Default.Close) { onFinish(finished, false) })
        }
        if (selected.size == 1 && onCopy != null) {
            add(LibraryShortcut(cloudText(R.string.cl_lib_copy_properties_to), Icons.Default.ContentCopy, onCopy))
        }
        add(LibraryShortcut(cloudText(R.string.cl_lib_more), Icons.Default.MoreVert) { showMore = true })
    }
    if (showMore) {
        MoreSelectionActions(selected, onSelectAll, onPin, onTag, onInfo, onSave,
            onShare, onExportAnnotations, onTransferred, readOnly) { showMore = false }
    }
    SelectionDrawer(selected, shelves, onShelf, onAddToShelf, onCreateShelf, actions, reduceMotion) { expanded ->
        SelectionDeletion(selected, inShelf, onDelete, expanded, readOnly, mixedAccess, personalOnly)
    }
}

@Composable
private fun MoreSelectionActions(
    selected: List<RecentFileItem>,
    onSelectAll: () -> Unit,
    onPin: () -> Unit,
    onTag: () -> Unit,
    onInfo: (() -> Unit)?,
    onSave: (() -> Unit)?,
    onShare: (() -> Unit)?,
    onExportAnnotations: (() -> Unit)?,
    onTransferred: () -> Unit,
    readOnly: Boolean,
    dismiss: () -> Unit,
) {
    val primary = LocalSftp.current?.client
    val downloadedBookIds = LocalDownloadedIds.current
    val secondary = buildList {
        add(LibraryShortcut(cloudText(R.string.cl_lib_pin_unpin), Icons.Default.PushPin, onPin))
        add(LibraryShortcut(cloudText(R.string.cl_lib_tags), Icons.Default.Tag, onTag))
        add(LibraryShortcut(cloudText(R.string.cl_lib_select_all), Icons.Default.SelectAll, onSelectAll))
        onInfo?.let { add(LibraryShortcut(cloudText(R.string.cl_lib_book_info), Icons.Default.Info, it)) }
        onSave?.let { add(LibraryShortcut(cloudText(R.string.cl_lib_export_original), Icons.Default.Save, it)) }
        if (primary != null && primary.liveCatalog && selected.size == 1) {
            val row = selected.single()
            if (primary.record(row.bookId) != null) {
                if (primary.canSyncReading)
                    add(LibraryShortcut(cloudText(R.string.cl_lib_refresh_reading_data), Icons.Default.Check) { primary.refreshBook(row) })
                if (row.isAvailable && primary.canManageLibrary &&
                    (EmbeddedEbookMetadataExtractor.canExtractEmbeddedCover(row.type) || row.type == FileType.PDF))
                    add(LibraryShortcut(cloudText(R.string.cl_lib_re_extract_metadata_16486), Icons.Default.Info) { primary.extractionPrompt=row })
                add(LibraryShortcut(cloudText(R.string.cl_lib_hide), Icons.Default.Close) { primary.hide(row.bookId, true); onTransferred() })
                if (row.isAvailable && row.bookId !in downloadedBookIds && !readOnly)
                    add(LibraryShortcut(cloudText(R.string.cl_lib_verify_upload_801ce), Icons.Default.Check) { primary.verifyPrompt = row })
                primary.reading.conflicts.filter { it.id == row.bookId }.forEach { conflict ->
                    add(LibraryShortcut(cloudText(R.string.cl_lib_note_conflict), Icons.Default.Info) { primary.reading.reviewing = conflict })
                }
            }
        }
        onShare?.let { add(LibraryShortcut(cloudText(R.string.cl_lib_share), Icons.Default.Share, it)) }
        onExportAnnotations?.let { add(LibraryShortcut(cloudText(R.string.cl_lib_export_annotations), Icons.Default.Share, it)) }
    }
    AlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text(cloudText(R.string.cl_lib_more_actions)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (action in secondary) {
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) {
                            dismiss()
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
        confirmButton = { TextButton({ dismiss() }) { Text(cloudText(R.string.cl_lib_done)) } },
    )
}

@Composable
private fun SelectionShelfShortcuts(
    shelves: List<Shelf>,
    onShelf: (String) -> Unit,
    onAddToShelf: () -> Unit,
    onCreateShelf: (() -> Unit)?,
) {
    val context = LocalContext.current
    val history = remember { context.getSharedPreferences("library_shelf_shortcuts", Context.MODE_PRIVATE) }
    val recent = remember(shelves) {
        shelves.filter { it.type == ShelfType.MANUAL && SharedLibraryEditor.canMutateShelf(it.id) }
            .sortedByDescending { history.getLong(it.id, 0L) }.take(8)
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(cloudText(R.string.cl_lib_add_to_shelf), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        TextButton(onAddToShelf) { Text(cloudText(R.string.cl_lib_view_all)) }
    }
    if (recent.isEmpty() && onCreateShelf != null) {
        TextButton(onCreateShelf, Modifier.padding(horizontal = 12.dp)) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(8.dp))
            Text(cloudText(R.string.cl_lib_new_shelf))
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

@Composable
private fun SelectionDrawer(
    selected: List<RecentFileItem>,
    shelves: List<Shelf>,
    onShelf: (String) -> Unit,
    onAddToShelf: () -> Unit,
    onCreateShelf: (() -> Unit)?,
    actions: List<LibraryShortcut>,
    reduceMotion: Boolean,
    deletion: @Composable (Boolean) -> Unit,
) {
    val context = LocalContext.current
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
            val handle = if (expanded) cloudText(R.string.cl_lib_collapse_actions) else cloudText(R.string.cl_lib_expand_actions)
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
                SelectionShortcuts(actions, peek) {
                    SelectionShelfShortcuts(shelves, onShelf, onAddToShelf, onCreateShelf)
                }
                deletion(expanded)
            }
        }
    }
}

@Composable
private fun SelectionDeletion(
    selected: List<RecentFileItem>,
    inShelf: Boolean,
    onDelete: () -> Unit,
    expanded: Boolean,
    readOnly: Boolean,
    mixedAccess: Boolean,
    personalOnly: Boolean,
) {
    val primary = LocalSftp.current?.client
    val demo = LocalCloudLibraryDemo.current?.takeIf { it.enabled }
    if (!inShelf && mixedAccess) {
        if (expanded) Text(cloudText(R.string.cl_lib_select_only_cloud_books_to_remove_downloads_and),
            modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    } else if (!inShelf && personalOnly && demo == null) {
        if (expanded) Text(cloudText(R.string.cl_lib_permanent_cloud_deletion_requires_cloud_librarian_you_can),
            modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    } else Column(if (expanded) Modifier else Modifier.clearAndSetSemantics { }) {
        HorizontalDivider(Modifier.padding(16.dp))
        TextButton(
            if (readOnly && !inShelf) ({ primary?.hidePrompt = selected }) else onDelete, enabled = expanded, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) {
            Icon(Icons.Default.Delete, null)
            Spacer(Modifier.width(8.dp))
            Text(if (inShelf) cloudText(R.string.cl_lib_remove_from_shelf) else if (readOnly) cloudText(R.string.cl_lib_remove_download_and_hide_9cf13) else cloudText(R.string.cl_lib_permanently_delete_2eea1))
        }
    }
}

@Composable
private fun SelectionShortcuts(
    actions: List<LibraryShortcut>,
    peek: androidx.compose.ui.unit.Dp,
    shelfShortcuts: @Composable () -> Unit,
) {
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
        shelfShortcuts()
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
    val subject = books.singleOrNull()?.cardTitle() ?: cloudText(R.string.cl_lib_books, books.size)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(cloudText(R.string.cl_lib_permanently_delete_ceb33, subject)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val copies = when {
                    cloudHost != null && remote.size == books.size -> cloudText(R.string.cl_lib_cloud_copies_on, cloudHost)
                    cloudHost != null -> cloudText(R.string.cl_lib_device_copies_and_cloud_copies_on, cloudHost)
                    remote.size == books.size -> cloudText(R.string.cl_lib_remote_copies)
                    blocked -> cloudText(R.string.cl_lib_local_and_remote_copies)
                    else -> cloudText(R.string.cl_lib_local_copies)
                }
                if (blocked) {
                    Text(stringResource(R.string.cloud_library_pending), color = MaterialTheme.colorScheme.primary)
                    Text(cloudText(R.string.cl_lib_deletion_would_affect_the_and_all_bookmarks_and, copies))
                    for (item in remote.ifEmpty { books }) Text(item.cardTitle(), style = MaterialTheme.typography.bodySmall)
                    TextButton(notice) { Text(cloudText(R.string.cl_lib_retry)) }
                } else {
                    Text(cloudText(R.string.cl_lib_this_will_delete_the_along_with_all_bookmarks, copies))
                }
                if (!blocked && cloudHost == null) {
                    Row {
                        Checkbox(acknowledged, { acknowledged = it })
                        Text(cloudText(R.string.cl_lib_i_understand_this_cannot_be_undone))
                    }
                }
                if (!blocked && originals.isNotEmpty()) {
                    Text(cloudText(R.string.cl_lib_original_files_in_linked_folders_will_also_be), Modifier.padding(top = 12.dp))
                    originals.forEach { Text(it.displayName) }
                }
            }
        },
        dismissButton = { TextButton(dismiss) { Text(cloudText(R.string.cl_lib_cancel)) } },
        confirmButton = {
            TextButton(if (blocked) notice else confirm, enabled = blocked || cloudHost != null || acknowledged, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(cloudText(R.string.cl_lib_permanently_delete_2eea1))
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
        0 -> cloudText(R.string.cl_lib_the_selected_books_are_now_closed)
        1 -> cloudText(R.string.cl_lib_is_open_doxa_will_close_it_before_removing, open.single().cardTitle())
        else -> cloudText(R.string.cl_lib_doxa_will_close_open_books_before_removing_the, open.size)
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (downloads.size == 1) cloudText(R.string.cl_lib_remove_download_d46d7) else cloudText(R.string.cl_lib_remove_downloads_dbc7d, downloads.size)) },
        text = { Text(cloudText(R.string.cl_lib_cloud_library_will_keep_your_reading_progress_annotations, subject)) },
        dismissButton = { TextButton(dismiss) { Text(cloudText(R.string.cl_lib_cancel)) } },
        confirmButton = {
            TextButton({
                dismiss()
                open.forEach { close(it.bookId) }
                remove(downloads)
            }) { Text(if (open.isEmpty()) cloudText(R.string.cl_lib_remove_download) else cloudText(R.string.cl_lib_close_and_remove)) }
        },
    )
}
