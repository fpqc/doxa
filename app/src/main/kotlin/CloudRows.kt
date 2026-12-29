package io.github.fpqc.doxa

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun CloudRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        color = colors.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            Modifier.then(if (onClick == null) Modifier else Modifier.clickable(enabled, role = Role.Button, onClick = onClick))
                .heightIn(min = 56.dp).alpha(if (enabled) 1f else .55f).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) CloudTile(icon, danger)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = if (danger) colors.error else colors.onSurface, style = MaterialTheme.typography.titleSmall)
                if (!subtitle.isNullOrBlank()) Text(subtitle, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun CloudTile(icon: ImageVector, danger: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.size(40.dp), shape = RoundedCornerShape(14.dp),
        color = if (danger) colors.errorContainer else colors.primaryContainer,
        contentColor = if (danger) colors.onErrorContainer else colors.onPrimaryContainer) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp)) }
    }
}

@Composable
internal fun CloudSection(title: String) {
    Text(title, Modifier.padding(start = 6.dp, top = 16.dp, bottom = 6.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
}

@Composable
internal fun CloudHint(text: String) {
    Text(text, Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}
