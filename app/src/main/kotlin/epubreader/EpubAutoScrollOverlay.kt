package io.github.fpqc.doxa.epubreader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.shared.ReaderMotionPolicy
import io.github.fpqc.doxa.shared.ui.animatedPadding
import io.github.fpqc.doxa.shared.ui.rememberAnimatedDpState
import io.github.fpqc.doxa.shared.ui.sharedEpubOverlayPadding
import timber.log.Timber

@Composable
internal fun BoxScope.EpubAutoScrollOverlay(
    scrollSession: ReaderAutoScrollSession,
    autoScroll: EpubReaderAutoScrollSpeedState,
    motionPolicy: ReaderMotionPolicy,
    bottomChromePadding: Dp,
    bars: MutableState<Boolean>,
    musician: MutableState<Boolean>,
    navigation: EpubReaderNavigationState,
    onScrollToTop: () -> Unit,
) {
    val context = LocalContext.current
    var showBars by bars
    var isMusicianMode by musician
    var isAutoScrollCollapsed by remember { mutableStateOf(false) }
    var autoScrollUseSlider by remember { mutableStateOf(loadAutoScrollUseSlider(context)) }
    val autoScrollPadding = rememberAnimatedDpState(
        targetValue = sharedEpubOverlayPadding(bottomChromePadding, showBars),
        durationMillis = motionPolicy.durationMillis(200),
    )

    val alignmentBias by animateFloatAsState(
        targetValue = if (isAutoScrollCollapsed) 1f else 0f,
        animationSpec = tween(motionPolicy.durationMillis(200)),
        label = "AutoScrollAlignAnimation"
    )

    val isAutoScrollControlsVisible = scrollSession.active

    AnimatedVisibility(
        visible = isAutoScrollControlsVisible,
        enter = if (motionPolicy.reduceMotion) {
            androidx.compose.animation.EnterTransition.None
        } else {
            slideInVertically(animationSpec = tween(200)) { it } + fadeIn(animationSpec = tween(200))
        },
        exit = if (motionPolicy.reduceMotion) {
            androidx.compose.animation.ExitTransition.None
        } else {
            slideOutVertically(animationSpec = tween(200)) { it } + fadeOut(animationSpec = tween(200))
        },
        modifier = Modifier
            .align(BiasAlignment(alignmentBias, 1f))
            .animatedPadding(bottom = autoScrollPadding)
            .padding(horizontal = 16.dp)
    ) {
        AutoScrollControls(
            isPlaying = scrollSession.playing,
            isTempPaused = scrollSession.temporarilyPaused,
            onPlayPauseToggle = scrollSession::toggle,
            speed = autoScroll.autoScrollSpeed,
            minSpeed = autoScroll.autoScrollMinSpeed,
            maxSpeed = autoScroll.autoScrollMaxSpeed,
            onSpeedChange = autoScroll::updateSpeed,
            onMinSpeedChange = autoScroll::updateMinSpeed,
            onMaxSpeedChange = autoScroll::updateMaxSpeed,
            onClose = {
                scrollSession.stop()
                showBars = true
            },
            isCollapsed = isAutoScrollCollapsed,
            onCollapseChange = { isAutoScrollCollapsed = it },
            isMusicianMode = isMusicianMode,
            onMusicianModeToggle = {
                val newMode = !isMusicianMode
                isMusicianMode = newMode
                saveMusicianMode(context, newMode)
                if (newMode) {
                    showBars = false
                    navigation.showFormatAdjustmentBars = false
                }
                Timber.d("Musician mode toggled: $newMode")
            },
            useSlider = autoScrollUseSlider,
            onInputModeToggle = {
                autoScrollUseSlider = !autoScrollUseSlider
                saveAutoScrollUseSlider(context, autoScrollUseSlider)
            },
            isLocalMode = autoScroll.isAutoScrollLocal,
            onLocalModeToggle = autoScroll::onToggleAutoScrollMode,
            onScrollToTop = onScrollToTop,
            readerMotionPolicy = motionPolicy
        )
    }
}
