package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ReaderCloudTtsState
import io.github.fpqc.doxa.shared.DEFAULT_CLOUD_TTS_SPEAKER_ID
import io.github.fpqc.doxa.shared.ReaderFishVoice
import io.github.fpqc.doxa.shared.ReaderCloudTtsVoices
import io.github.fpqc.doxa.shared.formatReaderTtsBytes

@Composable
private fun sharedMobileEpubVoiceQualityLabel(tier: SharedMobileEpubVoiceQuality): String =
    when (tier) {
        SharedMobileEpubVoiceQuality.STANDARD -> readerString("tts_voice_quality_standard", "Standard")
        SharedMobileEpubVoiceQuality.ENHANCED -> readerString("tts_voice_quality_enhanced", "Enhanced")
        SharedMobileEpubVoiceQuality.PREMIUM -> readerString("tts_voice_quality_premium", "Premium")
    }

/** One selectable cloud voice. [fishReferenceId] is null for Gemini prebuilt voices. */
private data class SharedCloudVoiceRow(
    val id: String,
    val name: String,
    val description: String,
    val fishReferenceId: String?,
    val languages: List<String> = emptyList(),
    // Free pre-generated Fish preview audio; null = synthesize on demand.
    val sampleAudioUrl: String? = null,
)

/**
 * Optional diagnostic sink for the TTS settings panels.
 *
 * The panels are shared, but "where do these lines go" is a host concern: iOS streams them into
 * its device log, Android has Timber. Defaults to dropping them.
 */
typealias SharedTtsSettingsTrace = (String) -> Unit

/**
 * Whether the TTS settings panels freeze voice selection.
 *
 * [hostVoiceChangeLocked] is the host's rule — the engine's `isVoiceSelectionLocked` unless a
 * surface says otherwise (see `SharedMobileReaderTtsSettingsSheet.voiceChangeLocked`). A cloud
 * session that is loading or playing always locks on top of it, because mid-utterance voice
 * changes are unsafe regardless of which lock rule the surface uses.
 */
internal fun sharedTtsSettingsVoiceLocked(
    hostVoiceChangeLocked: Boolean,
    cloudState: ReaderCloudTtsState?,
): Boolean = hostVoiceChangeLocked ||
    cloudState?.isLoading == true ||
    cloudState?.isPlaying == true

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedMobileReaderTtsSettingsSheet(
    tts: SharedMobileEpubLocalTts,
    onDismiss: () -> Unit,
    cloudTts: SharedMobileEpubCloudTts? = null,
    cloudTtsModeEnabled: Boolean = false,
    onCloudTtsModeChange: (Boolean) -> Unit = {},
    cloudTtsVoiceId: String = DEFAULT_CLOUD_TTS_SPEAKER_ID,
    onCloudTtsVoiceChange: (String) -> Unit = {},
    onClearCloudTtsCache: () -> Unit = {},
    // Android benchmark (AiVoicesTab): the reader sheet lists the Fish
    // catalog (credited worker or Fish BYOK) with language filter +
    // favorites, falling back to the static Gemini list only when the host
    // expects no Fish catalog (Gemini BYOK backend).
    fishVoices: List<ReaderFishVoice> = emptyList(),
    expectFishVoices: Boolean = false,
    fishVoicesLoading: Boolean = false,
    favoriteCloudVoiceIds: Set<String> = emptySet(),
    onToggleFavoriteCloudVoice: (String) -> Unit = {},
    cloudVoiceLanguage: String? = null,
    onCloudVoiceLanguageChange: (String) -> Unit = {},
    onClearCloudVoiceSamples: () -> Unit = {},
    // Listen supplies and saves its own device voice so the checkmark follows
    // its selection independently of the reader's engine.
    deviceVoiceIdentifier: String? = tts.selectedVoiceIdentifier,
    onDeviceVoiceChange: ((String?) -> Unit)? = null,
    // The reader locks any live session. Listen locks only while speaking
    // because stopping playback closes its player sheet.
    voiceChangeLocked: Boolean = tts.isVoiceSelectionLocked,
    trace: SharedTtsSettingsTrace = {},
    highlightTitle: Boolean = false,
    readingOptions: (@Composable (enabled: Boolean) -> Unit)? = null,
) {
    // A voice sample must not keep talking once the sheet is gone. Keyed on the engine instance
    // so a preview stops on close, on dismiss, and on navigation away — otherwise the sample
    // outlives the UI that started it. Deliberately `stopVoicePreview()` and not `stop()`:
    // playback is a separate concern that closing this sheet must not end.
    DisposableEffect(tts) {
        onDispose { tts.stopVoicePreview() }
    }
    // Android benchmark (TtsSettingsSheet): the engine pill drives the tab —
    // Cloud AI opens Cloud Voices, Device Native opens Device Voices.
    var selectedTtsTab by remember(cloudTtsModeEnabled) {
        mutableStateOf(if (cloudTtsModeEnabled) 0 else 1)
    }
    // Android benchmark (AndroidTtsSettings.kt:153/239/317/372/409/415): voice
    // selection and previews freeze while a session is active.
    val ttsVoiceLocked = sharedTtsSettingsVoiceLocked(voiceChangeLocked, cloudTts?.state)
    val selectDeviceVoice = onDeviceVoiceChange ?: tts::setVoice
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    SettingsSurface(onDismiss, sheetState) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (LocalSettingsPage.current) readingOptions?.invoke(!ttsVoiceLocked)
            else Text(
                readerString("tts_settings", "Text-to-Speech Settings"),
                modifier = Modifier.fillMaxWidth().highlightSetting(
                    highlightTitle, sheetState.currentValue == androidx.compose.material3.SheetValue.Expanded
                ),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            // Android benchmark: red banner while anything is playing.
            if (ttsVoiceLocked) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Stop,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.width(16.dp))
                        Text(
                            readerString(
                                "tts_stop_to_change_settings",
                                "Please stop playback to change settings.",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
            // Reserve space below the voice panel for the optional reader controls.
            val panel = if (readingOptions == null || LocalSettingsPage.current) Modifier else
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
            val cloud = cloudTts
            if (cloud == null) {
                // Android benchmark (OSS branch): device voices only, no
                // engine switcher or tabs.
                SharedTtsDeviceVoicesPanel(
                    modifier = panel,
                    tts = tts,
                    deviceModeActive = true,
                    locked = ttsVoiceLocked,
                    selectedVoiceIdentifier = deviceVoiceIdentifier,
                    onSelectVoice = selectDeviceVoice,
                    trace = trace,
                )
            } else {
                Text(
                    readerString("tts_active_engine", "Active TTS Engine"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            RoundedCornerShape(24.dp),
                        )
                        .padding(4.dp),
                ) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxHeight()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (cloudTtsModeEnabled) MaterialTheme.colorScheme.primary
                                else Color.Transparent,
                                RoundedCornerShape(20.dp),
                            )
                            .clickable(enabled = !ttsVoiceLocked) {
                                onCloudTtsModeChange(true)
                                if (selectedTtsTab == 1) selectedTtsTab = 0
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            readerString("tts_mode_cloud_ai", "Cloud AI"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (cloudTtsModeEnabled) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        modifier = Modifier.weight(1f).fillMaxHeight()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (!cloudTtsModeEnabled) MaterialTheme.colorScheme.primary
                                else Color.Transparent,
                                RoundedCornerShape(20.dp),
                            )
                            .clickable(enabled = !ttsVoiceLocked) {
                                onCloudTtsModeChange(false)
                                if (selectedTtsTab != 1) selectedTtsTab = 1
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            readerString("tts_mode_device_native", "Device Native"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (!cloudTtsModeEnabled) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                SharedTtsTabStrip(
                    selectedIndex = selectedTtsTab,
                    labels = listOfNotNull(
                        readerString("tts_tab_cloud_voices", "Cloud Voices"),
                        readerString("tts_tab_device_voices", "Device Voices"),
                        if (LocalSettingsPage.current) null else readerString("tts_tab_cloud_cache", "Cloud Cache"),
                    ),
                    onSelect = { selectedTtsTab = it },
                )
                Spacer(Modifier.height(8.dp))
                when (selectedTtsTab) {
                    0 -> SharedTtsCloudVoicesPanel(
                        modifier = panel,
                        trace = trace,
                        cloud = cloud,
                        cloudTtsVoiceId = cloudTtsVoiceId,
                        onCloudTtsVoiceChange = onCloudTtsVoiceChange,
                        fishVoices = fishVoices,
                        expectFishVoices = expectFishVoices,
                        fishVoicesLoading = fishVoicesLoading,
                        favoriteCloudVoiceIds = favoriteCloudVoiceIds,
                        onToggleFavoriteCloudVoice = onToggleFavoriteCloudVoice,
                        cloudVoiceLanguage = cloudVoiceLanguage,
                        onCloudVoiceLanguageChange = onCloudVoiceLanguageChange,
                        onClearCloudVoiceSamples = onClearCloudVoiceSamples,
                        previewSampleText = tts.previewSampleText,
                        cloudModeActive = cloudTtsModeEnabled,
                        locked = ttsVoiceLocked,
                    )
                    1 -> SharedTtsDeviceVoicesPanel(
                        modifier = panel,
                        tts = tts,
                        deviceModeActive = !cloudTtsModeEnabled,
                        locked = ttsVoiceLocked,
                        selectedVoiceIdentifier = deviceVoiceIdentifier,
                        onSelectVoice = selectDeviceVoice,
                        trace = trace,
                    )
                    else -> SharedTtsCloudCachePanel(
                        modifier = panel,
                        cloud = cloud,
                        cloudTtsVoiceId = cloudTtsVoiceId,
                        onClearCloudTtsCache = onClearCloudTtsCache,
                    )
                }
            }
            if (!LocalSettingsPage.current) readingOptions?.invoke(!ttsVoiceLocked)
        }
    }
}

/**
 * Android benchmark (`TabRow` look): three equal tabs with an indicator
 * under the selected one. Plain Row + clickable on purpose — full control
 * of padding so labels never truncate on narrow phones.
 */
@Composable
private fun SharedTtsTabStrip(
    selectedIndex: Int,
    labels: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth()) {
        labels.forEachIndexed { index, label ->
            Column(
                modifier = Modifier.weight(1f)
                    .padding(vertical = 12.dp)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selectedIndex == index) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.fillMaxWidth().height(2.dp)
                        .background(
                            if (selectedIndex == index) MaterialTheme.colorScheme.primary
                            else Color.Transparent,
                        ),
                )
            }
        }
    }
}

/**
 * Android benchmark (`TtsCacheTab`): total badge, voice filter, chapter
 * rows with chunk counts, per-chapter delete, and a full-width
 * voice-scoped clear button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedTtsCloudCachePanel(
    cloud: SharedMobileEpubCloudTts,
    cloudTtsVoiceId: String,
    onClearCloudTtsCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cacheVoices = remember(cloud.state.cacheSummary) { cloud.cachedChapterVoices() }
    var selectedCacheVoice by remember(cloudTtsVoiceId, cacheVoices) {
        mutableStateOf(
            cloudTtsVoiceId.takeIf { it in cacheVoices }
                ?: cacheVoices.firstOrNull().orEmpty()
        )
    }
    var cacheRevision by remember { mutableIntStateOf(0) }
    val cacheChapters = remember(cloud.state.cacheSummary, selectedCacheVoice, cacheRevision) {
        if (selectedCacheVoice.isBlank()) emptyList()
        else cloud.cachedChapters(selectedCacheVoice)
    }
    val cacheTotalBytes = cacheChapters.sumOf { it.sizeBytes }
    var filterMenuExpanded by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                readerString("tts_tab_cloud_cache", "Cloud Cache"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (cacheTotalBytes > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        formatReaderTtsBytes(cacheTotalBytes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
        if (cacheVoices.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxWidth()) {
                val filterInteraction = remember { MutableInteractionSource() }
                LaunchedEffect(filterInteraction) {
                    filterInteraction.interactions.collect {
                        if (it is PressInteraction.Release) filterMenuExpanded = true
                    }
                }
                OutlinedTextField(
                    value = selectedCacheVoice.ifBlank { cloudTtsVoiceId },
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(readerString("tts_voice_filter", "Voice Filter")) },
                    trailingIcon = {
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    },
                        modifier = Modifier.fillMaxWidth(),
                )
                SharedDropdownMenu(
                    expanded = filterMenuExpanded,
                    onDismissRequest = { filterMenuExpanded = false },
                ) {
                    cacheVoices.forEach { voiceId ->
                        DropdownMenuItem(
                            text = { Text(voiceId) },
                            trailingIcon = if (voiceId == selectedCacheVoice) {
                                { Icon(Icons.Default.Check, contentDescription = null) }
                            } else null,
                            onClick = {
                                selectedCacheVoice = voiceId
                                filterMenuExpanded = false
                            },
                        )
                    }
                }
            }
        }
        if (cacheChapters.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
                Text(
                    readerString(
                        "tts_no_audio_cached_for_voice",
                        "No audio cached for this voice.",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = 240.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
            ) {
                items(cacheChapters.size) { index ->
                    val chapter = cacheChapters[index]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                "${chapter.chapterTitle} " + readerQuantityString(
                                    // Android's own plural name: shared keys are Android resource
                                    // names, and this is the one the reader's cache tab used, so the
                                    // row stays translated there instead of falling back to English.
                                    "tts_cache_chunk_count_parenthetical",
                                    chapter.chunkCount,
                                    "(%1\$d chunk)",
                                    "(%1\$d chunks)",
                                    chapter.chunkCount,
                                ),
                                fontWeight = FontWeight.Medium,
                            )
                            Text(formatReaderTtsBytes(chapter.sizeBytes))
                        }
                        Box(
                            modifier = Modifier.size(48.dp)
                                .clickable {
                                    cloud.deleteCachedChapter(chapter)
                                    cacheRevision++
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = readerString("action_delete", "Delete"),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    HorizontalDivider()
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    cloud.deleteCachedVoice(selectedCacheVoice)
                    cacheRevision++
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Delete, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    readerString(
                        "tts_clear_cache_for_voice",
                        "Clear Cache for %1\$s",
                        selectedCacheVoice,
                    )
                )
            }
        }
    }
}

/**
 * Android benchmark (`AiVoicesTab`): header with Clear Samples, language
 * filter, and a bordered voice list. Fish rows key on referenceId; Gemini
 * rows stay static prebuilts. Selection/highlight only applies while the
 * cloud engine is active.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedTtsCloudVoicesPanel(
    trace: SharedTtsSettingsTrace = {},
    cloud: SharedMobileEpubCloudTts,
    cloudTtsVoiceId: String,
    onCloudTtsVoiceChange: (String) -> Unit,
    fishVoices: List<ReaderFishVoice>,
    expectFishVoices: Boolean,
    fishVoicesLoading: Boolean,
    favoriteCloudVoiceIds: Set<String>,
    onToggleFavoriteCloudVoice: (String) -> Unit,
    cloudVoiceLanguage: String?,
    onCloudVoiceLanguageChange: (String) -> Unit,
    onClearCloudVoiceSamples: () -> Unit,
    previewSampleText: String,
    cloudModeActive: Boolean,
    locked: Boolean,
    modifier: Modifier = Modifier,
) {
    val cloudVoiceRows = remember(fishVoices, expectFishVoices) {
        if (expectFishVoices) {
            fishVoices.map {
                SharedCloudVoiceRow(
                    id = it.referenceId.ifBlank { it.id },
                    name = it.title.ifBlank { it.referenceId.ifBlank { it.id } },
                    description = it.description.ifBlank { it.referenceId.ifBlank { it.id } },
                    fishReferenceId = it.referenceId.ifBlank { it.id },
                    languages = it.languages,
                    sampleAudioUrl = it.sampleAudioUrl.ifBlank { null },
                )
            }
        } else {
            ReaderCloudTtsVoices.map {
                SharedCloudVoiceRow(it.id, it.name, it.description, null, emptyList(), null)
            }
        }
    }
    val cloudFavoritesLabel = readerString("tts_favorites", "Favorites")
    val cloudAllLanguagesLabel = readerString("filter_all", "All")
    val cloudLanguageOptions = remember(cloudVoiceRows, cloudFavoritesLabel, cloudAllLanguagesLabel) {
        listOf(cloudFavoritesLabel, cloudAllLanguagesLabel) +
            cloudVoiceRows.flatMap { it.languages }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val effectiveCloudLanguage = cloudVoiceLanguage.takeIf { it in cloudLanguageOptions } ?: cloudAllLanguagesLabel
    val showingCloudFavorites = effectiveCloudLanguage == cloudFavoritesLabel
    val filteredCloudVoiceRows = remember(cloudVoiceRows, effectiveCloudLanguage, showingCloudFavorites, favoriteCloudVoiceIds) {
        val base = when {
            showingCloudFavorites || effectiveCloudLanguage == cloudAllLanguagesLabel -> cloudVoiceRows
            else -> cloudVoiceRows.filter { effectiveCloudLanguage in it.languages }
        }
        if (showingCloudFavorites) base.filter { it.id in favoriteCloudVoiceIds } else base
    }
    var languageMenuExpanded by remember { mutableStateOf(false) }
    val sampleState = cloud.voiceSampleState
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                readerString("tts_select_cloud_voice", "Select High-Quality Cloud Voice"),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            if (sampleState.cachedVoiceIds.isNotEmpty()) {
                TextButton(
                    onClick = onClearCloudVoiceSamples,
                    modifier = Modifier.heightIn(min = 24.dp),
                ) {
                    Text(
                        readerString("tts_clear_samples", "Clear Samples"),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            // Android benchmark: the whole field opens the menu — a press
            // interaction beats an arrow-only target for small trailing icons.
            OutlinedTextField(
                value = effectiveCloudLanguage,
                onValueChange = {},
                readOnly = true,
                label = { Text(readerString("tts_language_filter", "Language Filter")) },
                trailingIcon = {
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                },
                enabled = !locked,
                modifier = Modifier.fillMaxWidth(),
            )
            // Transparent click layer: a readOnly OutlinedTextField consumes the tap itself, so
            // the clickable has to sit on top of it rather than wrap it.
            if (!locked) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clickable {
                            trace(
                                "cloud.languageFilter.tap expandedBefore=$languageMenuExpanded " +
                                    "locked=$locked options=${cloudLanguageOptions.size} " +
                                    "selected=$effectiveCloudLanguage"
                            )
                            languageMenuExpanded = true
                        }
                )
            }
            SharedDropdownMenu(
                expanded = languageMenuExpanded,
                onDismissRequest = { languageMenuExpanded = false },
            ) {
                // Composed only when the popup actually renders.
                trace("cloud.languageFilter.menuComposed options=${cloudLanguageOptions.size}")
                cloudLanguageOptions.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        leadingIcon = if (option == cloudFavoritesLabel) {
                            {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else null,
                        trailingIcon = if (option == effectiveCloudLanguage) {
                            { Icon(Icons.Default.Check, contentDescription = null) }
                        } else null,
                        onClick = {
                            onCloudVoiceLanguageChange(option)
                            languageMenuExpanded = false
                        },
                    )
                }
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth()
                .heightIn(max = 300.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)),
        ) {
            if (fishVoicesLoading) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                }
            }
            if (!fishVoicesLoading && expectFishVoices && cloudVoiceRows.isEmpty()) {
                item {
                    Text(
                        readerString(
                            "tts_no_cloud_voices",
                            "No cloud voices available right now. Check your connection or API key.",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            if (!fishVoicesLoading && filteredCloudVoiceRows.isEmpty() &&
                !(expectFishVoices && cloudVoiceRows.isEmpty())
            ) {
                item {
                    Text(
                        if (showingCloudFavorites) {
                            readerString(
                                "tts_no_favorite_voices",
                                "No favorite voices yet. Tap the star on any voice to add it here.",
                            )
                        } else {
                            readerString(
                                "tts_no_voices_for_language",
                                "No voices found for this language.",
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(filteredCloudVoiceRows.size) { index ->
                val voice = filteredCloudVoiceRows[index]
                val isSelected = cloudTtsVoiceId == voice.id
                val isFavorite = voice.id in favoriteCloudVoiceIds
                // Plain Row + Box click targets on purpose: they use the
                // same foundation clickable as the working tab strip/pill.
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(
                            if (isSelected && cloudModeActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                            } else MaterialTheme.colorScheme.surface,
                        )
                        .clickable(enabled = !locked && cloudModeActive) {
                            cloud.setVoice(voice.id)
                            onCloudTtsVoiceChange(voice.id)
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.padding(start = 16.dp).size(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected && cloudModeActive) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        } else {
                            Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            voice.name,
                            fontWeight = if (isSelected && cloudModeActive) FontWeight.Bold else FontWeight.Normal,
                        )
                        Text(
                            voice.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        modifier = Modifier.size(48.dp)
                            .clickable { onToggleFavoriteCloudVoice(voice.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = readerString(
                                if (isFavorite) "tts_remove_favorite" else "tts_add_favorite",
                                if (isFavorite) "Remove from favorites" else "Add to favorites",
                            ),
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!locked) {
                        Box(
                            modifier = Modifier.size(48.dp)
                                .clickable {
                                    cloud.playOrStopVoiceSample(
                                        voice.id,
                                        fishReferenceId = voice.fishReferenceId,
                                        sampleAudioUrl = voice.sampleAudioUrl,
                                        sampleText = previewSampleText,
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                sampleState.loadingVoiceId == voice.id ->
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                sampleState.playingVoiceId == voice.id ->
                                    Icon(
                                        Icons.Default.Stop,
                                        contentDescription = readerString("tts_stop_preview", "Stop preview"),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                voice.id in sampleState.cachedVoiceIds ->
                                    Icon(
                                        Icons.Default.PlayCircle,
                                        contentDescription = readerString("tts_preview_voice", "Preview %1\$s", voice.name),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                else ->
                                    Icon(
                                        Icons.Default.PlayArrow,
                                        contentDescription = readerString("tts_preview_voice", "Preview %1\$s", voice.name),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
    }
}

/**
 * Android benchmark (`DeviceVoicesTab`): system-default card, preview-text
 * editor, language filter, and voice list. The language filter is transient
 * (Android never persists it); favorites are shared with the cloud tab.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedTtsDeviceVoicesPanel(
    tts: SharedMobileEpubLocalTts,
    deviceModeActive: Boolean,
    locked: Boolean,
    selectedVoiceIdentifier: String?,
    onSelectVoice: (String?) -> Unit,
    trace: SharedTtsSettingsTrace = {},
    modifier: Modifier = Modifier,
) {
    val allLanguagesLabel = readerString("filter_all", "All")
    val favoritesLabel = readerString("tts_favorites", "Favorites")
    var sampleDraft by remember { mutableStateOf(tts.previewSampleText) }
    var selectedLanguage by remember { mutableStateOf(allLanguagesLabel) }
    var languageMenuExpanded by remember { mutableStateOf(false) }
    val voiceLanguages = remember(tts.availableVoices, allLanguagesLabel, favoritesLabel) {
        listOf(favoritesLabel, allLanguagesLabel) +
            sharedMobileEpubVoiceLanguageOptions(tts.availableVoices, allLanguagesLabel)
                .filter { it != allLanguagesLabel }
    }
    val effectiveLanguage = selectedLanguage.takeIf { it in voiceLanguages } ?: allLanguagesLabel
    val showingFavorites = effectiveLanguage == favoritesLabel
    val favoriteIds = tts.favoriteVoiceIdentifiers
    val filteredVoices = remember(tts.availableVoices, effectiveLanguage, showingFavorites, favoriteIds) {
        val base = when {
            showingFavorites || effectiveLanguage == allLanguagesLabel -> tts.availableVoices
            else -> tts.availableVoices.filter { it.language == effectiveLanguage }
        }
        if (showingFavorites) base.filter { it.identifier in favoriteIds } else base
    }
    val systemDefaultSelected = deviceModeActive && selectedVoiceIdentifier == null
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (systemDefaultSelected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().clickable(enabled = !locked && deviceModeActive) {
                onSelectVoice(null)
            },
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Smartphone,
                    contentDescription = null,
                    tint = if (systemDefaultSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        readerString("tts_system_default_voice", "System Default Voice"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        readerString("tts_uses_device_settings", "Uses device settings"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (systemDefaultSelected) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        Text(
            readerString("tts_voice_help", "Tap a voice to read aloud with it. Play a sample to compare voices, or star a favorite. Filtering by language only changes this list."),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                readerString("tts_preview_text_label", "Voice preview text"),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            TextButton(
                onClick = {
                    tts.setPreviewSampleText("")
                    sampleDraft = tts.previewSampleText
                },
                enabled = tts.previewSampleText != SHARED_MOBILE_TTS_SAMPLE_DEFAULT ||
                    sampleDraft != SHARED_MOBILE_TTS_SAMPLE_DEFAULT,
            ) { Text(readerString("action_reset", "Reset")) }
        }
        OutlinedTextField(
            value = sampleDraft,
            onValueChange = { next ->
                sampleDraft = next.take(SHARED_MOBILE_TTS_SAMPLE_MAX_LENGTH)
                tts.setPreviewSampleText(sampleDraft)
            },
            placeholder = { Text(SHARED_MOBILE_TTS_SAMPLE_DEFAULT) },
            supportingText = { Text("${sampleDraft.length}/${SHARED_MOBILE_TTS_SAMPLE_MAX_LENGTH}") },
            minLines = 2,
            maxLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = effectiveLanguage,
                onValueChange = {},
                readOnly = true,
                label = { Text(readerString("tts_language_filter", "Language Filter")) },
                trailingIcon = {
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                },
                enabled = !locked,
                modifier = Modifier.fillMaxWidth(),
            )
            // Transparent click layer over the whole field.
            //
            // A readOnly OutlinedTextField still installs its own pointer input (focus and text
            // selection), so it consumes the tap and a `clickable` on the wrapper Box never sees
            // it — the menu silently never opened. Drawing the field non-interactively and
            // putting the clickable on top keeps the exact visuals and makes the whole field the
            // target, matching the Android benchmark behaviour.
            if (!locked) {
                Box(
                    Modifier
                        .matchParentSize()
                        .clickable {
                            trace(
                                "device.languageFilter.tap expandedBefore=$languageMenuExpanded " +
                                    "locked=$locked options=${voiceLanguages.size} " +
                                    "selected=$effectiveLanguage"
                            )
                            languageMenuExpanded = true
                        }
                )
            }
            SharedDropdownMenu(
                expanded = languageMenuExpanded,
                onDismissRequest = { languageMenuExpanded = false },
            ) {
                // Composed only when the popup actually renders. A tap with no matching
                // "menuComposed" line means the Popup is not being presented at all
                // (DropdownMenu inside a ModalBottomSheet is unreliable on iOS/CMP).
                trace("device.languageFilter.menuComposed options=${voiceLanguages.size}")
                voiceLanguages.forEach { language ->
                    DropdownMenuItem(
                        text = { Text(language) },
                        leadingIcon = if (language == favoritesLabel) {
                            {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else null,
                        trailingIcon = if (language == effectiveLanguage) {
                            { Icon(Icons.Default.Check, contentDescription = null) }
                        } else null,
                        onClick = {
                            selectedLanguage = language
                            languageMenuExpanded = false
                        },
                    )
                }
            }
        }
        if (showingFavorites && filteredVoices.isEmpty()) {
            Text(
                readerString(
                    "tts_no_favorite_voices",
                    "No favorite voices yet. Tap the star on any voice to add it here.",
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth()
                .heightIn(max = 200.dp)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
        ) {
            items(filteredVoices.size) { index ->
                val voice = filteredVoices[index]
                val isSelected = deviceModeActive && voice.identifier == selectedVoiceIdentifier
                val isFavorite = voice.identifier in favoriteIds
                // Plain Row + Box click targets on purpose: they use the
                // same foundation clickable as the working tab strip/pill.
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f)
                            else MaterialTheme.colorScheme.surface,
                        )
                        .clickable(enabled = !locked && deviceModeActive) {
                            onSelectVoice(voice.identifier)
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.padding(start = 16.dp).size(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            voice.name,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        )
                        Text(
                            sharedMobileEpubVoiceSubtitle(
                                voice,
                                sharedMobileEpubVoiceQualityLabel(voice.quality),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(
                        modifier = Modifier.size(48.dp)
                            .clickable { tts.toggleFavoriteVoice(voice.identifier) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.Star,
                            contentDescription = if (isFavorite) {
                                readerString("tts_remove_favorite", "Remove from favorites")
                            } else {
                                readerString("tts_add_favorite", "Add to favorites")
                            },
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!locked) {
                        Box(
                            modifier = Modifier.size(48.dp)
                                .clickable { tts.previewVoice(voice.identifier) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = readerString("tts_play_sample", "Play Sample"),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                }
                HorizontalDivider()
            }
        }
    }
}
