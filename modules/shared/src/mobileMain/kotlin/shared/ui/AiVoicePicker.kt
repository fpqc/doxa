package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.fpqc.doxa.shared.ReaderAiByokSettings
import io.github.fpqc.doxa.shared.ReaderCloudTtsVoices
import io.github.fpqc.doxa.shared.ReaderFishVoice

internal fun fishLanguageChoices(voices: List<ReaderFishVoice>, favorites: String, all: String): List<String> =
    listOf(favorites, all) + voices.flatMap { it.languages }.filter { it.isNotBlank() }.distinct().sorted()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiVoicePicker(
    currentSettings: ReaderAiByokSettings,
    strings: SharedAiSettingsStrings,
    updateSettings: (ReaderAiByokSettings) -> Unit,
    fishVoices: List<ReaderFishVoice> = emptyList(),
    fishVoicesLoading: Boolean = false,
    // Starred Fish voice reference ids + toggle. Null = no favorites UI.
    favoriteFishVoiceIds: Set<String> = emptySet(),
    onToggleFavoriteFishVoice: ((String) -> Unit)? = null,
    // Persisted Fish language filter selection. Null = manage internally
    // (not persisted); hosts pass their stored value + saver to persist.
    fishLanguageSelection: String? = null,
    onFishLanguageSelectionChange: ((String) -> Unit)? = null,
) {
    GeminiVoicePicker(currentSettings, updateSettings)
    if (currentSettings.ttsProvider == "fish") {
        var internalFishLanguage by remember { mutableStateOf<String?>(null) }
        // Language filter + favorites mirror the native TTS voice
        // tabs. Voices without language info are hidden under a
        // specific language filter.
        val fishFilterLanguages = remember(fishVoices, strings.favoritesLabel, strings.allLanguagesLabel) {
            fishLanguageChoices(fishVoices, strings.favoritesLabel, strings.allLanguagesLabel)
        }
        val effectiveFishLanguage =
            (fishLanguageSelection ?: internalFishLanguage).takeIf { it in fishFilterLanguages }
                ?: strings.allLanguagesLabel
        val showingFishFavorites = effectiveFishLanguage == strings.favoritesLabel
        val visibleFishVoices = remember(fishVoices, strings.allLanguagesLabel, effectiveFishLanguage, showingFishFavorites, favoriteFishVoiceIds) {
            val base = when {
                showingFishFavorites || effectiveFishLanguage == strings.allLanguagesLabel -> fishVoices
                else -> fishVoices.filter { effectiveFishLanguage in it.languages }
            }
            if (showingFishFavorites) {
                base.filter { it.referenceId in favoriteFishVoiceIds }
            } else base
        }
        FishLanguageFilter(strings, onToggleFavoriteFishVoice, onFishLanguageSelectionChange, fishFilterLanguages, effectiveFishLanguage, { internalFishLanguage = it })
        if (fishVoicesLoading) {
            Text(
                "Loading voices…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (visibleFishVoices.isNotEmpty()) {
            FishVoiceMenu(currentSettings, strings, updateSettings, fishVoices, favoriteFishVoiceIds, onToggleFavoriteFishVoice, visibleFishVoices)
        } else if (!fishVoicesLoading) {
            Text(
                when {
                    fishVoices.isEmpty() -> strings.noFishVoicesFound
                    showingFishFavorites -> strings.noFavoriteVoices
                    else -> strings.noVoicesForLanguage(effectiveFishLanguage)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = currentSettings.ttsSpeakerId,
            onValueChange = { updateSettings(currentSettings.copy(ttsSpeakerId = it)) },
            label = { Text("Voice reference ID (advanced)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GeminiVoicePicker(
    currentSettings: ReaderAiByokSettings,
    updateSettings: (ReaderAiByokSettings) -> Unit,
) {
    var ttsVoiceMenuExpanded by remember { mutableStateOf(false) }
    if (currentSettings.ttsProvider == "gemini") {
        SharedExposedDropdownMenuField(
            expanded = ttsVoiceMenuExpanded,
            onExpandedChange = { ttsVoiceMenuExpanded = it },
            modifier = Modifier.fillMaxWidth(),
            field = {
                val selectedVoice = ReaderCloudTtsVoices.firstOrNull { it.id == currentSettings.ttsSpeakerId }
                    ?: ReaderCloudTtsVoices.first()
                OutlinedTextField(
                    value = "${selectedVoice.name} · ${selectedVoice.description}",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Voice") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = ttsVoiceMenuExpanded) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            ReaderCloudTtsVoices.forEach { voice ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(voice.name)
                            Text(voice.description, style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    onClick = {
                        updateSettings(currentSettings.copy(ttsSpeakerId = voice.id))
                        ttsVoiceMenuExpanded = false
                    },
                    trailingIcon = if (voice.id == currentSettings.ttsSpeakerId) {
                        { Icon(Icons.Default.Check, contentDescription = null) }
                    } else null,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FishLanguageFilter(
    strings: SharedAiSettingsStrings,
    onToggleFavoriteFishVoice: ((String) -> Unit)?,
    onFishLanguageSelectionChange: ((String) -> Unit)?,
    fishFilterLanguages: List<String>,
    effectiveFishLanguage: String,
    onLocalChange: (String) -> Unit,
) {
    var fishLanguageMenuExpanded by remember { mutableStateOf(false) }
    if (fishFilterLanguages.size > 2 || onToggleFavoriteFishVoice != null) {
        SharedExposedDropdownMenuField(
            expanded = fishLanguageMenuExpanded,
            onExpandedChange = { fishLanguageMenuExpanded = it },
            modifier = Modifier.fillMaxWidth(),
            field = {
                OutlinedTextField(
                    value = effectiveFishLanguage,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(strings.languageFilterLabel) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fishLanguageMenuExpanded) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            fishFilterLanguages.forEach { lang ->
                DropdownMenuItem(
                    text = { Text(lang) },
                    leadingIcon = if (lang == strings.favoritesLabel) {
                        {
                            Icon(
                                Icons.Default.Star,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else null,
                    trailingIcon = if (lang == effectiveFishLanguage) {
                        { Icon(Icons.Default.Check, contentDescription = null) }
                    } else null,
                    onClick = {
                        onLocalChange(lang)
                        onFishLanguageSelectionChange?.invoke(lang)
                        fishLanguageMenuExpanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FishVoiceMenu(
    currentSettings: ReaderAiByokSettings,
    strings: SharedAiSettingsStrings,
    updateSettings: (ReaderAiByokSettings) -> Unit,
    fishVoices: List<ReaderFishVoice>,
    favoriteFishVoiceIds: Set<String>,
    onToggleFavoriteFishVoice: ((String) -> Unit)?,
    visibleFishVoices: List<ReaderFishVoice>,
) {
    var fishVoiceMenuExpanded by remember { mutableStateOf(false) }
    SharedExposedDropdownMenuField(
        expanded = fishVoiceMenuExpanded,
        onExpandedChange = { fishVoiceMenuExpanded = it },
        modifier = Modifier.fillMaxWidth(),
        field = {
            val selectedFishVoice = fishVoices.firstOrNull {
                it.referenceId == currentSettings.ttsSpeakerId || it.id == currentSettings.ttsSpeakerId
            }
            OutlinedTextField(
                value = selectedFishVoice?.let { "${it.title} · ${it.description}".trimEnd(' ', '·') }
                    ?: currentSettings.ttsSpeakerId.ifBlank { "Select a voice" },
                onValueChange = {},
                readOnly = true,
                label = { Text("Voice") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fishVoiceMenuExpanded) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
            visibleFishVoices.forEach { voice ->
                val isFavorite = voice.referenceId in favoriteFishVoiceIds
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(voice.title)
                            if (voice.description.isNotBlank()) {
                                Text(voice.description, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    },
                    leadingIcon = if (onToggleFavoriteFishVoice != null) {
                        {
                            IconButton(onClick = { onToggleFavoriteFishVoice.invoke(voice.referenceId) }) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = if (isFavorite) {
                                        strings.removeFavoriteDescription
                                    } else {
                                        strings.addFavoriteDescription
                                    },
                                    tint = if (isFavorite) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else null,
                    onClick = {
                        updateSettings(currentSettings.copy(ttsSpeakerId = voice.referenceId))
                        fishVoiceMenuExpanded = false
                    },
                    trailingIcon = if (voice.referenceId == currentSettings.ttsSpeakerId || voice.id == currentSettings.ttsSpeakerId) {
                        { Icon(Icons.Default.Check, contentDescription = null) }
                    } else null,
                )
            }
        }
}
