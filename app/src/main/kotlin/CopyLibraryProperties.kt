package io.github.fpqc.doxa

import androidx.compose.foundation.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.fpqc.doxa.epubreader.FormatTab
import io.github.fpqc.doxa.epubreader.StyleSample
import io.github.fpqc.doxa.epubreader.canUseStyles
import kotlinx.coroutines.launch

private data class DestinationBooks(val name: String, val items: List<RecentFileItem>, val shelf: Boolean)

@Composable
internal fun CopyLibraryProperties(
    source: PropertySource,
    library: List<RecentFileItem>,
    shelves: List<Shelf>,
    close: () -> Unit,
) {
    var choice by remember { mutableStateOf(PropertyChoice.Both) }
    var shelfMode by remember { mutableStateOf(true) }
    val shelfQuery = rememberSaveable { mutableStateOf("") }
    val bookQuery = rememberSaveable { mutableStateOf("") }
    val query = if (shelfMode) shelfQuery else bookQuery
    val shelfScroll = rememberLazyListState()
    val bookScroll = rememberLazyListState()
    val scroll = if (shelfMode) shelfScroll else bookScroll
    val scope = rememberCoroutineScope()
    val groups = source.groups(choice)
    val id = source.book.bookId
    val books = remember(library, groups, id) {
        library.targetsFor(id, groups).sortedBy { it.cardTitle().lowercase() }
    }
    val collections = remember(shelves, books) {
        val byId = books.associateBy { it.bookId }
        shelves.filter { it.type != ShelfType.TAG }.sortedBy { it.name.lowercase() }.map { shelf ->
            DestinationBooks(shelf.name, shelf.directBooks.mapNotNull { byId[it.bookId] }.distinctBy { it.bookId }, true)
        }
    }
    var target by remember { mutableStateOf<DestinationBooks?>(null) }
    var receipt by remember { mutableStateOf<PropertyUndo?>(null) }
    var copied by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val undo = receipt
    if (undo != null) {
        AlertDialog(
            onDismissRequest = close, title = { Text("Properties copied") },
            text = { Text("Books updated: $copied") },
            dismissButton = {
                TextButton({
                    if (!undo.restore()) android.widget.Toast.makeText(
                        context, "Some books changed after copying. Later edits were kept.", android.widget.Toast.LENGTH_LONG,
                    ).show()
                    close()
                }) { Text("Undo") }
            },
            confirmButton = { TextButton(close) { Text("Done") } },
        )
        return
    }
    val review = target
    if (review != null) {
        PropertyReview(source, groups, review, { target = null }) { count, result ->
            copied = count
            receipt = result
        }
        return
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.imePadding().padding(12.dp).widthIn(max = 560.dp).fillMaxWidth().fillMaxHeight(.94f),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ThemedBookCover(source.book, Modifier.size(44.dp, 62.dp), null)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text("Copy properties to…", style = MaterialTheme.typography.titleLarge)
                        Text(source.book.cardTitle(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(close) { Icon(Icons.Default.Close, "Cancel") }
                }
                Text("What to copy", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (option in PropertyChoice.entries) {
                        FilterChip(choice == option, { choice = option }, { Text(option.name) },
                            enabled = source.groups(option).supports(source.book))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(shelfMode, { shelfMode = true }, { Text("Shelf") })
                    FilterChip(!shelfMode, { shelfMode = false }, { Text("Book") })
                }
                fun search(next: String) {
                    query.value = next
                    scope.launch { scroll.scrollToItem(0) }
                }
                OutlinedTextField(
                    query.value, ::search, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(if (shelfMode) "Filter shelves" else "Filter title or author") },
                    trailingIcon = {
                        if (query.value.isNotEmpty()) IconButton({ search("") }) { Icon(Icons.Default.Close, "Clear filter") }
                    },
                )
                val results = remember(shelfMode, collections, books, query.value) {
                    if (shelfMode) collections.filter { it.name.contains(query.value.trim(), ignoreCase = true) }
                    else books.filter { it.matchesPropertySearch(query.value) }.map {
                        DestinationBooks(it.cardTitle(), listOf(it), false)
                    }
                }
                Text("Results: ${results.size}", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
                if (results.isEmpty() && query.value.isNotBlank()) TextButton({ search("") }) { Text("Clear filter") }
                LazyColumn(Modifier.weight(1f), state = scroll) {
                    items(results) { result ->
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = result.items.isNotEmpty()) { target = result }
                                .heightIn(min = 64.dp).padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (result.shelf) Icon(Icons.Default.Folder, null, Modifier.size(32.dp))
                            else ThemedBookCover(result.items.first(), Modifier.size(36.dp, 50.dp), null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(result.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (result.shelf) "Eligible books: ${result.items.size}" else result.items.first().author.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PropertyReview(
    source: PropertySource,
    groups: TransferGroups,
    target: DestinationBooks,
    back: () -> Unit,
    applied: (Int, PropertyUndo) -> Unit,
) {
    val supported = target.items.any { it.canUseStyles() }
    var selected by remember {
        mutableStateOf(if (supported) groups else groups.copy(tabs = emptySet(), words = false))
    }
    var skip by remember { mutableStateOf(target.shelf) }
    var replace by remember { mutableStateOf(false) }
    var changed by remember { mutableStateOf(false) }
    val plan = remember(selected, skip, replace) { source.review(target.items, selected, skip, replace) }
    AlertDialog(
        onDismissRequest = back,
        title = { Text("Review properties") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("${source.book.cardTitle()} → ${target.name}", style = MaterialTheme.typography.titleMedium)
                if (groups.tabs.isNotEmpty()) {
                    StyleSample(source.style)
                    for (tab in groups.tabs) {
                        PropertyCheck(stringResource(tab.label), tab in selected.tabs, supported) {
                            selected = selected.copy(tabs = if (it) selected.tabs + tab else selected.tabs - tab)
                        }
                    }
                    val masked = source.masked.filter { it.tab in selected.tabs }.map { stringResource(it.label) }
                    if (masked.isNotEmpty()) Text(stringResource(R.string.style_masked, masked.joinToString()))
                }
                if (groups.words || groups.speech) {
                    PropertyCheck("Word replacements (${source.rules.words.size})", selected.words, groups.words && supported) {
                        selected = selected.copy(words = it)
                    }
                    PropertyCheck("TTS replacements (${source.rules.speech.size})", selected.speech, groups.speech) {
                        selected = selected.copy(speech = it)
                    }
                }
                if (plan.conflicts > 0) {
                    Text("Conflicting rules: ${plan.conflicts}. Destination rules take priority by default.")
                    PropertyCheck("Replace conflicting rules", replace) { replace = it }
                }
                if (target.shelf && plan.customized > 0) {
                    PropertyCheck("Skip books with local changes (${plan.customized})", skip) { skip = it }
                }
                Text("Books to update: ${plan.count} · Skipped: ${if (skip) plan.customized else 0}")
                if (changed) Text("Properties changed. Go back and reopen the copy dialog.")
            }
        },
        dismissButton = { TextButton(back) { Text("Back") } },
        confirmButton = {
            Button({
                val undo = plan.applyOnce()
                if (undo == null) changed = true else applied(plan.count, undo)
            }, enabled = plan.count > 0 && !changed) { Text("Apply") }
        },
    )
}

@Composable
private fun PropertyCheck(title: String, checked: Boolean, enabled: Boolean = true, toggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled, role = Role.Checkbox, onValueChange = toggle)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, null, enabled = enabled)
        Text(title, Modifier.padding(start = 10.dp))
    }
}
