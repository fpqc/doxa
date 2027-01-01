@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.ReaderMotionPolicy

/**
 * Localised labels the auto-scroll surface renders.
 *
 * The composable itself does not call `readerString` for these: the Android reader composes shared
 * surfaces without a [LocalSharedStringResolver], so a shared lookup would silently fall back to
 * English inside the reader while the rest of the app is translated. Each host supplies its own
 * table — Android passes `stringResource(...)` values, iOS and desktop use
 * [sharedMobileAutoScrollLabels].
 */
data class SharedMobileAutoScrollLabels(
    val expand: String,
    val collapse: String,
    val pause: String,
    val play: String,
    val globalSpeed: String,
    val localSpeed: String,
    val selectMode: String,
    val appliesToAllFiles: String,
    val savedForThisFile: String,
    val scrollToTop: String,
    val enableMusicianMode: String,
    val disableMusicianMode: String,
    val swapControls: String,
    val close: String,
    val min: String,
    val max: String,
    val slower: String,
    val faster: String,
)

/**
 * Prose for the auto-scroll help sheet.
 *
 * Separate from [SharedMobileAutoScrollLabels] so the compact control surface keeps its small
 * title table, while the longer explanations live in one place shared by Android, iOS and PDF.
 */
data class SharedMobileAutoScrollHelpLabels(
    val open: String,
    val title: String,
    val intro: String,
    val gotIt: String,
    val inputModeTitle: String,
    val musicianModeTitle: String,
    val expandCollapseDescription: String,
    val playPauseDescription: String,
    val speedScopeDescription: String,
    val minMaxDescription: String,
    val inputModeDescription: String,
    val speedStepDescription: String,
    val scrollToTopDescription: String,
    val musicianDescription: String,
    val closeDescription: String,
)

/** Resolver-backed labels, for hosts that provide one. */
@Composable
fun sharedMobileAutoScrollLabels(): SharedMobileAutoScrollLabels {
    return SharedMobileAutoScrollLabels(
        expand = readerString("content_desc_expand", "Expand"),
        collapse = readerString("content_desc_collapse", "Collapse"),
        pause = readerString("tooltip_tts_pause", "Pause"),
        play = readerString("content_desc_start_playback", "Play"),
        globalSpeed = readerString("auto_scroll_global_speed", "Global Speed"),
        localSpeed = readerString("auto_scroll_local_speed", "Local Speed"),
        selectMode = readerString("content_desc_select_mode", "Select Mode"),
        appliesToAllFiles = readerString("auto_scroll_applies_all_files", "Applies to all files"),
        savedForThisFile = readerString("auto_scroll_saved_for_file", "Saved for this file only"),
        scrollToTop = readerString("action_scroll_to_top", "Scroll to Top"),
        enableMusicianMode = readerString("content_desc_enable_musician_mode", "Enable Musician Mode"),
        disableMusicianMode = readerString("content_desc_disable_musician_mode", "Disable Musician Mode"),
        swapControls = readerString("content_desc_swap_controls", "Swap Controls"),
        close = readerString("action_close", "Close"),
        min = readerString("label_min", "Min"),
        max = readerString("label_max", "Max"),
        slower = readerString("content_desc_slower", "Slower"),
        faster = readerString("content_desc_faster", "Faster"),
    )
}

/** Resolver-backed help text, for hosts that provide one. */
@Composable
fun sharedMobileAutoScrollHelpLabels(): SharedMobileAutoScrollHelpLabels {
    return SharedMobileAutoScrollHelpLabels(
        open = readerString("auto_scroll_help", "Auto-scroll help"),
        title = readerString("auto_scroll_help_title", "Auto-scroll controls"),
        intro = readerString(
            "auto_scroll_help_intro",
            "Auto-scroll moves the page for you. Here is what each control does.",
        ),
        gotIt = readerString("action_got_it", "Got It!"),
        inputModeTitle = readerString("auto_scroll_help_input_mode_title", "Slider / Step buttons"),
        musicianModeTitle = readerString("auto_scroll_help_musician_title", "Musician mode"),
        expandCollapseDescription = readerString(
            "auto_scroll_help_expand_desc",
            "Folds the panel into a compact pill, or opens the full controls.",
        ),
        playPauseDescription = readerString(
            "auto_scroll_help_play_desc",
            "Starts or pauses automatic scrolling. The spinner means a short automatic pause after a chapter change.",
        ),
        speedScopeDescription = readerString(
            "auto_scroll_help_speed_scope_desc",
            "Global applies to every book. Local is saved for this book only. The check mark shows the active choice.",
        ),
        minMaxDescription = readerString(
            "auto_scroll_help_min_max_desc",
            "Sets the slowest and fastest speeds available to the slider and step buttons.",
        ),
        inputModeDescription = readerString(
            "auto_scroll_help_input_mode_desc",
            "Switches between dragging a speed slider and tapping − and +.",
        ),
        speedStepDescription = readerString(
            "auto_scroll_help_speed_step_desc",
            "Changes the speed by 0.1× per tap.",
        ),
        scrollToTopDescription = readerString(
            "auto_scroll_help_scroll_top_desc",
            "Jumps to the top of the current chapter.",
        ),
        musicianDescription = readerString(
            "auto_scroll_help_musician_desc",
            "Turns the page into large tap zones. Hold the left side for chapter start, the right side for chapter end.",
        ),
        closeDescription = readerString(
            "auto_scroll_help_close_desc",
            "Stops auto-scroll and hides these controls.",
        ),
    )
}

/** Native EPUB and PDF share one overlay and pause policy. */
@Composable
fun SharedMobileAutoScrollControls(
    labels: SharedMobileAutoScrollLabels = sharedMobileAutoScrollLabels(),
    helpLabels: SharedMobileAutoScrollHelpLabels = sharedMobileAutoScrollHelpLabels(),
    readerMotionPolicy: ReaderMotionPolicy = ReaderMotionPolicy(),
    isPlaying: Boolean,
    isTempPaused: Boolean,
    speed: Float,
    minSpeed: Float,
    maxSpeed: Float,
    isLocalMode: Boolean,
    isMusicianMode: Boolean,
    useSlider: Boolean,
    isCollapsed: Boolean,
    onPlayPause: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onMinSpeedChange: (Float) -> Unit,
    onMaxSpeedChange: (Float) -> Unit,
    /** Android keeps this optional (`onScrollToTop: (() -> Unit)?`). */
    onScrollToTop: (() -> Unit)? = null,
    onMusicianModeToggle: () -> Unit,
    onInputModeToggle: () -> Unit,
    onCollapseChange: (Boolean) -> Unit,
    onLocalModeChange: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showModeMenu by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var resumeAfterHelp by remember { mutableStateOf(false) }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        modifier = modifier
            .widthIn(max = 400.dp)
            .then(if (readerMotionPolicy.reduceMotion) Modifier else Modifier.animateContentSize())
    ) {
        AnimatedContent(
            targetState = isCollapsed,
            transitionSpec = {
                if (readerMotionPolicy.reduceMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(tween(200)) togetherWith fadeOut(tween(200))
                }
            },
            label = "AutoScrollUnified"
        ) { collapsed ->
            if (collapsed) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = { onCollapseChange(false) }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Default.ChevronLeft,
                            contentDescription = labels.expand,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AutoScrollPlayButton(true, labels, isPlaying, isTempPaused, onPlayPause)
                }
            } else {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showModeMenu = true }
                                    .padding(4.dp)
                            ) {
                                Text(
                                    text = if (isLocalMode) labels.localSpeed else labels.globalSpeed,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Icon(
                                    Icons.Default.ArrowDropDown,
                                    contentDescription = labels.selectMode,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            SharedDropdownMenu(
                                expanded = showModeMenu,
                                onDismissRequest = { showModeMenu = false }
                            ) {
                                SharedMobileAutoScrollModeMenuItem(
                                    selected = !isLocalMode,
                                    title = labels.globalSpeed,
                                    subtitle = labels.appliesToAllFiles,
                                    onSelect = { onLocalModeChange(false); showModeMenu = false }
                                )
                                HorizontalDivider()
                                SharedMobileAutoScrollModeMenuItem(
                                    selected = isLocalMode,
                                    title = labels.localSpeed,
                                    subtitle = labels.savedForThisFile,
                                    onSelect = { onLocalModeChange(true); showModeMenu = false }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = {
                                    // The sheet is modal and covers the page; scrolling on behind it is
                                    // wasted work and can advance chapters the reader cannot see. Pause even
                                    // during the post-chapter spinner: its timer would otherwise resume the
                                    // scroll behind the sheet.
                                    resumeAfterHelp = isPlaying
                                    if (resumeAfterHelp) onPlayPause()
                                    showHelp = true
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Default.Info,
                                    contentDescription = helpLabels.open,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = labels.close,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onScrollToTop != null) {
                            IconButton(onClick = onScrollToTop, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    Icons.Default.ArrowUpward,
                                    contentDescription = labels.scrollToTop,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(onClick = onMusicianModeToggle, modifier = Modifier.size(48.dp)) {
                            Icon(
                                SharedReaderIcons.MusicNote,
                                contentDescription =
                                    if (isMusicianMode) labels.disableMusicianMode else labels.enableMusicianMode,
                                modifier = Modifier.size(18.dp),
                                tint = if (isMusicianMode) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        IconButton(onClick = onInputModeToggle, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Default.SwapHoriz,
                                contentDescription = labels.swapControls,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onCollapseChange(true) }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = labels.collapse,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        AutoScrollPlayButton(false, labels, isPlaying, isTempPaused, onPlayPause)
                        AutoScrollSpeedControls(
                            labels, speed, minSpeed, maxSpeed, useSlider,
                            onSpeedChange, onMinSpeedChange, onMaxSpeedChange,
                        )
                    }
                }
            }
        }
    }

    if (showHelp) {
        SharedMobileAutoScrollHelpSheet(
            labels = labels,
            helpLabels = helpLabels,
            onDismiss = {
                showHelp = false
                val shouldResume = resumeAfterHelp
                resumeAfterHelp = false
                if (shouldResumeAutoScroll(shouldResume, isPlaying)) onPlayPause()
            }
        )
    }
}

internal fun shouldResumeAutoScroll(pausedForHelp: Boolean, playing: Boolean) = pausedForHelp && !playing

@Composable
private fun AutoScrollPlayButton(
    compact: Boolean,
    labels: SharedMobileAutoScrollLabels,
    isPlaying: Boolean,
    isTempPaused: Boolean,
    onPlayPause: () -> Unit,
) {
    val size = if (compact) 36.dp else 48.dp
    val playPauseDescription = if (isPlaying) labels.pause else labels.play
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        FilledIconButton(
            onClick = onPlayPause,
            modifier = Modifier.size(size),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                contentColor = MaterialTheme.colorScheme.primary
            )
        ) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = playPauseDescription,
                modifier = Modifier.size(if (compact) 20.dp else 24.dp)
            )
        }
        if (isTempPaused && isPlaying) {
            CircularProgressIndicator(
                modifier = Modifier.size(size),
                color = (if (compact) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary).copy(alpha = 0.5f),
                strokeWidth = if (compact) 2.dp else 3.dp
            )
        }
    }
}

@Composable
private fun SharedMobileAutoScrollModeMenuItem(
    selected: Boolean,
    title: String,
    subtitle: String,
    onSelect: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Column {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        onClick = onSelect,
        // Android benchmark (AutoScrollControls mode menu): the trailing check is decorative,
        // so it carries no content description — the item's title and subtitle already state which
        // mode is active, and an extra "Enabled" node only adds a second announcement.
        trailingIcon = {
            if (selected) Icon(Icons.Default.Check, contentDescription = null)
        }
    )
}
