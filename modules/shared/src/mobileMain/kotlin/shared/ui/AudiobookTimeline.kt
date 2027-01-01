package io.github.fpqc.doxa.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.AudiobookSeekWindow
import io.github.fpqc.doxa.shared.SharedAudiobook
import io.github.fpqc.doxa.shared.SharedAudiobookPlaybackState
import io.github.fpqc.doxa.shared.effectiveChapters
import io.github.fpqc.doxa.shared.formatSharedPlaybackTime

internal class AudiobookScrub {
    var drag by mutableStateOf<Pair<AudiobookSeekWindow, Long>?>(null)
        private set

    fun move(window: AudiobookSeekWindow, elapsed: Float) {
        val start = drag?.first ?: window
        drag = start to start.positionMs(elapsed)
    }

    fun finish(): Long? = drag?.second.also { drag = null }
}

@Composable
internal fun AudiobookTimeline(
    audiobook: SharedAudiobook,
    playback: SharedAudiobookPlaybackState,
    isActive: Boolean,
    scrub: AudiobookScrub,
    window: AudiobookSeekWindow,
    duration: Long,
    displayedPosition: Long,
    currentChapterIndex: Int,
    onSeek: (Long) -> Unit,
    onTogglePlayback: () -> Unit,
) {
    val chapters = audiobook.effectiveChapters
    val elapsed = window.elapsedMs(displayedPosition)
    Slider(
        value = elapsed.toFloat(),
        onValueChange = { scrub.move(window, it) },
        onValueChangeFinished = {
            scrub.finish()?.let(onSeek)
        },
        valueRange = 0f..window.durationMs.coerceAtLeast(1L).toFloat(),
        enabled = isActive && window.durationMs > 0L,
        modifier = Modifier.fillMaxWidth().padding(top = 14.dp).testTag("AudiobookSeekSlider"),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatSharedPlaybackTime(elapsed), style = MaterialTheme.typography.labelSmall)
        Text(
            "−${formatSharedPlaybackTime(window.durationMs - elapsed)}",
            style = MaterialTheme.typography.labelSmall,
        )
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            "${(displayedPosition.toFloat() / duration.coerceAtLeast(1L).toFloat() * 100).toInt()}%",
            style = MaterialTheme.typography.labelSmall,
        )
        if (chapters.size > 1 && currentChapterIndex >= 0) {
            Text(
                readerString(
                    "chapter_of_chapters",
                    "Chapter %1\$d of %2\$d",
                    currentChapterIndex + 1,
                    chapters.size,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                audiobook.format,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    playback.error?.takeIf { playback.bookId == null || playback.bookId == audiobook.bookId }?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp),
        )
    }

    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = { chapters.getOrNull(currentChapterIndex - 1)?.let { onSeek(it.startMs) } },
            enabled = isActive && currentChapterIndex > 0,
        ) {
            Icon(
                Icons.Default.SkipPrevious,
                contentDescription = readerString("audiobooks_previous_chapter", "Previous chapter"),
                modifier = Modifier.size(30.dp),
            )
        }
        IconButton(
            onClick = { onSeek((displayedPosition - 30_000L).coerceAtLeast(0L)) },
            enabled = isActive,
        ) {
            Icon(
                SharedReaderIcons.FastRewind,
                contentDescription = readerString("audiobooks_rewind_30_seconds", "Rewind 30 seconds"),
                modifier = Modifier.size(27.dp),
            )
        }
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, shadowElevation = 8.dp) {
            IconButton(
                onClick = { if (isActive) onTogglePlayback() },
                enabled = isActive,
                modifier = Modifier.size(76.dp),
            ) {
                AnimatedPlayPauseIcon(
                    isPlaying = isActive && playback.isPlaying,
                    contentDescription = readerString(
                        if (isActive && playback.isPlaying) "content_desc_pause_tts" else "content_desc_start_tts",
                        if (isActive && playback.isPlaying) "Pause" else "Play",
                    ),
                    modifier = Modifier.size(42.dp).testTag("SharedMobileAudiobookPlayPause"),
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        IconButton(
            onClick = { onSeek(displayedPosition + 30_000L) },
            enabled = isActive,
        ) {
            Icon(
                SharedReaderIcons.FastForward,
                contentDescription = readerString("audiobooks_forward_30_seconds", "Forward 30 seconds"),
                modifier = Modifier.size(27.dp),
            )
        }
        IconButton(
            onClick = { chapters.getOrNull(currentChapterIndex + 1)?.let { onSeek(it.startMs) } },
            enabled = isActive && currentChapterIndex < chapters.lastIndex,
        ) {
            Icon(
                Icons.Default.SkipNext,
                contentDescription = readerString("audiobooks_next_chapter", "Next chapter"),
                modifier = Modifier.size(30.dp),
            )
        }
    }
}
