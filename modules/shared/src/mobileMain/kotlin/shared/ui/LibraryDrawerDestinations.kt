package io.github.fpqc.doxa.shared.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Tag as TagIcon
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector

@Composable
internal fun MobileUnifiedLibraryDrawerLabel.readerString(): String = when (this) {
    MobileUnifiedLibraryDrawerLabel.LIBRARY -> readerString("nav_library", "Library")
    MobileUnifiedLibraryDrawerLabel.HOME -> readerString("unified_library_home", "Home")
    MobileUnifiedLibraryDrawerLabel.AUDIOBOOKS -> readerString("listen_title", "Listen")
    MobileUnifiedLibraryDrawerLabel.SHELVES -> readerString("tab_shelves", "Shelves")
    MobileUnifiedLibraryDrawerLabel.TAGS -> readerString("section_tags", "Tags")
    MobileUnifiedLibraryDrawerLabel.FOLDERS -> readerString("tab_folders", "Folders")
    MobileUnifiedLibraryDrawerLabel.CATALOGS -> readerString("tab_catalogs", "Catalogs")
    MobileUnifiedLibraryDrawerLabel.THEME -> readerString("app_theme_title", "App Theme")
    MobileUnifiedLibraryDrawerLabel.SETTINGS -> readerString("settings", "Settings")
    MobileUnifiedLibraryDrawerLabel.FONTS -> readerString("drawer_custom_fonts", "Custom fonts")
    MobileUnifiedLibraryDrawerLabel.AI -> readerString("ai_settings_title", "AI settings")
}

internal fun MobileUnifiedLibraryDrawerDestination.icon(): ImageVector = when (this) {
    MobileUnifiedLibraryDrawerDestination.LIBRARY -> SharedLibraryIcons.GridView
    MobileUnifiedLibraryDrawerDestination.HOME -> Icons.Default.Home
    MobileUnifiedLibraryDrawerDestination.AUDIOBOOKS -> Icons.AutoMirrored.Filled.VolumeUp
    MobileUnifiedLibraryDrawerDestination.SHELVES -> Icons.AutoMirrored.Filled.LibraryBooks
    MobileUnifiedLibraryDrawerDestination.TAGS -> Icons.Default.TagIcon
    MobileUnifiedLibraryDrawerDestination.FOLDERS -> Icons.Default.Folder
    MobileUnifiedLibraryDrawerDestination.CATALOGS -> Icons.Default.Cloud
}
