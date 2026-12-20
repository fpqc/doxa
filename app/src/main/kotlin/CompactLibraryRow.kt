package io.github.fpqc.doxa

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.shared.ui.SharedLibraryIcons

@Composable
internal fun LibraryLayoutPicker(layout: LibraryLayout, onChange: (LibraryLayout) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.testTag("UnifiedLibraryHomeViewToggle"),
        ) {
            Icon(
                if (layout == LibraryLayout.GRID) SharedLibraryIcons.GridView else SharedLibraryIcons.ListBulleted,
                contentDescription = stringResource(layout.labelRes),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            LibraryLayout.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.labelRes)) },
                    modifier = Modifier.semantics { selected = option == layout },
                    trailingIcon = { if (option == layout) Icon(Icons.Default.Check, null) },
                    onClick = {
                        expanded = false
                        onChange(option)
                    },
                )
            }
        }
    }
}

@Composable
internal fun CompactLibraryRow(
    item: RecentFileItem,
    isSelected: Boolean,
    isPinned: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    isDownloading: Boolean,
    usePdfFileNameAsDisplayName: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth()
            .testTag("LibraryBookItem_${item.bookId}")
            .semantics { selected = isSelected }
            .background(if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(48.dp, 70.dp)) {
            ThemedBookCover(
                item = item,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            if (isSelected) {
                Icon(
                    Icons.Default.Check, null,
                    Modifier.size(22.dp).background(colors.primary, CircleShape).padding(3.dp),
                    tint = colors.onPrimary,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                item.cardTitle(usePdfFileNameAsDisplayName),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            item.author?.trim()?.takeUnless {
                it.isEmpty() || it.equals("Unknown", true) || it.equals("Unknown Author", true)
            }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (item.progressPercentage?.isFinite() == true) {
                Text(
                    stringResource(R.string.progress_complete, item.progressPercentValue()),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (isPinned) FileStatusBadges(item = item, isPinned = true)
        if (isDownloading) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else if (!item.isAvailable) {
            Icon(Icons.Default.Info, stringResource(R.string.not_available_locally), tint = colors.onSurfaceVariant)
        }
    }
}
