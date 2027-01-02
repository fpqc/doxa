package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.SyncedFolder
import io.github.fpqc.doxa.shared.opds.SharedOpdsDownloadLocation

@Composable
internal fun SharedOpdsDownloadLocationCard(
    downloadLocation: SharedOpdsDownloadLocation?,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = sharedCardShape(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = sharedCardBorder(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(SharedSpacing.Lg),
        ) {
            SharedTonalIconBadge(icon = Icons.Default.Download)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    readerString("opds_download_location", "Download location"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    downloadLocationLabel(downloadLocation),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
    }
}

@Composable
private fun downloadLocationLabel(downloadLocation: SharedOpdsDownloadLocation?): String {
    return if (downloadLocation?.isAppStorage == false) {
        downloadLocation.folderName?.takeIf { it.isNotBlank() } ?: readerString(
            "opds_download_location_local_folder",
            "Local folder"
        )
    } else {
        readerString("opds_download_location_app_storage", "App storage")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedOpdsDownloadLocationSheet(
    downloadLocation: SharedOpdsDownloadLocation?,
    syncedFolders: List<SyncedFolder>,
    onSelectLocation: (SharedOpdsDownloadLocation) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                readerString("opds_download_location", "Download location"),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(4.dp))
            SharedOpdsDownloadLocationOption(
                title = readerString("opds_download_location_app_storage", "App storage"),
                subtitle = readerString(
                    "opds_download_location_app_storage_desc",
                    "Saved inside the app's library storage"
                ),
                isSelected = downloadLocation?.isAppStorage != false,
                onClick = { onSelectLocation(SharedOpdsDownloadLocation()) }
            )
            syncedFolders.forEach { folder ->
                SharedOpdsDownloadLocationOption(
                    title = folder.name,
                    subtitle = readerString("opds_download_location_local_folder_desc", "Local folder"),
                    isSelected = folder.uriString == downloadLocation?.folderUriString,
                    onClick = {
                        onSelectLocation(
                            SharedOpdsDownloadLocation(
                                folderUriString = folder.uriString,
                                folderName = folder.name
                            )
                        )
                    }
                )
            }
            if (syncedFolders.isEmpty()) {
                Text(
                    readerString(
                        "opds_download_location_no_folder_hint",
                        "Add a local folder in Library to save downloads there."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun SharedOpdsDownloadLocationOption(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Icon(
                if (isSelected) Icons.Default.FolderSpecial else Icons.Default.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isSelected) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = readerString("desktop_opds_selected", "Selected"),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
