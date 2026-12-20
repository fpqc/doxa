package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ReaderCloudTtsState
import io.github.fpqc.doxa.shared.ReaderTtsOverlaySize
import io.github.fpqc.doxa.shared.formatMicrosUsd
import io.github.fpqc.doxa.shared.formatSpendGuardCountdown
import io.github.fpqc.doxa.shared.parseSpendGuardSentinel
import io.github.fpqc.doxa.shared.spendableDisplayText
import kotlin.math.roundToInt

internal fun SharedMobileEpubLocalTtsState.icon() = when (this) {
    SharedMobileEpubLocalTtsState.IDLE -> SharedReaderIcons.TextToSpeech
    SharedMobileEpubLocalTtsState.SPEAKING -> Icons.Default.Pause
    SharedMobileEpubLocalTtsState.PAUSED -> Icons.Default.PlayArrow
}

internal fun ReaderCloudTtsState.icon() = when {
    isPlaying -> Icons.Default.Pause
    isPaused -> Icons.Default.PlayArrow
    // Android benchmark (EpubReaderControls): the idle chrome TTS entry uses
    // the same text-to-speech glyph for both engines; only play/pause swap.
    else -> SharedReaderIcons.TextToSpeech
}

@Composable
internal fun SharedMobileEpubTtsControls(
    tts: SharedMobileEpubLocalTts,
    onLocate: () -> Unit,
    onOpenSettings: () -> Unit,
    overlaySize: ReaderTtsOverlaySize = ReaderTtsOverlaySize.LARGE,
    onOverlaySizeChange: (ReaderTtsOverlaySize) -> Unit = {},
    modifier: Modifier = Modifier
) {
    // onOpenSettings is kept for callers, but the overlay itself follows the
    // Android benchmark (TtsOverlayControls has no settings gear): voice
    // settings stay reachable through the reader toolbar TTS entry, and the
    // overlay only shows while the chrome is visible.
    val progress = tts.progress
    var rate by remember(tts.speechRate) { mutableStateOf(tts.speechRate) }
    var pitch by remember(tts.speechPitch) { mutableStateOf(tts.speechPitch) }
    val totalChunks = progress.chunks.size
    val chunkIndex = progress.currentChunkIndex
    val cleanChapterTitle = remember(progress.currentChunk?.chapterTitle) {
        progress.currentChunk?.chapterTitle
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.joinToString(" - ")
            ?.takeIf { it.isNotBlank() }
    }
    val chunkLabel = remember(chunkIndex, totalChunks) {
        if (chunkIndex in 0 until totalChunks) "Part ${chunkIndex + 1}/$totalChunks" else null
    }
    val isSpeaking = tts.state == SharedMobileEpubLocalTtsState.SPEAKING
    val canSkipPrevious = chunkIndex > 0 && totalChunks > 0
    val canSkipNext = chunkIndex >= 0 && chunkIndex < totalChunks - 1
    val rawVoiceId = remember(tts.selectedVoiceIdentifier) {
        tts.selectedVoiceIdentifier
            ?.substringAfterLast(".")
            ?.substringBefore("-")
            ?.trim()
            .takeIf { !it.isNullOrBlank() }
    }
    val voiceShortName = rawVoiceId ?: readerString("label_default", "Default")
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = if (overlaySize == ReaderTtsOverlaySize.MEDIUM) 560.dp else 400.dp)
            .animateContentSize(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
    ) {
        // Android parity (TtsOverlayControls): size changes crossfade, not snap.
        AnimatedContent(
            targetState = overlaySize,
            transitionSpec = { fadeIn(animationSpec = tween(200)) togetherWith fadeOut(animationSpec = tween(200)) },
            label = "EpubTtsOverlaySize"
        ) { size ->
            when (size) {
                ReaderTtsOverlaySize.SMALL -> Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.LARGE) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowUp,
                            readerString("content_desc_expand_reading_controls", "Expand reading controls"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.MEDIUM) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowLeft,
                            readerString("content_desc_expand_reading_controls", "Expand reading controls"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SharedEpubTtsPlayButton(
                        isPlaying = isSpeaking,
                        isLoading = progress.currentChunk == null,
                        buttonSize = 36.dp,
                        filledSize = 36.dp,
                        iconSize = 20.dp,
                        ringStroke = 2.dp,
                        ringColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.5f),
                        pauseDescription = readerString("tts_pause_reading", "Pause reading"),
                        resumeDescription = readerString("tts_resume_reading", "Resume reading"),
                        onClick = { if (isSpeaking) tts.pause() else tts.resume() },
                    )
                }
                ReaderTtsOverlaySize.MEDIUM -> Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClick = onLocate)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = cleanChapterTitle ?: readerString("action_read_aloud", "Read aloud"),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val mediumSubtitle = chunkLabel
                            ?: progress.currentPositionLabel
                            ?: readerString("tts_device_voice", "Device voice")
                        if (mediumSubtitle.isNotBlank()) {
                            Text(
                                text = mediumSubtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        enabled = canSkipPrevious,
                        onClick = tts::skipPrevious,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = readerString("tts_previous_part", "Previous reading part"),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    SharedEpubTtsPlayButton(
                        isPlaying = isSpeaking,
                        isLoading = progress.currentChunk == null,
                        buttonSize = 48.dp,
                        filledSize = 44.dp,
                        iconSize = 22.dp,
                        ringStroke = 2.dp,
                        ringColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                        pauseDescription = readerString("tts_pause_reading", "Pause reading"),
                        resumeDescription = readerString("tts_resume_reading", "Resume reading"),
                        onClick = { if (isSpeaking) tts.pause() else tts.resume() },
                    )
                    IconButton(
                        enabled = canSkipNext,
                        onClick = tts::skipNext,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = readerString("tts_next_part", "Next reading part"),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                        IconButton(
                            onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.LARGE) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = readerString("content_desc_expand_reading_controls", "Expand reading controls"),
                                modifier = Modifier.size(22.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.SMALL) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowRight,
                                contentDescription = readerString("content_desc_collapse_reading_controls", "Collapse reading controls"),
                                modifier = Modifier.size(22.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                else -> Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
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
                            SharedEpubTtsChip(
                                text = readerString("tts_mode_device_native", "Device Native"),
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            SharedEpubTtsChip(
                                text = voiceShortName,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxWidth = 90.dp,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        IconButton(onClick = tts::stop, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Default.Close,
                                readerString("content_desc_stop_tts", "Stop read aloud"),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (cleanChapterTitle != null || chunkLabel != null) {
                            Text(
                                cleanChapterTitle ?: readerString("label_reading", "Reading"),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            if (chunkLabel != null) {
                                Text(
                                    chunkLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(onClick = onLocate, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    SharedReaderIcons.PinDrop,
                                    readerString("tts_locate_part", "Locate current reading part"),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.MEDIUM) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowDown,
                                    readerString("content_desc_collapse_reading_controls", "Collapse reading controls"),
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
                                    readerString("content_desc_collapse_reading_controls", "Collapse reading controls"),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                enabled = canSkipPrevious,
                                onClick = tts::skipPrevious,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipPrevious,
                                    contentDescription = readerString("tts_previous_part", "Previous reading part"),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            SharedEpubTtsPlayButton(
                                isPlaying = isSpeaking,
                                isLoading = progress.currentChunk == null,
                                buttonSize = 56.dp,
                                filledSize = 56.dp,
                                iconSize = 28.dp,
                                ringStroke = 3.dp,
                                ringColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                pauseDescription = readerString("tts_pause_reading", "Pause reading"),
                                resumeDescription = readerString("tts_resume_reading", "Resume reading"),
                                onClick = { if (isSpeaking) tts.pause() else tts.resume() },
                            )
                            IconButton(
                                enabled = canSkipNext,
                                onClick = tts::skipNext,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = readerString("tts_next_part", "Next reading part"),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SharedEpubTtsSliderBlock(
                                labelKey = "tts_speed_label",
                                labelFallback = "Speed %1\$s×",
                                value = rate,
                                range = 0.5f..3.0f,
                                resetDescription = readerString("content_desc_reset_speed", "Reset speed"),
                                onChange = { newRate ->
                                    rate = newRate
                                    tts.setSpeechParameters(newRate, pitch)
                                },
                                onReset = {
                                    rate = 1.0f
                                    tts.setSpeechParameters(1.0f, pitch)
                                },
                            )
                            SharedEpubTtsSliderBlock(
                                labelKey = "tts_pitch_label",
                                labelFallback = "Pitch %1\$s×",
                                value = pitch,
                                range = 0.5f..2.0f,
                                resetDescription = readerString("content_desc_reset_pitch", "Reset pitch"),
                                onChange = { newPitch ->
                                    pitch = newPitch
                                    tts.setSpeechParameters(rate, newPitch)
                                },
                                onReset = {
                                    pitch = 1.0f
                                    tts.setSpeechParameters(rate, 1.0f)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SharedMobileEpubCloudTtsControls(
    tts: SharedMobileEpubCloudTts,
    onLocate: () -> Unit,
    overlaySize: ReaderTtsOverlaySize = ReaderTtsOverlaySize.LARGE,
    onOverlaySizeChange: (ReaderTtsOverlaySize) -> Unit = {},
    modifier: Modifier = Modifier,
    // Android parity (TtsOverlayControls balance chip + session spend):
    // credited-cloud balance + accrued session cost. Null credits hides the
    // chip (matches the AI hub aiCredits=null badge rule); BYOK/native never
    // accrue session spend so the line stays hidden for them.
    credits: Int? = null,
    walletMicros: Long = 0L,
    walletMigrated: Boolean = false,
    isCloudSpendable: Boolean = true,
) {
    val cloudState = tts.state
    val progress = cloudState.progress
    val totalChunks = progress.chunks.size
    val chunkIndex = progress.currentChunkIndex
    val cleanChapterTitle = remember(progress.currentChunk?.chapterTitle) {
        progress.currentChunk?.chapterTitle
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.joinToString(" - ")
            ?.takeIf { it.isNotBlank() }
    }
    val chunkLabel = remember(chunkIndex, totalChunks) {
        if (chunkIndex in 0 until totalChunks) "Part ${chunkIndex + 1}/$totalChunks" else null
    }
    // Android parity (EpubReaderControls spend notices): the engine preserves
    // guard sentinels verbatim so the overlay can render countdown copy.
    val guardNotice = remember(cloudState.errorMessage) {
        parseSpendGuardSentinel(cloudState.errorMessage)
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = if (overlaySize == ReaderTtsOverlaySize.MEDIUM) 560.dp else 400.dp)
            .animateContentSize(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
    ) {
        // Android parity (TtsOverlayControls): size changes crossfade, not snap.
        AnimatedContent(
            targetState = overlaySize,
            transitionSpec = { fadeIn(animationSpec = tween(200)) togetherWith fadeOut(animationSpec = tween(200)) },
            label = "EpubCloudTtsOverlaySize"
        ) { size ->
            when (size) {
                ReaderTtsOverlaySize.SMALL -> Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.LARGE) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowUp,
                            readerString("content_desc_expand_reading_controls", "Expand reading controls"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.MEDIUM) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Default.KeyboardArrowLeft,
                            readerString("content_desc_expand_reading_controls", "Expand reading controls"),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SharedEpubTtsPlayButton(
                        isPlaying = cloudState.isPlaying,
                        isLoading = cloudState.isLoading,
                        buttonSize = 36.dp,
                        filledSize = 36.dp,
                        iconSize = 20.dp,
                        ringStroke = 2.dp,
                        ringColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.5f),
                        pauseDescription = readerString("tts_cloud_pause_reading", "Pause cloud reading"),
                        resumeDescription = readerString("tts_cloud_resume_reading", "Resume cloud reading"),
                        onClick = { if (cloudState.isPlaying) tts.pause() else tts.resume() },
                    )
                }
                ReaderTtsOverlaySize.MEDIUM -> Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClick = onLocate)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = cleanChapterTitle ?: readerString("action_read_aloud", "Read aloud"),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val mediumSubtitle = chunkLabel
                            ?: cloudState.errorMessage
                            ?: progress.currentPositionLabel
                            ?: "Cloud AI · ${cloudState.cacheSummary.currentVoiceLabel}"
                        if (mediumSubtitle.isNotBlank()) {
                            Text(
                                text = mediumSubtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (cloudState.errorMessage != null) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        onClick = tts::skipPrevious,
                        enabled = chunkIndex > 0 && totalChunks > 0 && !cloudState.isLoading,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = readerString("tts_cloud_previous_part", "Previous cloud reading part"),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    SharedEpubTtsPlayButton(
                        isPlaying = cloudState.isPlaying,
                        isLoading = cloudState.isLoading,
                        buttonSize = 48.dp,
                        filledSize = 44.dp,
                        iconSize = 22.dp,
                        ringStroke = 2.dp,
                        ringColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                        pauseDescription = readerString("tts_cloud_pause_reading", "Pause cloud reading"),
                        resumeDescription = readerString("tts_cloud_resume_reading", "Resume cloud reading"),
                        onClick = { if (cloudState.isPlaying) tts.pause() else tts.resume() },
                    )
                    IconButton(
                        onClick = tts::skipNext,
                        enabled = chunkIndex in 0 until totalChunks - 1 && !cloudState.isLoading,
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = readerString("tts_cloud_next_part", "Next cloud reading part"),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                        IconButton(
                            onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.LARGE) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowUp,
                                contentDescription = readerString("content_desc_expand_reading_controls", "Expand reading controls"),
                                modifier = Modifier.size(22.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.SMALL) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowRight,
                                contentDescription = readerString("content_desc_collapse_reading_controls", "Collapse reading controls"),
                                modifier = Modifier.size(22.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                else -> Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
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
                            SharedEpubTtsChip(
                                text = readerString("tts_mode_cloud_ai", "Cloud AI"),
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            if (isCloudSpendable && credits != null) {
                                SharedEpubTtsChip(
                                    text = spendableDisplayText(credits, walletMicros, walletMigrated),
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        IconButton(onClick = tts::stop, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Default.Close,
                                readerString("content_desc_stop_tts", "Stop read aloud"),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (guardNotice != null && isCloudSpendable) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (guardNotice.first == "RATE_LIMITED") {
                                    readerString(
                                        "tts_notice_rate_limited",
                                        "Slowing down — retrying in %1\$s…",
                                        formatSpendGuardCountdown(guardNotice.second),
                                    )
                                } else {
                                    readerString(
                                        "tts_notice_spend_limit",
                                        "Daily cap reached — resets in %1\$s",
                                        formatSpendGuardCountdown(guardNotice.second),
                                    )
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    } else if (isCloudSpendable && walletMigrated && cloudState.cloudSessionSpendMicros > 0) {
                        Text(
                            text = readerString(
                                "tts_session_spend",
                                "This session %1\$s • ~\$0.04/min",
                                formatMicrosUsd(cloudState.cloudSessionSpendMicros),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // Android parity: a single 6dp rhythm between the header,
                    // notice/spend line, chapter row, and controls — the old
                    // 8dp spacers on every branch wasted vertical space.
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (cleanChapterTitle != null || chunkLabel != null) {
                            Text(
                                cleanChapterTitle ?: readerString("label_reading", "Reading"),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            if (chunkLabel != null) {
                                Text(
                                    chunkLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(onClick = onLocate, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    SharedReaderIcons.PinDrop,
                                    readerString("tts_cloud_locate_part", "Locate cloud reading part"),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onOverlaySizeChange(ReaderTtsOverlaySize.MEDIUM) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.KeyboardArrowDown,
                                    readerString("content_desc_collapse_reading_controls", "Collapse reading controls"),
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
                                    readerString("content_desc_collapse_reading_controls", "Collapse reading controls"),
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    // No speed/pitch sliders: the cloud engine (AVAudioPlayer
                    // chunk playback) exposes no rate API, unlike the local
                    // AVSpeech engine. Android's shared overlay shows them
                    // because ExoPlayer applies speed to both paths.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(
                            onClick = tts::skipPrevious,
                            enabled = chunkIndex > 0 && totalChunks > 0 && !cloudState.isLoading,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = readerString("tts_cloud_previous_part", "Previous cloud reading part"),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        SharedEpubTtsPlayButton(
                            isPlaying = cloudState.isPlaying,
                            isLoading = cloudState.isLoading,
                            buttonSize = 56.dp,
                            filledSize = 56.dp,
                            iconSize = 28.dp,
                            ringStroke = 3.dp,
                            ringColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                            pauseDescription = readerString("tts_cloud_pause_reading", "Pause cloud reading"),
                            resumeDescription = readerString("tts_cloud_resume_reading", "Resume cloud reading"),
                            onClick = { if (cloudState.isPlaying) tts.pause() else tts.resume() },
                        )
                        IconButton(
                            onClick = tts::skipNext,
                            enabled = chunkIndex in 0 until totalChunks - 1 && !cloudState.isLoading,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = readerString("tts_cloud_next_part", "Next cloud reading part"),
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Android benchmark (TtsOverlayControls mode/voice/balance chips):
 * 8dp label chip. The voice chip caps at 90dp so a long voice name never
 * pushes the close button off the card.
 */
@Composable
private fun SharedEpubTtsChip(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    maxWidth: androidx.compose.ui.unit.Dp? = null,
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .then(if (maxWidth != null) Modifier.widthIn(max = maxWidth) else Modifier)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

/**
 * Android benchmark (TtsOverlayControls play buttons): tinted
 * FilledIconButton with a loading ring sized to the variant
 * (SMALL 36, MEDIUM 48/44, LARGE 56).
 */
@Composable
private fun SharedEpubTtsPlayButton(
    isPlaying: Boolean,
    isLoading: Boolean,
    buttonSize: androidx.compose.ui.unit.Dp,
    filledSize: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    ringStroke: androidx.compose.ui.unit.Dp,
    ringColor: androidx.compose.ui.graphics.Color,
    pauseDescription: String,
    resumeDescription: String,
    onClick: () -> Unit,
) {
    Box(modifier = Modifier.size(buttonSize), contentAlignment = Alignment.Center) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(filledSize),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                contentColor = MaterialTheme.colorScheme.primary
            )
        ) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) pauseDescription else resumeDescription,
                modifier = Modifier.size(iconSize)
            )
        }
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(buttonSize),
                color = ringColor,
                strokeWidth = ringStroke
            )
        }
    }
}

/**
 * Android benchmark (TtsOverlayControls speed/pitch blocks): value + reset
 * header with -/slider/+ stepper rows and the 2dp custom track.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SharedEpubTtsSliderBlock(
    labelKey: String,
    labelFallback: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    resetDescription: String,
    onChange: (Float) -> Unit,
    onReset: () -> Unit,
) {
    val step = { delta: Float ->
        onChange((((value * 10f).roundToInt() / 10f) + delta).coerceIn(range.start, range.endInclusive))
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                readerString(labelKey, labelFallback, ((value * 10f).roundToInt() / 10f).toString()),
                style = MaterialTheme.typography.labelMedium
            )
            IconButton(onClick = onReset, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Refresh, resetDescription, modifier = Modifier.size(16.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { step(-0.1f) }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Slider(
                value = value,
                onValueChange = onChange,
                valueRange = range,
                modifier = Modifier.weight(1f).height(20.dp),
                thumb = {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                },
                track = { sliderState ->
                    val span = sliderState.valueRange.endInclusive - sliderState.valueRange.start
                    val fraction = if (span == 0f) 0f else {
                        ((sliderState.value - sliderState.valueRange.start) / span).coerceIn(0f, 1f)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f),
                                RoundedCornerShape(1.dp)
                            ),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .height(2.dp)
                                .background(
                                    MaterialTheme.colorScheme.primary,
                                    RoundedCornerShape(1.dp)
                                )
                        )
                    }
                }
            )
            IconButton(onClick = { step(0.1f) }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
}
