package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.AiKeySaveResult
import io.github.fpqc.doxa.shared.CloudTtsBackend
import io.github.fpqc.doxa.shared.resolveCloudTtsBackend
import io.github.fpqc.doxa.shared.GEMINI_CLOUD_TTS_MODEL
import io.github.fpqc.doxa.shared.GEMINI_CLOUD_TTS_MODEL_ID
import io.github.fpqc.doxa.shared.ReaderAiByokSettings
import io.github.fpqc.doxa.shared.ReaderAiModelOption
import io.github.fpqc.doxa.shared.ReaderAiModelOptions
import io.github.fpqc.doxa.shared.ReaderFishVoice
import io.github.fpqc.doxa.shared.ReaderTtsByokOptions
import io.github.fpqc.doxa.shared.ReaderTtsCacheSummary

data class SharedAiSettingsStrings(
    val title: String,
    val backDescription: String,
    val savedKeys: String,
    val noKeySaved: String,
    val addOrReplaceKey: String,
    val providerLabel: String,
    val apiKeyLabel: String,
    val saveKey: String,
    val useOneModel: String,
    val useOneModelDescription: String,
    val allFeatures: String,
    val allFeaturesDescription: String,
    val smartDictionary: String,
    val smartDictionaryDescription: String,
    val summaries: String,
    val summariesDescription: String,
    val recaps: String,
    val recapsDescription: String,
    val cloudTts: String,
    val cloudTtsDescription: String,
    val modelLabel: String,
    val noModelSelected: String,
    val saveDialogDescription: String,
    val deleteDialogDescription: String,
    val saveAction: String,
    val deleteAction: String,
    val cancelAction: String,
    val providerLabels: Map<String, String>,
    val saveDialogTitle: (String) -> String,
    val deleteDialogTitle: (String) -> String,
    val deleteKeyDescription: (String) -> String,
    // Fish voice list filter + favorites (mirrors the native TTS voice tabs).
    // Hosts that pass no favorites still get the language filter.
    val languageFilterLabel: String = "Language",
    val favoritesLabel: String = "Favorites",
    val allLanguagesLabel: String = "All",
    val noFishVoicesFound: String = "No Fish voices found. Save a Fish API key and create voices at fish.audio.",
    val noFavoriteVoices: String = "No favorite voices yet. Tap the star on any voice to add it here.",
    val noVoicesForLanguage: (String) -> String = { "No voices for $it yet." },
    val addFavoriteDescription: String = "Add to favorites",
    val removeFavoriteDescription: String = "Remove from favorites",
    // Key save/delete outcomes. The host reports what actually happened so a
    // failed write is visible instead of looking like a no-op.
    val onSaveKeyResult: (AiKeySaveResult) -> Unit = { },    // Section titles. Voice selection is its own section, separate from keys
    // and models (Android keeps them on different screens).
    val voicesSectionTitle: String = "Read aloud voice",
    val voicesSectionDescription: String = "Pick the voice used for read aloud.",
    val keySavedMessage: String = "Key saved.",
    val fallbackVoiceStatus: String? = null,
)

/** Android-parity AI/BYOK settings UI. Secure storage and persistence stay platform-owned. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedAiSettingsScreen(
    settings: ReaderAiByokSettings,
    maskedKeys: Map<String, String>,
    strings: SharedAiSettingsStrings,
    onBackClick: () -> Unit,
    /** Persists the key and reports what actually happened. */
    onSaveKey: (provider: String, key: String) -> AiKeySaveResult,
    onDeleteKey: (provider: String) -> Unit,
    onSettingsChange: (ReaderAiByokSettings) -> Unit,
    cloudCacheSummary: ReaderTtsCacheSummary? = null,
    onClearCloudTtsCache: () -> Unit = {},
    // BYOK TTS model picker options. Hosts pass a live list when available
    // (Gemini ListModels filtered to TTS models); defaults to the manual
    // fallback. Prices render only when an option carries a priceLabel.
    ttsModelOptions: List<ReaderAiModelOption> = ReaderTtsByokOptions,
    // Fish voices for BYOK Fish TTS, as exposed by the Fish API (hosts fetch
    // with the user's Fish key). Empty = key missing or fetch failed.
    fishVoices: List<ReaderFishVoice> = emptyList(),
    fishVoicesLoading: Boolean = false,
    // Starred Fish voice reference ids + toggle. Null = no favorites UI.
    favoriteFishVoiceIds: Set<String> = emptySet(),
    onToggleFavoriteFishVoice: ((String) -> Unit)? = null,
    // Persisted Fish language filter selection. Null = manage internally
    // (not persisted); hosts pass their stored value + saver to persist.
    fishLanguageSelection: String? = null,
    onFishLanguageSelectionChange: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var currentSettings by remember(settings) { mutableStateOf(settings) }

    fun updateSettings(updated: ReaderAiByokSettings) {
        currentSettings = updated
        onSettingsChange(updated)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            SharedMobileTopAppBar(
                title = { Text(strings.title) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.backDescription)
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(SharedSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(SharedSpacing.Lg),
        ) {
            AiProviderKeys(maskedKeys, strings, onSaveKey, onDeleteKey)
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(strings.useOneModel, style = MaterialTheme.typography.titleMedium)
                    Text(strings.useOneModelDescription, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = currentSettings.useOneModel,
                    onCheckedChange = { updateSettings(currentSettings.copy(useOneModel = it)) },
                )
            }

            if (currentSettings.useOneModel) {
                SharedAiModelSelector(strings.allFeatures, strings.allFeaturesDescription, currentSettings.modelForAll, ReaderAiModelOptions, strings) {
                    updateSettings(currentSettings.copy(modelForAll = it))
                }
            } else {
                SharedAiModelSelector(strings.smartDictionary, strings.smartDictionaryDescription, currentSettings.defineModel, ReaderAiModelOptions, strings) {
                    updateSettings(currentSettings.copy(defineModel = it))
                }
                SharedAiModelSelector(strings.summaries, strings.summariesDescription, currentSettings.summarizeModel, ReaderAiModelOptions, strings) {
                    updateSettings(currentSettings.copy(summarizeModel = it))
                }
                SharedAiModelSelector(strings.recaps, strings.recapsDescription, currentSettings.recapModel, ReaderAiModelOptions, strings) {
                    updateSettings(currentSettings.copy(recapModel = it))
                }
            }
            SharedAiModelSelector(
                strings.cloudTts,
                strings.cloudTtsDescription,
                currentSettings.ttsModel,
                // Keep a stale/legacy selection visible so it can be changed
                // away instead of vanishing.
                (ttsModelOptions + currentSettings.ttsModel.toTtsOptionIfKnown()).distinctBy { it.id },
                strings,
            ) { updateSettings(currentSettings.copy(ttsModel = it)) }
            CloudTtsBackendStatusLine(
                backend = resolveCloudTtsBackend(currentSettings),
                fallbackStatus = strings.fallbackVoiceStatus,
                modelLabel = currentSettings.ttsModel,
            )

            // Voice selection is its own section, separate from keys and
            // models: the model says which engine speaks, the voice says who.
            HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    strings.voicesSectionTitle,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    strings.voicesSectionDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AiVoicePicker(
                currentSettings, strings, ::updateSettings, fishVoices, fishVoicesLoading,
                favoriteFishVoiceIds, onToggleFavoriteFishVoice, fishLanguageSelection, onFishLanguageSelectionChange,
            )
            if (currentSettings.ttsModel.isNotBlank()) {
                cloudCacheSummary?.let { cache ->
                    Text(
                        if (cache.hasCachedAudio) {
                            "Cached cloud audio: ${cache.cachedChunkCount} chunks · ${cache.currentVoiceLabel}"
                        } else {
                            "No cached cloud audio"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (cache.hasCachedAudio) {
                        TextButton(onClick = onClearCloudTtsCache) { Text("Clear cached cloud audio") }
                    }
                }
            }
        }
    }

}

/** Maps a stored TTS model id back to a displayable option, including the
 * legacy Live model so old selections stay visible until changed. */
private fun String.toTtsOptionIfKnown(): List<ReaderAiModelOption> {
    if (isBlank()) return emptyList()
    if (this == GEMINI_CLOUD_TTS_MODEL_ID) {
        return listOf(ReaderAiModelOption("gemini", GEMINI_CLOUD_TTS_MODEL))
    }
    val provider = substringBefore(':', "")
    val name = substringAfter(':', "")
    if (provider.isBlank() || name.isBlank()) return emptyList()
    return listOf(ReaderAiModelOption(provider, name))
}

@Composable
private fun CloudTtsBackendStatusLine(
    backend: CloudTtsBackend,
    fallbackStatus: String?,
    modelLabel: String,
) {
    val (text, isError) = when (backend) {
        CloudTtsBackend.FISH_BYOK -> "Uses your Fish Audio key." to false
        CloudTtsBackend.GEMINI_BYOK -> "Uses your Gemini key." to false
        CloudTtsBackend.UNAVAILABLE -> fallbackStatus?.let { it to false } ?:
            ("Not ready: this model has no matching saved key. Save a ${if (modelLabel.startsWith("fish")) "Fish Audio" else "Gemini"} key." to true)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedAiModelSelector(
    title: String,
    description: String,
    selectedId: String,
    options: List<ReaderAiModelOption>,
    strings: SharedAiSettingsStrings,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.id == selectedId }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SharedExposedDropdownMenuField(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier.fillMaxWidth(),
        field = {
            OutlinedTextField(
                value = selected?.let { option ->
                    option.priceLabel?.let { "${option.label} · $it" } ?: option.label
                } ?: strings.noModelSelected,
                onValueChange = {},
                readOnly = true,
                label = { Text(strings.modelLabel) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        DropdownMenuItem(
            text = { Text(strings.noModelSelected) },
            onClick = { onSelected(""); expanded = false },
            trailingIcon = if (selectedId.isBlank()) ({ Icon(Icons.Default.Check, contentDescription = null) }) else null,
        )
        options.forEach { option ->
            DropdownMenuItem(
                text = { Text(option.priceLabel?.let { "${option.label} · $it" } ?: option.label) },
                onClick = { onSelected(option.id); expanded = false },
                trailingIcon = if (option.id == selected?.id) ({ Icon(Icons.Default.Check, contentDescription = null) }) else null,
            )
        }
    }
    }
}
