package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ReaderTexture
import io.github.fpqc.doxa.shared.ReaderTextureFilePrefix
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import io.github.fpqc.doxa.shared.readerTextureDisplayName
import kotlin.math.roundToInt

internal fun readerTextureChoices(imported: List<String>, selected: String?): List<String> = buildList {
    addAll(imported.distinct())
    selected?.takeIf { it.startsWith(ReaderTextureFilePrefix) && it !in this }?.let(::add)
}

@Composable
internal fun ReaderTextureControls(
    settings: ReaderSettings,
    visibleCustomTextureIds: List<String>,
    onImportTexture: ((ReaderSettings) -> ReaderSettings?)?,
    texturePreviewContent: (@Composable (String, Modifier) -> Unit)?,
    onSettingsChange: (ReaderSettings) -> Unit,
) {
    SharedReaderPanelSection(readerString("theme_texture", "Texture")) {
        val textureChoices = buildList {
            add(SharedReaderTextureChoiceModel(textureId = null, label = readerString("label_none", "None")))
            if (onImportTexture != null) {
                add(
                    SharedReaderTextureChoiceModel(
                        textureId = null,
                        label = readerString("action_import", "Import"),
                        icon = Icons.Default.Add,
                        isImportAction = true
                    )
                )
            }
            ReaderTexture.entries.forEach { texture ->
                add(SharedReaderTextureChoiceModel(textureId = texture.id, label = texture.displayName))
            }
            visibleCustomTextureIds.forEach { textureId ->
                add(SharedReaderTextureChoiceModel(textureId = textureId, label = readerTextureDisplayName(textureId)))
            }
        }
        textureChoices.chunked(3).forEach { rowChoices ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                rowChoices.forEach { choice ->
                    SharedReaderTextureChoice(
                        choice = choice,
                        selected = !choice.isImportAction && settings.textureId == choice.textureId,
                        texturePreviewContent = texturePreviewContent,
                        onSelected = {
                            if (choice.isImportAction) {
                                onImportTexture?.invoke(settings)?.let(onSettingsChange)
                            } else {
                                onSettingsChange(settings.copy(textureId = choice.textureId))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(3 - rowChoices.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
        if (settings.textureId != null) {
            SharedReaderSettingSlider(
                label = readerString("desktop_texture_strength", "Texture strength"),
                value = settings.textureAlpha.coerceIn(0f, 1f),
                onValueChange = { value ->
                    onSettingsChange(settings.copy(textureAlpha = value))
                },
                valueRange = 0f..1f,
                valueLabel = "${(settings.textureAlpha.coerceIn(0f, 1f) * 100).roundToInt()}%",
                stepSize = 0.01f,
                formatValue = { "${(it.coerceIn(0f, 1f) * 100).roundToInt()}%" }
            )
        }
    }
}
