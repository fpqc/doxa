package io.github.fpqc.doxa.epubreader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.ui.SharedMobileEpubMediaOverlayBar

@Composable
internal fun EpubNarrationBar(
    mediaOverlaySession: io.github.fpqc.doxa.shared.reader.SharedMediaOverlaySession?,
    mediaOverlayPlaybackState: io.github.fpqc.doxa.shared.reader.SharedMediaOverlayPlaybackState,
    narrator: String?,
    showBars: Boolean,
    reduceMotion: Boolean,
    modifier: Modifier,
) {
    val session = mediaOverlaySession ?: return
    val mediaOverlayClipCount = session.clipCount
    val mediaOverlayClipIndex = mediaOverlayPlaybackState.clipIndex
    val mediaOverlayBarSubtitle = listOfNotNull(
        mediaOverlayPlaybackState.narrator?.takeIf { it.isNotBlank() },
        if (mediaOverlayClipCount > 0) "${mediaOverlayClipIndex + 1} / $mediaOverlayClipCount" else null
    ).joinToString(" · ")
    AnimatedVisibility(
        visible = mediaOverlayPlaybackState.hasBook && showBars,
        enter = if (reduceMotion) {
            androidx.compose.animation.EnterTransition.None
        } else {
            slideInVertically(animationSpec = tween(200)) { it } + fadeIn(animationSpec = tween(200))
        },
        exit = if (reduceMotion) {
            androidx.compose.animation.ExitTransition.None
        } else {
            slideOutVertically(animationSpec = tween(200)) { it } + fadeOut(animationSpec = tween(200))
        },
        modifier = modifier
    ) {
        SharedMobileEpubMediaOverlayBar(
            title = narrator?.takeIf { it.isNotBlank() } ?: stringResource(R.string.media_overlay_title),
            subtitle = mediaOverlayBarSubtitle,
            isPlaying = mediaOverlayPlaybackState.isPlaying,
            isLoading = mediaOverlayPlaybackState.isLoading,
            speed = mediaOverlayPlaybackState.speed,
            canSkipPrevious = mediaOverlayClipIndex > 0,
            canSkipNext = mediaOverlayClipCount > 0 && mediaOverlayClipIndex < mediaOverlayClipCount - 1,
            onTogglePlayPause = { session.togglePlayPause() },
            onPreviousClip = { session.previousClip() },
            onNextClip = { session.nextClip() },
            onSpeedSelected = { session.setSpeed(it) },
            onStop = { session.stop() },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
