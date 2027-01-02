package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.FileType
import io.github.fpqc.doxa.shared.LibraryFilters
import io.github.fpqc.doxa.shared.IN_APP_STORAGE_SOURCE
import io.github.fpqc.doxa.shared.ReadStatusFilter
import io.github.fpqc.doxa.shared.SyncedFolder
import io.github.fpqc.doxa.shared.Tag


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SharedMobileLibraryBookListCardFrame(
    isAvailable: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    cover: @Composable BoxScope.() -> Unit,
    header: @Composable RowScope.() -> Unit,
    metadata: @Composable RowScope.() -> Unit,
    progress: @Composable () -> Unit,
) {
    // Tonal + hairline rather than elevation: the shared visual language (SharedM3Surfaces) keeps
    // Home, the sections and these rows on one look, and elevation is reserved for things that
    // actually float.
    Card(
        shape = sharedCardShape(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = if (isSelected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            sharedCardBorder(0.45f)
        },
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (isAvailable) 1f else 0.8f }
            // Clips the ripple to the card's corners; the Card's own clip sits inside the
            // clickable in the modifier chain and cannot clip the indication.
            .clip(sharedCardShape())
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .height(132.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(0.7f)
                    .clip(MaterialTheme.shapes.medium)
                    .border(
                        0.5.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        MaterialTheme.shapes.medium,
                    ),
                content = cover,
            )
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    content = header,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    content = metadata,
                )
                Spacer(Modifier.weight(1f))
                progress()
            }
        }
    }
}

@Composable
fun SharedMobileTopBanner(
    text: String,
    visible: Boolean,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Surface(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = if (isError) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                shape = MaterialTheme.shapes.medium,
                shadowElevation = 8.dp,
            ) {
                Text(
                    text = text,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    color = if (isError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

data class SharedMobileLibraryFilterLabels(
    val title: String,
    val fileType: String,
    val sourceFolder: String,
    val inAppStorage: String,
    val readStatus: String,
    val tags: String,
    val clearAll: String,
    val apply: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedMobileLibraryFilterDialog(
    filters: LibraryFilters,
    allTags: List<Tag>,
    syncedFolders: List<SyncedFolder>,
    readableFileTypes: Set<FileType>,
    fileTypeLabels: Map<FileType, String>,
    readStatusLabels: Map<ReadStatusFilter, String>,
    labels: SharedMobileLibraryFilterLabels,
    onApply: (LibraryFilters) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        SharedMobileLibraryFilterContent(
            filters = filters,
            allTags = allTags,
            syncedFolders = syncedFolders,
            readableFileTypes = readableFileTypes,
            fileTypeLabels = fileTypeLabels,
            readStatusLabels = readStatusLabels,
            labels = labels,
            onApply = onApply,
            onDismiss = onDismiss,
        )
    }
}

@Composable
fun SharedMobileLibraryFilterContent(
    filters: LibraryFilters,
    allTags: List<Tag>,
    syncedFolders: List<SyncedFolder>,
    readableFileTypes: Set<FileType>,
    fileTypeLabels: Map<FileType, String>,
    readStatusLabels: Map<ReadStatusFilter, String>,
    labels: SharedMobileLibraryFilterLabels,
    onApply: (LibraryFilters) -> Unit,
    onDismiss: () -> Unit,
) {
    var currentFilters by remember { mutableStateOf(filters) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(labels.title, style = MaterialTheme.typography.titleLarge)
        // The sections scroll while the actions stay pinned: the file types wrap into several
        // rows on a phone, and a non-scrolling Column in the sheet squeezes its trailing
        // children, which drops tag rows (FlowRow clips its overflow) and flattens the Apply
        // button to an unlabeled sliver.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .padding(top = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(labels.fileType, style = MaterialTheme.typography.titleMedium)
            // FlowRow, not a horizontal scroller: a hidden chip is an option the user cannot see
            // exists. Wrapping shows every file type without a scroll affordance.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                readableFileTypes.forEach { type ->
                    FilterChip(
                        selected = type in currentFilters.fileTypes,
                        onClick = {
                            currentFilters = currentFilters.copy(
                                fileTypes = currentFilters.fileTypes.toggleMember(type),
                            )
                        },
                        label = { Text(fileTypeLabels[type].orEmpty()) },
                    )
                }
            }
            Text(labels.sourceFolder, style = MaterialTheme.typography.titleMedium)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = IN_APP_STORAGE_SOURCE in currentFilters.sourceFolders,
                    onClick = {
                        currentFilters = currentFilters.copy(
                            sourceFolders = currentFilters.sourceFolders.toggleMember(IN_APP_STORAGE_SOURCE),
                        )
                    },
                    label = { Text(labels.inAppStorage) },
                )
                syncedFolders.forEach { folder ->
                    FilterChip(
                        // Alias-tolerant: iOS books record the folder name, so a selection
                        // stored as the canonical uriString must still show as chosen.
                        selected = currentFilters.sourceFolders.any { it in folder.filterAliases() },
                        onClick = {
                            currentFilters = currentFilters.toggleFolderFilter(folder)
                        },
                        label = { Text(folder.name) },
                    )
                }
            }
            Text(labels.readStatus, style = MaterialTheme.typography.titleMedium)
            // Exclusive choice, so it is a segmented group rather than four toggle-looking chips.
            val statusOptions = ReadStatusFilter.entries
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                statusOptions.forEachIndexed { index, status ->
                    SegmentedButton(
                        selected = currentFilters.readStatus == status,
                        onClick = { currentFilters = currentFilters.copy(readStatus = status) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = statusOptions.size),
                        label = { Text(readStatusLabels[status].orEmpty(), maxLines = 1) },
                    )
                }
            }
            if (allTags.isNotEmpty()) {
                Text(labels.tags, style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    allTags.forEach { tag ->
                        val selected = tag.id in currentFilters.tagIds
                        FilterChip(
                            selected = selected,
                            onClick = {
                                currentFilters = currentFilters.copy(
                                    tagIds = currentFilters.tagIds.toggleMember(tag.id),
                                )
                            },
                            label = { Text(tag.name) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier.size(10.dp).background(
                                        tag.color?.let(::Color) ?: SharedTagColorFallback,
                                        CircleShape,
                                    ),
                                )
                            },
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = { currentFilters = LibraryFilters() }) { Text(labels.clearAll) }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { onApply(currentFilters); onDismiss() }) { Text(labels.apply) }
        }
    }
}
