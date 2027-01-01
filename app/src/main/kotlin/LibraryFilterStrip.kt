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
import io.github.fpqc.doxa.shared.IN_APP_STORAGE_SOURCE
import io.github.fpqc.doxa.shared.matchesSourceFolders

internal enum class LibraryGroup(val titleRes: Int) {
    ALL(R.string.library_filters),
    SORT(R.string.content_desc_sort),
    STORAGE(R.string.settings_hub_section_storage),
    FORMAT(R.string.format),
    STATUS(R.string.listen_sort_progress),
    TAG(R.string.library_genre),
    AUTHOR(R.string.library_author),
    FOLDER(R.string.desktop_smart_field_folder),
    VIEW(R.string.desktop_view)
}

internal data class CollectionOptions(
    val filters: LibraryFilters = LibraryFilters(),
    val authors: Set<String> = emptySet(),
    val sort: SortOrder = SortOrder.RECENT,
    val layout: LibraryLayout = LibraryLayout.SMALL_ROWS,
    val marks: Map<String, Boolean> = emptyMap(),
    val storage: LibraryTransfer? = null,
    val downloadedBookIds: Set<String> = emptySet(),
) {
    fun clear() = copy(filters = LibraryFilters(), authors = emptySet(), storage = null)

    fun matches(book: RecentFileItem): Boolean {
        if (storage != null && book.libraryTransfer(downloadedBookIds) != storage) return false
        val status = book.readingStatus(marks)
        return (filters.readStatus == ReadStatusFilter.ALL || filters.readStatus == status) &&
            (filters.fileTypes.isEmpty() || book.type in filters.fileTypes) &&
            (authors.isEmpty() || book.author?.trim() in authors) &&
            (filters.tagIds.isEmpty() || book.tags.any { it.id in filters.tagIds }) &&
            (filters.sourceFolders.isEmpty() || matchesSourceFolders(
                book.sourceFolderUri, book.isOpdsStream(), filters.sourceFolders,
            ))
    }
}

private fun <T> Set<T>.toggle(item: T) = if (item in this) this - item else this + item

@Composable
internal fun LibraryFilterStrip(
    options: CollectionOptions,
    all: List<RecentFileItem>,
    searched: List<RecentFileItem>,
    folders: List<SyncedFolder>,
    tags: Map<String, String>,
    onApply: (CollectionOptions) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf<LibraryGroup?>(null) }
    val f = options.filters
    val active = options != options.clear()
    LazyRow(
        Modifier.fillMaxWidth().testTag("LibraryFilters"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(LibraryGroup.entries.filter { it != LibraryGroup.FOLDER || folders.isNotEmpty() || f.sourceFolders.isNotEmpty() }) { group ->
            val selected = when (group) {
                LibraryGroup.ALL -> active
                LibraryGroup.STATUS -> f.readStatus != ReadStatusFilter.ALL
                LibraryGroup.AUTHOR -> options.authors.isNotEmpty()
                LibraryGroup.TAG -> f.tagIds.isNotEmpty()
                LibraryGroup.FORMAT -> f.fileTypes.isNotEmpty()
                LibraryGroup.FOLDER -> f.sourceFolders.isNotEmpty()
                LibraryGroup.STORAGE -> options.storage != null
                else -> true
            }
            val label = when (group) {
                LibraryGroup.STORAGE -> if (LocalCloudLibraryDemo.current?.enabled == true) cloudText(R.string.cl_lib_storage_demo) else options.storage?.storageLabel ?: stringResource(group.titleRes)
                LibraryGroup.SORT -> stringResource(options.sort.labelRes)
                LibraryGroup.VIEW -> stringResource(options.layout.labelRes)
                LibraryGroup.STATUS -> if (selected) stringResource(f.readStatus.toUnifiedLibraryFilter().labelRes) else stringResource(group.titleRes)
                LibraryGroup.FORMAT -> f.fileTypes.singleOrNull()?.name ?: stringResource(group.titleRes)
                LibraryGroup.AUTHOR -> options.authors.singleOrNull() ?: stringResource(group.titleRes)
                LibraryGroup.TAG -> f.tagIds.singleOrNull()?.let(tags::get) ?: stringResource(group.titleRes)
                else -> stringResource(group.titleRes)
            }
            FilterChip(
                selected, { open = group },
                label = { Text(label, maxLines = 1, modifier = Modifier.widthIn(max = 176.dp)) },
                leadingIcon = if (group == LibraryGroup.ALL) {
                    { Icon(Icons.Default.FilterList, null) }
                } else null,
                trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
                modifier = Modifier.testTag("Filter${group.name}"),
            )
        }
        item { TextButton({ onApply(options.clear()) }, enabled = active) { Text(stringResource(R.string.library_clear_all)) } }
    }
    open?.let { group ->
        LibraryOptionsSheet(group, options, all, searched, folders, tags, { open = null }) {
            onApply(it)
            open = null
        }
    }
}

private data class Choice(val text: String, val checked: Boolean, val choose: () -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryOptionsSheet(
    group: LibraryGroup,
    applied: CollectionOptions,
    all: List<RecentFileItem>,
    searched: List<RecentFileItem>,
    folders: List<SyncedFolder>,
    tags: Map<String, String>,
    dismiss: () -> Unit,
    apply: (CollectionOptions) -> Unit,
) {
    var draft by remember { mutableStateOf(applied) }
    val f = draft.filters
    val count = remember(searched, draft) { searched.count(draft::matches) }
    val authors = remember(all, applied.authors) {
        val counts = all.mapNotNull { it.author?.trim()?.takeIf(String::isNotBlank) }.groupingBy { it }.eachCount()
        (counts.keys + applied.authors).sortedBy { it.lowercase() }.associateWith { counts[it] ?: 0 }
    }
    val tagCounts = remember(all) { all.flatMap { it.tags }.groupingBy { it.id }.eachCount() }
    fun filters(next: LibraryFilters) { draft = draft.copy(filters = next) }
    val groups = if (group == LibraryGroup.ALL) listOf(
        LibraryGroup.STORAGE, LibraryGroup.STATUS, LibraryGroup.FORMAT, LibraryGroup.TAG,
        LibraryGroup.AUTHOR, LibraryGroup.FOLDER, LibraryGroup.SORT, LibraryGroup.VIEW,
    ) else listOf(group)
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Text(stringResource(group.titleRes), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().testTag("FilterOptions")) {
            for (part in groups) {
                if (part == LibraryGroup.FOLDER && folders.isEmpty() && f.sourceFolders.isEmpty()) continue
                if (group == LibraryGroup.ALL) item {
                    Text(stringResource(part.titleRes), Modifier.padding(20.dp, 10.dp), style = MaterialTheme.typography.titleMedium)
                }
                when (part) {
                    LibraryGroup.STORAGE -> items(listOf(null) + LibraryTransfer.entries) { state ->
                        Option(Choice(state?.storageLabel ?: cloudText(R.string.cl_lib_all), draft.storage == state) {
                            draft = draft.copy(storage = state)
                        }, true)
                    }
                    LibraryGroup.STATUS -> items(UnifiedLibraryFilter.entries) { state ->
                        Option(Choice(stringResource(state.labelRes), f.readStatus == state.readStatus()) {
                            filters(f.copy(readStatus = state.readStatus()))
                        }, true)
                    }
                    LibraryGroup.FORMAT -> items((ANDROID_READABLE_FILE_TYPES + f.fileTypes).sortedBy { it.name }) { type ->
                        Option(Choice(type.name, type in f.fileTypes) { filters(f.copy(fileTypes = f.fileTypes.toggle(type))) })
                    }
                    LibraryGroup.SORT -> items(SortOrder.entries) { order ->
                        Option(Choice(stringResource(order.labelRes), order == draft.sort) { draft = draft.copy(sort = order) }, true)
                    }
                    LibraryGroup.VIEW -> items(LibraryLayout.entries) { layout ->
                        Option(Choice(stringResource(layout.labelRes), layout == draft.layout) { draft = draft.copy(layout = layout) }, true)
                    }
                    LibraryGroup.AUTHOR -> {
                        if (authors.isEmpty()) item { Text(stringResource(R.string.library_no_authors), Modifier.padding(20.dp)) }
                        items(authors.keys.toList()) { name ->
                            Option(Choice("$name (${authors[name]})", name in draft.authors) {
                                draft = draft.copy(authors = draft.authors.toggle(name))
                            })
                        }
                    }
                    LibraryGroup.TAG -> {
                        if (tags.isEmpty()) item { Text(stringResource(R.string.library_no_tags), Modifier.padding(20.dp)) }
                        items((tags.keys + f.tagIds).sortedBy { tags[it] }) { id ->
                            Option(Choice("${tags[id] ?: id} (${tagCounts[id] ?: 0})", id in f.tagIds) {
                                filters(f.copy(tagIds = f.tagIds.toggle(id)))
                            })
                        }
                    }
                    LibraryGroup.FOLDER -> items((listOf(IN_APP_STORAGE_SOURCE) + folders.map { it.uriString } + f.sourceFolders).distinct()) { uri ->
                        Option(Choice(if (uri == IN_APP_STORAGE_SOURCE) stringResource(R.string.opds_download_location_app_storage) else folders.find { it.uriString == uri }?.name ?: uri, uri in f.sourceFolders) {
                            filters(f.copy(sourceFolders = f.sourceFolders.toggle(uri)))
                        })
                    }
                    LibraryGroup.ALL -> Unit
                }
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ draft = draft.clear() }) { Text(stringResource(R.string.library_clear_all)) }
            Button({ apply(draft) }) { Text(stringResource(R.string.library_apply_count, count)) }
        }
    }
}

@Composable
private fun Option(choice: Choice, single: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().toggleable(choice.checked, role = if (single) Role.RadioButton else Role.Checkbox) {
            choice.choose()
        }.heightIn(min = 48.dp).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (single) RadioButton(choice.checked, null) else Checkbox(choice.checked, null)
        Text(choice.text, Modifier.padding(start = 12.dp))
    }
}
