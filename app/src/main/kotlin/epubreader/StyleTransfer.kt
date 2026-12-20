package io.github.fpqc.doxa.epubreader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.BuiltInThemes
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.Shelf
import io.github.fpqc.doxa.ShelfType
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.loadCustomThemes

internal enum class CopyRoute { ChooseBook, ChooseShelf, ChooseSource }

private val RecentFileItem.styleTitle get() = title?.takeIf { it.isNotBlank() } ?: displayName

@Composable
internal fun StyleActions(editor: StyleEditor, bookId: String, title: String, shelves: List<Shelf>,
    books: List<RecentFileItem>) {
    var menu by remember { mutableStateOf(false) }
    var route by remember { mutableStateOf<CopyRoute?>(null) }
    Box {
        IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.style_actions)) }
        DropdownMenu(menu, { menu = false }) {
            for ((target, label) in listOf(CopyRoute.ChooseBook to R.string.style_copy_book,
                CopyRoute.ChooseShelf to R.string.style_apply_shelf)) {
                DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                    editor.flush()
                    menu = false
                    route = target
                })
            }
        }
    }
    route?.let {
        StyleTransfer(it, shelves, books, initialId = bookId, initialTitle = title) { route = null }
    }
}

private data class StyleChoice(val id: String, val title: String, val detail: String)

@Composable
internal fun StyleTransfer(
    route: CopyRoute,
    shelves: List<Shelf>,
    books: List<RecentFileItem>,
    initialId: String? = null,
    initialTitle: String? = null,
    shelfId: String? = null,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val store = remember(context) { BookStyles(context) }
    val library = remember(books, shelves) {
        (books.asSequence() + shelves.asSequence().flatMap { it.directBooks.asSequence() })
            .filter { it.canUseStyles() }.distinctBy { it.bookId }.sortedBy { it.styleTitle.lowercase() }
            .associateBy { it.bookId }
    }
    var choice by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var undo by remember { mutableStateOf<StyleUndo?>(null) }
    var restored by remember { mutableStateOf<Int?>(null) }
    val receipt = undo
    if (receipt != null) {
        AlertDialog(onDismissRequest = close,
            title = { Text(stringResource(if (restored == null) R.string.style_applied else R.string.style_undone)) },
            text = { Text(stringResource(R.string.style_count, restored ?: receipt.count)) },
            dismissButton = {
                if (restored == null) TextButton({ restored = receipt.restore() }) { Text(stringResource(R.string.qs_undo)) }
            },
            confirmButton = { TextButton(close) { Text(stringResource(R.string.action_done)) } })
        return
    }
    val single = route == CopyRoute.ChooseBook
    val destination = if (route == CopyRoute.ChooseSource) shelfId else choice
    val shelf = if (single) null else shelves.find { it.id == destination }
    val book = if (single) library[destination] else null
    val target = shelf?.name ?: book?.styleTitle
    val sourceId = initialId ?: choice
    val name = initialTitle ?: library[sourceId]?.styleTitle
    if (target != null && sourceId != null && name != null) {
        key(sourceId, destination) {
            CopyPreview(store, sourceId, name, target, shelf?.directBooks ?: listOfNotNull(book), single,
                { choice = null }, { undo = it })
        }
        return
    }
    val choices = remember(route, initialId, library, shelves) {
        if (route == CopyRoute.ChooseShelf) shelves.filter { it.type != ShelfType.TAG }.map {
            StyleChoice(it.id, it.name, context.getString(R.string.style_eligible, it.directBooks.styleTargets(initialId.orEmpty()).size))
        } else library.values.filter { it.bookId != initialId }.map {
            StyleChoice(it.bookId, it.styleTitle, it.author ?: it.displayName)
        }
    }
    val filtered = remember(query, choices) {
        choices.filter { it.title.contains(query.trim(), true) || it.detail.contains(query.trim(), true) }
    }
    val label = when (route) {
        CopyRoute.ChooseSource -> R.string.style_choose_source
        CopyRoute.ChooseBook -> R.string.style_copy_book
        CopyRoute.ChooseShelf -> R.string.style_apply_shelf
    }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(label)) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.tooltip_search)) })
                if (filtered.isEmpty()) Text(stringResource(R.string.style_no_matches), Modifier.padding(vertical = 12.dp))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 390.dp)) {
                    items(filtered, key = { it.id }) { item ->
                        Column(Modifier.fillMaxWidth().clickable { choice = item.id }.padding(vertical = 12.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall)
                            if (item.detail.isNotBlank() && item.detail != item.title) {
                                Text(item.detail, style = MaterialTheme.typography.bodySmall)
                            }
                            if (route == CopyRoute.ChooseSource) {
                                val sample = remember(item.id) { store.base(item.id) }
                                StyleSample(sample)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }, confirmButton = { TextButton(close) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable
internal fun StyleSample(style: BookStyle) {
    val context = LocalContext.current
    val theme = remember(style.themeId) {
        BuiltInThemes.find { it.id == style.themeId } ?: loadCustomThemes(context).find { it.id == style.themeId }
    }
    val font = remember(style.text.font, style.text.customPath) {
        getComposeFontFamily(style.text.font, style.text.customPath, context.assets)
    }
    val system = theme == null || theme.id == "system"
    Surface(Modifier.fillMaxWidth().padding(top = 6.dp), shape = RoundedCornerShape(12.dp),
        color = if (system) MaterialTheme.colorScheme.surface else requireNotNull(theme).backgroundColor,
        contentColor = if (system) MaterialTheme.colorScheme.onSurface else requireNotNull(theme).textColor) {
        val size = (16 * style.text.fontSize).coerceIn(12f, 32f)
        Text(stringResource(R.string.style_sample), Modifier.padding(12.dp), fontFamily = font,
            fontSize = size.sp, lineHeight = (size * style.text.lineHeight).sp,
            fontWeight = style.text.fontWeight.takeIf { it in 1..1000 }?.let { FontWeight(it) },
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CopyPreview(store: BookStyles, id: String, name: String, target: String, books: List<RecentFileItem>, single: Boolean,
    back: () -> Unit, applied: (StyleUndo) -> Unit) {
    val source = remember { store.base(id) }
    val overrides = remember { store.overrides() }
    var tabs by remember { mutableStateOf(FormatTab.entries.toSet()) }
    var skip by remember { mutableStateOf(!single) }
    var retry by remember { mutableIntStateOf(0) }
    val plan = remember(books, tabs, retry) { store.preview(id, source, books, tabs) }
    val count = plan.count(skip)
    val masked = overrides.keys.filter { it.tab in tabs }
    AlertDialog(onDismissRequest = back, title = { Text(stringResource(R.string.style_preview)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.style_direction, name, target), style = MaterialTheme.typography.titleMedium)
                StyleSample(source)
                Text(stringResource(R.string.style_once))
                for (tab in FormatTab.entries) {
                    StyleCheck(stringResource(tab.label), tab in tabs) {
                        tabs = if (it) tabs + tab else tabs - tab
                    }
                }
                if (masked.isNotEmpty()) {
                    val names = masked.map { stringResource(it.label) }.joinToString()
                    Text(stringResource(R.string.style_masked, names), color = MaterialTheme.colorScheme.primary)
                }
                Text(stringResource(R.string.style_summary, plan.eligible, plan.customized, count))
                if (plan.customized > 0 && !single) {
                    StyleCheck(stringResource(R.string.style_skip), skip) { skip = it }
                }
                if (retry > 0) Text(stringResource(R.string.style_changed))
            }
        },
        dismissButton = { TextButton(back) { Text(stringResource(R.string.action_back)) } },
        confirmButton = {
            Button({
                val receipt = plan.applyToBooks(skip)
                if (receipt == null) retry++ else applied(receipt)
            }, enabled = count > 0) { Text(stringResource(R.string.action_apply)) }
        })
}

@Composable
private fun StyleCheck(label: String, checked: Boolean, toggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox,
        onValueChange = toggle), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null)
        Text(label, Modifier.padding(start = 12.dp))
    }
}
