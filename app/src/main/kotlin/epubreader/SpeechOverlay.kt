package io.github.fpqc.doxa.epubreader

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.loadNativeVoice
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import io.github.fpqc.doxa.shared.readerTtsChunkLabel
import io.github.fpqc.doxa.shared.ui.*
import io.github.fpqc.doxa.shared.ui.rememberControlledSliderState
import io.github.fpqc.doxa.tts.GEMINI_TTS_SPEAKERS
import io.github.fpqc.doxa.tts.ReaderTtsOverlaySize
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import io.github.fpqc.doxa.tts.isFishReferenceId
import io.github.fpqc.doxa.tts.loadTtsSpeaker
import io.github.fpqc.doxa.tts.loadTtsSpeakerName
import io.github.fpqc.doxa.tts.normalizeTtsSpeakerId
import kotlin.math.roundToInt

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsOverlayControls(
    ttsController: io.github.fpqc.doxa.tts.TtsController,
    ttsState: TtsState,
    overlaySize: ReaderTtsOverlaySize,
    onOverlaySizeChange: (ReaderTtsOverlaySize) -> Unit,
    syncEnabled: Boolean = false,
    onSyncChange: ((Boolean) -> Unit)? = null,
    onTogglePlayback: () -> Unit = { if (ttsState.isPlaying) ttsController.pause() else ttsController.resume() },
    onOpenTtsSettings: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    readerMotionPolicy: ReaderMotionPolicy = ReaderMotionPolicy(),
) {
    val caption = speechCaption(ttsState)
    val dispatch = io.github.fpqc.doxa.tts.SpeechDispatch.session.value?.takeIf { it.book == ttsState.bookId }
    val canSkipPreviousChunk = !ttsState.isLoading &&
        (ttsState.currentChunkIndex > 0 || dispatch?.canExtend(-1) == true) &&
        ttsState.totalChunks > 0
    val canSkipNextChunk = !ttsState.isLoading &&
        ttsState.currentChunkIndex >= 0 &&
        (ttsState.currentChunkIndex < ttsState.totalChunks - 1 || dispatch?.canExtend(1) == true)

    val playbackButton: @Composable (Dp, Dp) -> Unit = { size, glyph ->
        val primary = MaterialTheme.colorScheme.primary
        Box(
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).size(size),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.matchParentSize().clip(CircleShape).combinedClickable(
                    role = Role.Button,
                    onClick = onTogglePlayback,
                    onLongClickLabel = stringResource(R.string.tts_toggle_page_sync),
                    onLongClick = onSyncChange?.let { toggle -> { toggle(!syncEnabled) } }
                ),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(size).background(primary.copy(alpha = 0.2f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(painterResource(if (ttsState.isPlaying) R.drawable.pause else R.drawable.play),
                        stringResource(R.string.content_desc_play_pause), Modifier.size(glyph), tint = primary)
                    if (ttsState.isLoading) CircularProgressIndicator(Modifier.size(size), color = primary, strokeWidth = 2.dp)
                }
            }
            if (syncEnabled && onSyncChange != null) {
                // Keep the badge outside the ripple clip, centered on the visual rim at 45 degrees.
                val distance = size * 0.3535534f
                Icon(painterResource(R.drawable.sync), stringResource(R.string.tts_sync_pages),
                    Modifier.offset(x = distance, y = -distance).size((size * 0.4f).coerceIn(16.dp, 20.dp))
                        .background(primary, CircleShape).padding(2.dp),
                    tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }

    val transport: @Composable (Dp, Dp) -> Unit = { size, glyph ->
        IconButton(
            enabled = canSkipPreviousChunk,
            onClick = { ttsController.skipToPreviousChunk() },
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SkipPrevious,
                contentDescription = stringResource(R.string.content_desc_tts_previous_chunk),
                modifier = Modifier.size(24.dp)
            )
        }

        playbackButton(size, glyph)

        IconButton(
            enabled = canSkipNextChunk,
            onClick = { ttsController.skipToNextChunk() },
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SkipNext,
                contentDescription = stringResource(R.string.content_desc_tts_next_chunk),
                modifier = Modifier.size(24.dp)
            )
        }
    }

    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        modifier = modifier
            .then(if (readerMotionPolicy.reduceMotion) Modifier else Modifier.animateContentSize(alignment = Alignment.BottomEnd))
    ) {
        AnimatedContent(
            targetState = overlaySize,
            contentAlignment = Alignment.BottomEnd,
            transitionSpec = {
                if (readerMotionPolicy.reduceMotion) {
                    androidx.compose.animation.EnterTransition.None togetherWith
                        androidx.compose.animation.ExitTransition.None
                } else {
                    fadeIn(tween(200)) togetherWith fadeOut(tween(200))
                }
            },
            label = "TtsOverlayUnified"
        ) { size ->
            if (size == ReaderTtsOverlaySize.SMALL || size == ReaderTtsOverlaySize.MEDIUM) {
                CompactSpeechOverlay(size, ttsState.bookTitle, caption, onOverlaySizeChange, playbackButton, transport)
            } else {
                ExpandedSpeechOverlay(
                    ttsController, ttsState, caption, onOverlaySizeChange, syncEnabled, onSyncChange,
                    onOpenTtsSettings, onClose, transport,
                )
            }
        }
    }
}

private data class SpeechCaption(val chapter: String?, val chunk: String?, val progress: Int?)

@Composable
private fun speechCaption(ttsState: TtsState): SpeechCaption {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val context = LocalContext.current
    val progressPercent = ttsState.bookProgressPercent
    val cleanChapterTitle = remember(ttsState.chapterTitle) {
        ttsState.chapterTitle
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.joinToString(" - ")
            ?.takeIf { it.isNotBlank() }
    }
    val chapterLabel = remember(configuration, ttsState.chapterIndex, ttsState.totalChapters, cleanChapterTitle) {
        val chapterNumber = ttsState.chapterIndex?.plus(1)
        val totalChapters = ttsState.totalChapters
        when {
            chapterNumber != null && totalChapters != null -> buildString {
                append(context.getString(R.string.chapter_of_chapters, chapterNumber, totalChapters))
                if (!cleanChapterTitle.isNullOrBlank()) append(": $cleanChapterTitle")
            }
            chapterNumber != null -> buildString {
                append(context.getString(R.string.chapter_number, chapterNumber))
                if (!cleanChapterTitle.isNullOrBlank()) append(": $cleanChapterTitle")
            }
            !cleanChapterTitle.isNullOrBlank() -> cleanChapterTitle
            else -> null
        }
    }
    val chunkLabel = remember(ttsState.currentChunkIndex, ttsState.totalChunks) {
        readerTtsChunkLabel(ttsState.currentChunkIndex, ttsState.totalChunks)
    }
    return SpeechCaption(chapterLabel, chunkLabel, progressPercent)
}

@Composable
private fun overlayVoice(activeMode: TtsMode, speakerId: String): String {
    val context = LocalContext.current
    val cloud = activeMode == TtsMode.CLOUD
    val prefs = remember(context, cloud) {
        context.getSharedPreferences(
            if (cloud) io.github.fpqc.doxa.tts.TTS_SETTINGS_PREFS_NAME else "reader_prefs",
            android.content.Context.MODE_PRIVATE,
        )
    }
    val defaultVoice = stringResource(R.string.label_default)
    fun readVoice(): String {
        return if (activeMode == TtsMode.CLOUD) {
            val savedName =
                // Saved at pick time; guarded by id so a stale name
                // never labels a different voice.
                if (normalizeTtsSpeakerId(loadTtsSpeaker(context)) == normalizeTtsSpeakerId(speakerId)) {
                    loadTtsSpeakerName(context)
                } else null
            GEMINI_TTS_SPEAKERS.find { it.id == speakerId }?.name
                ?: savedName
                // Last resort: short id, never a raw 32-hex wall.
                ?: if (isFishReferenceId(speakerId)) speakerId.trim().take(6) + "…" else speakerId
        } else loadNativeVoice(context)?.takeUnless { it == io.github.fpqc.doxa.tts.SERVER_DEFAULT_ALIAS }
            ?.let { io.github.fpqc.doxa.tts.deviceVoiceVariant(it, emptySet()) } ?: defaultVoice
    }

    // Highlight ticks can arrive for every word. Refresh the label only when a voice changes.
    val label = remember(prefs, speakerId, defaultVoice) { mutableStateOf(readVoice()) }
    DisposableEffect(label) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == io.github.fpqc.doxa.PREF_NATIVE_TTS_VOICE ||
                key == io.github.fpqc.doxa.tts.TTS_SPEAKER_KEY || key == io.github.fpqc.doxa.tts.TTS_SPEAKER_NAME_KEY
            ) label.value = readVoice()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return label.value
}

@Composable
private fun CompactSpeechOverlay(
    size: ReaderTtsOverlaySize,
    title: String?,
    caption: SpeechCaption,
    onOverlaySizeChange: (ReaderTtsOverlaySize) -> Unit,
    playbackButton: @Composable (Dp, Dp) -> Unit,
    transport: @Composable (Dp, Dp) -> Unit,
) {
    val (chapterLabel, chunkLabel, progressPercent) = caption
    val typography = MaterialTheme.typography
    val compactHeight = with(LocalDensity.current) {
        maxOf(64.dp, typography.labelLarge.lineHeight.toDp() + typography.labelSmall.lineHeight.toDp() + 28.dp)
    }
    val compactRow = Modifier.height(compactHeight).padding(8.dp)

    if (size == ReaderTtsOverlaySize.SMALL) {
        Row(
            modifier = compactRow,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            playbackButton(36.dp, 20.dp)
            CompactPlayerSizeButtons(size, onOverlaySizeChange)
        }
    } else if (size == ReaderTtsOverlaySize.MEDIUM) {
        val miniBarTitle = title
            ?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.action_read_aloud)
        val miniBarSubtitle = remember(chapterLabel, chunkLabel, progressPercent, miniBarTitle) {
            listOfNotNull(
                chunkLabel,
                progressPercent?.let { "$it%" },
                chapterLabel?.takeIf { it != miniBarTitle }
            ).joinToString(" - ")
        }
        Row(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().then(compactRow),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = miniBarTitle,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (miniBarSubtitle.isNotBlank()) {
                    Text(
                        text = miniBarSubtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            transport(44.dp, 22.dp)
            CompactPlayerSizeButtons(size, onOverlaySizeChange)
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun ExpandedSpeechOverlay(
    ttsController: io.github.fpqc.doxa.tts.TtsController,
    ttsState: TtsState,
    caption: SpeechCaption,
    onOverlaySizeChange: (ReaderTtsOverlaySize) -> Unit,
    syncEnabled: Boolean,
    onSyncChange: ((Boolean) -> Unit)?,
    onOpenTtsSettings: () -> Unit,
    onClose: () -> Unit,
    transport: @Composable (Dp, Dp) -> Unit,
) {
    val (chapterLabel, chunkLabel, progressPercent) = caption
    val activeMode = remember(ttsState.ttsMode) {
        TtsMode.entries.firstOrNull { it.name == ttsState.ttsMode } ?: TtsMode.CLOUD
    }
    Column(modifier = Modifier.widthIn(max = 400.dp).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        if (activeMode == TtsMode.CLOUD) {
                            stringResource(R.string.tts_mode_cloud_ai)
                        } else {
                            stringResource(R.string.tts_mode_device_native)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Surface(
                    modifier = Modifier.weight(1f, fill = false),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    val voiceName = overlayVoice(activeMode, ttsState.speakerId)

                    Text(
                        voiceName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).widthIn(max = 90.dp)
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            IconButton(onClick = onOpenTtsSettings, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Settings, stringResource(R.string.menu_tts_settings),
                    modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(
                onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.MEDIUM) },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Default.KeyboardArrowDown,
                    stringResource(R.string.content_desc_collapse),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.SMALL) },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    Icons.Default.KeyboardArrowRight,
                    stringResource(R.string.content_desc_collapse),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Close, stringResource(R.string.content_desc_stop_tts), tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
            }
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (chapterLabel != null || progressPercent != null || chunkLabel != null) {
                Text(
                    chapterLabel ?: "Reading",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Text(
                    listOfNotNull(progressPercent?.let { "$it%" }, chunkLabel).joinToString(" - "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp)
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(8.dp))

        SpeechTuningControls(ttsController, syncEnabled, onSyncChange) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                transport(56.dp, 28.dp)
            }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun SpeechTuningControls(
    ttsController: io.github.fpqc.doxa.tts.TtsController,
    syncEnabled: Boolean,
    onSyncChange: ((Boolean) -> Unit)?,
    transport: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(SETTINGS_PREFS_NAME, android.content.Context.MODE_PRIVATE) }
    val tuning = remember(prefs, ttsController) { OverlaySpeechTuning(prefs, ttsController::setPlaybackParameters) }
    DisposableEffect(tuning) {
        prefs.registerOnSharedPreferenceChangeListener(tuning)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(tuning) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        transport()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.tts_speed_short, "%.1f".format(tuning.rate)),
                    style = MaterialTheme.typography.labelMedium
                )
                IconButton(onClick = { tuning.commitRate(1f) }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Refresh, stringResource(R.string.content_desc_reset_speed), modifier = Modifier.size(16.dp))
                }
            }
            SpeechSlider(
                value = { tuning.rate },
                maximum = 3f,
                onPreview = { tuning.rate = it },
                onCommit = tuning::commitRate,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    Spacer(Modifier.height(6.dp))
    val syncLabel = stringResource(R.string.tts_sync_pages)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(144.dp), contentAlignment = Alignment.Center) {
            if (onSyncChange != null) {
                Text(syncLabel, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.clickable { onSyncChange(!syncEnabled) })
            }
        }
        Spacer(Modifier.width(12.dp))
        Row(
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.tts_pitch_short, "%.1f".format(tuning.pitch)),
                style = MaterialTheme.typography.labelMedium
            )
            IconButton(onClick = { tuning.commitPitch(1f) }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Refresh, stringResource(R.string.content_desc_reset_pitch), modifier = Modifier.size(16.dp))
            }
        }
    }
    Spacer(Modifier.height(2.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(144.dp), contentAlignment = Alignment.Center) {
            if (onSyncChange != null) {
                Switch(
                    checked = syncEnabled,
                    onCheckedChange = onSyncChange,
                    modifier = Modifier.semantics { contentDescription = syncLabel }
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        SpeechSlider(
            value = { tuning.pitch },
            maximum = 2f,
            onPreview = { tuning.pitch = it },
            onCommit = tuning::commitPitch,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeechSlider(
    value: () -> Float,
    maximum: Float,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
    modifier: Modifier,
) {
    val slider = rememberControlledSliderState(value(), 0.5f..maximum)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { onCommit(((value() * 10f).roundToInt() / 10f - 0.1f).coerceAtLeast(0.5f)) },
            modifier = Modifier.size(40.dp)
        ) {
            Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Slider(
            state = slider,
            onValueChange = onPreview,
            onValueChangeFinished = { onCommit(value()) },
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = { onCommit(((value() * 10f).roundToInt() / 10f + 0.1f).coerceAtMost(maximum)) },
            modifier = Modifier.size(40.dp)
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        }
    }
}
