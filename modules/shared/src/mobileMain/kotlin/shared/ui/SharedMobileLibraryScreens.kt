package io.github.fpqc.doxa.shared.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Ai
import androidx.compose.material.icons.filled.Fonts
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector

internal fun MobileUnifiedLibraryDrawerAppearance.icon(): ImageVector = when (this) {
    MobileUnifiedLibraryDrawerAppearance.THEME -> Icons.Default.Palette
    MobileUnifiedLibraryDrawerAppearance.SETTINGS -> Icons.Default.Settings
    MobileUnifiedLibraryDrawerAppearance.FONTS -> Icons.Default.Fonts
    MobileUnifiedLibraryDrawerAppearance.AI -> Icons.Default.Ai
}

internal fun <T> Set<T>.toggleMember(value: T): Set<T> = if (value in this) this - value else this + value
