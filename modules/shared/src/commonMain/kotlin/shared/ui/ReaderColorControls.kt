package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ReaderTheme
import io.github.fpqc.doxa.shared.reader.ReaderSettings

@Composable
internal fun ReaderColorControls(
    settings: ReaderSettings,
    renderSettings: ReaderSettings,
    allThemes: List<ReaderTheme>,
    onSettingsChange: (ReaderSettings) -> Unit,
) {
    var editingColorTarget by remember { mutableStateOf<ReaderThemeColorTarget?>(null) }
    SharedReaderPanelSection(readerString("desktop_custom_colors", "Custom colors")) {
        val backgroundColor = renderSettings.readerBackgroundColor(allThemes)
        val textColor = renderSettings.readerTextColor(allThemes)
        Surface(
            modifier = Modifier.fillMaxWidth().height(76.dp),
            color = backgroundColor,
            contentColor = textColor,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(readerString("desktop_custom_theme_preview", "Custom theme preview"), fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(readerString("desktop_page_and_text_colors", "Page and text colors"), style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            SharedReaderThemeColorButton(
                label = readerString("desktop_page", "Page"),
                color = backgroundColor,
                onClick = { editingColorTarget = ReaderThemeColorTarget.BACKGROUND },
                modifier = Modifier.weight(1f)
            )
            SharedReaderThemeColorButton(
                label = readerString("content_desc_text", "Text"),
                color = textColor,
                onClick = { editingColorTarget = ReaderThemeColorTarget.TEXT },
                modifier = Modifier.weight(1f)
            )
        }
    }

    editingColorTarget?.let { target ->
        val backgroundColor = settings.readerBackgroundColor(allThemes)
        val textColor = settings.readerTextColor(allThemes)
        val initialColor = when (target) {
            ReaderThemeColorTarget.BACKGROUND -> backgroundColor
            ReaderThemeColorTarget.TEXT -> textColor
        }
        SharedHsvColorPickerDialog(
            initialColor = initialColor,
            title = target.localizedTitle(),
            onDismiss = { editingColorTarget = null },
            onSave = { color ->
                val nextBackground = if (target == ReaderThemeColorTarget.BACKGROUND) color else backgroundColor
                val nextText = if (target == ReaderThemeColorTarget.TEXT) color else textColor
                onSettingsChange(
                    settings.copy(
                        themeId = ReaderCustomThemeId,
                        darkMode = nextBackground.luminance() < 0.45f,
                        backgroundColorArgb = nextBackground.toArgb().toLong(),
                        textColorArgb = nextText.toArgb().toLong()
                    )
                )
                editingColorTarget = null
            }
        ) { color ->
            val previewBackground = if (target == ReaderThemeColorTarget.BACKGROUND) color else backgroundColor
            val previewText = if (target == ReaderThemeColorTarget.TEXT) color else textColor
            Surface(
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(10.dp),
                color = previewBackground,
                contentColor = previewText,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(readerString("theme_color_live_preview", "Live preview"), fontWeight = FontWeight.Bold)
                    Text(readerString("desktop_page_and_text_colors", "Page and text colors"), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

}
