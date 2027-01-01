package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.SharedBookTtsListenState
import io.github.fpqc.doxa.shared.SharedListenAudioSource
import io.github.fpqc.doxa.shared.SharedTtsListenItem
import io.github.fpqc.doxa.shared.formatSharedSleepTimerLabel
import io.github.fpqc.doxa.shared.isOverlay

private enum class TtsPlayerPanel { COVER, CHAPTERS, TRANSCRIPT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedMobileTtsPlayerSheet(
    item: SharedTtsListenItem,
    playback: SharedBookTtsListenState,
    chapterTitles: List<String>?,
    onTogglePlayback: () -> Unit,
    onSeekChunk: (Int) -> Unit,
    onSeekChapter: (Int) -> Unit,
    onSpeedChange: (Float) -> Unit,
    onSleepTimer: (Int?) -> Unit,
    customSleepTimerMinutes: List<Int> = emptyList(),
    onCustomSleepTimerMinutesChange: (List<Int>) -> Unit = {},
    onStopPlayback: () -> Unit,
    onDismiss: () -> Unit,
    // Platform voice-settings opener (Android TtsSettingsSheet, iOS settings
    // UI). Null hides the menu entry; Listen keeps its own independent voice.
    onOpenVoiceSettings: (() -> Unit)? = null,
    listenSource: SharedListenAudioSource = SharedListenAudioSource.TTS,
    onListenSourceChange: ((SharedListenAudioSource) -> Unit)? = null,
) {
    androidx.compose.runtime.key(item.book.id) {
        var showMenu by remember { mutableStateOf(false) }
        var showSpeedDialog by remember { mutableStateOf(false) }
        var showSleepDialog by remember { mutableStateOf(false) }
        var panel by remember { mutableStateOf(TtsPlayerPanel.COVER) }
        val isActive = playback.connected && playback.bookId == item.book.id
        val hasNarration = item.hasMediaOverlayNarration
        val inOverlayMode = hasNarration && listenSource.isOverlay()

        ModalBottomSheet(
            onDismissRequest = onDismiss,
            dragHandle = null,
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxSize(),
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RectangleShape,
        ) {
            val coverPath = item.book.coverImagePath
            val sampledPalette = rememberSharedCoverPalette(coverPath)
            val playerPalette = sampledPalette ?: SharedCoverPalette(
                primary = MaterialTheme.colorScheme.primary,
                secondary = MaterialTheme.colorScheme.tertiary,
            )
            // The cover panel gets the full wash; lists and the transcript sit on a
            // quieter one so their text never competes with artwork colours.
            val backdropIntensity by animateFloatAsState(
                targetValue = if (panel == TtsPlayerPanel.COVER) 1f else 0.45f,
                animationSpec = tween(SharedMotion.DurationMedium2, easing = SharedMotion.Standard),
                label = "TtsBackdropIntensity",
            )
            Box(Modifier.fillMaxSize()) {
                SharedPlayerBackdrop(
                    coverPath = coverPath,
                    palette = playerPalette,
                    modifier = Modifier.fillMaxSize(),
                    intensity = backdropIntensity,
                )
            Column(
                Modifier.fillMaxSize().padding(horizontal = 24.dp).navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = readerString("audiobooks_collapse_player", "Collapse player"))
                    }
                    SharedPlayerCoverThumb(
                        visible = panel != TtsPlayerPanel.COVER,
                        coverPath = coverPath,
                        palette = playerPalette,
                    )
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        // The playing title is the hero headline below; repeating it
                        // here made the header compete with the artwork.
                        Text(
                            text = if (inOverlayMode) {
                                readerString("audiobooks_listening_with_narration", "Listening with Narration").uppercase()
                            } else {
                                readerString("audiobooks_listening_with_tts", "Listening with TTS").uppercase()
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = readerString("content_desc_more_options", "More options"))
                        }
                        SharedDropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            if (onOpenVoiceSettings != null && !inOverlayMode) {
                                DropdownMenuItem(
                                    text = { Text(readerString("menu_tts_voice_settings", "TTS Voice Settings")) },
                                    leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        onOpenVoiceSettings()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(readerString("audiobooks_stop_playback", "Stop playback")) },
                                leadingIcon = { Icon(Icons.Default.Close, contentDescription = null) },
                                enabled = isActive,
                                onClick = {
                                    showMenu = false
                                    onStopPlayback()
                                    onDismiss()
                                },
                            )
                        }
                    }
                }

                if (hasNarration && onListenSourceChange != null) {
                    ListenAudioSourceSwitcher(
                        selected = listenSource,
                        narrator = item.mediaOverlay.narrator,
                        onSelected = onListenSourceChange,
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    )
                }

                TtsPanels(
                    item, playback, panel, playerPalette, chapterTitles, inOverlayMode,
                    isActive, onSeekChapter,
                ) { panel = TtsPlayerPanel.COVER }
                val headline = if (isActive && !playback.chapterTitle.isNullOrBlank()) {
                    playback.chapterTitle
                } else {
                    item.title
                }
                AnimatedContent(
                    targetState = headline,
                    transitionSpec = {
                        (fadeIn(tween(SharedMotion.DurationShort4)) + slideInVertically(tween(SharedMotion.DurationMedium2)) { it / 3 }) togetherWith
                            (fadeOut(tween(SharedMotion.DurationShort2)) + slideOutVertically(tween(SharedMotion.DurationShort4)) { -it / 3 })
                    },
                    label = "TtsHeadline",
                ) { title ->
                    Text(
                        text = title,
                        modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
                // The headline is the chapter while listening, so the line under it
                // has to carry the book as well.
                val caption = if (headline == item.title) {
                    item.author
                } else {
                    listOf(item.title, item.author).filter { it.isNotBlank() }.joinToString(" · ")
                }
                if (caption.isNotBlank()) {
                    Text(
                        text = caption,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
                TtsTransport(playback, chapterTitles, isActive, inOverlayMode, onSeekChapter, onSeekChunk, onTogglePlayback)
                TtsDock(
                    playback, isActive, panel, { panel = it },
                    { showSpeedDialog = true }, { showSleepDialog = true }, onSleepTimer,
                )
                Spacer(Modifier.height(20.dp))
            }
            }
        }

        if (showSpeedDialog) {
            SharedMobileAudiobookSpeedDialog(
                currentSpeed = playback.speechRate.takeIf { it > 0f } ?: 1f,
                onSpeedSelected = onSpeedChange,
                onDismiss = { showSpeedDialog = false },
            )
        }
        if (showSleepDialog) {
            SharedMobileAudiobookSleepTimerDialog(
                customDurations = customSleepTimerMinutes,
                onCustomDurationsChange = onCustomSleepTimerMinutesChange,
                onDurationSelected = { minutes ->
                    onSleepTimer(minutes)
                    showSleepDialog = false
                },
                onCancelSleep = {
                    onSleepTimer(null)
                    showSleepDialog = false
                },
                onDismiss = { showSleepDialog = false },
            )
        }
    }
}

@Composable
private fun ColumnScope.TtsPanels(
    item: SharedTtsListenItem,
    playback: SharedBookTtsListenState,
    panel: TtsPlayerPanel,
    playerPalette: SharedCoverPalette,
    chapterTitles: List<String>?,
    inOverlayMode: Boolean,
    isActive: Boolean,
    onSeekChapter: (Int) -> Unit,
    showCover: () -> Unit,
) {
    val coverPath = item.book.coverImagePath
    val narratedChapters = item.mediaOverlay.narratedChapterIndices
    Box(Modifier.fillMaxWidth().weight(1f).padding(top = 12.dp), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = panel,
            transitionSpec = {
                val direction = targetState.ordinal - initialState.ordinal
                val movingForward = direction > 0
                (fadeIn(tween(220)) + slideInHorizontally(tween(300)) { if (movingForward) it / 7 else -it / 7 }) togetherWith
                    (fadeOut(tween(160)) + slideOutHorizontally(tween(240)) { if (movingForward) -it / 7 else it / 7 })
            },
            label = "TtsPlayerPanel",
        ) { target ->
            when (target) {
                TtsPlayerPanel.COVER -> SharedPlayerHero(
                    coverPath = coverPath,
                    title = item.title,
                    palette = playerPalette,
                    progress = playback.progressPercent,
                    // Largest 0.72 art that fits the panel: a fixed
                    // height would overflow when the phone is narrow
                    // and tall, so the ratio picks the limiting side.
                    modifier = Modifier.padding(vertical = 6.dp).aspectRatio(0.72f),
                )
                TtsPlayerPanel.CHAPTERS -> TtsChaptersPanel(
                    playback = playback,
                    chapterTitles = chapterTitles,
                    narratedChapterIndices = narratedChapters,
                    // Narration mode plays publisher audio only: chapters
                    // without it are shown but not selectable — no
                    // silent switch back to synthesis mid-session.
                    enabledChapterIndices = if (inOverlayMode) narratedChapters else null,
                    onSeekChapter = { index ->
                        if (!isActive || index != playback.chapterIndex) onSeekChapter(index)
                        showCover()
                    },
                )
                TtsPlayerPanel.TRANSCRIPT -> if (inOverlayMode) {
                    // Narration transcript is the chapter text, keyed to
                    // this sheet's book: a live session for another book
                    // must never leak its text in here. Empty (idle
                    // with no text yet, or another book's session) keeps
                    // the publisher notice.
                    if (playback.transcriptChunks.isNotEmpty()) {
                        TtsTranscriptPanel(playback = playback)
                    } else {
                        OverlayTranscriptNotice(
                            narrator = item.mediaOverlay.narrator,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    TtsTranscriptPanel(playback = playback)
                }
            }
        }
    }
}

@Composable
private fun TtsTransport(
    playback: SharedBookTtsListenState,
    chapterTitles: List<String>?,
    isActive: Boolean,
    inOverlayMode: Boolean,
    onSeekChapter: (Int) -> Unit,
    onSeekChunk: (Int) -> Unit,
    onTogglePlayback: () -> Unit,
) {
    val totalChapters = (chapterTitles?.size ?: 0).coerceAtLeast(playback.chapterCount)
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("${(playback.progressPercent * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
        if (totalChapters > 0) {
            Text(
                readerString("chapter_of_chapters", "Chapter %1\$d of %2\$d", playback.chapterIndex + 1, totalChapters),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    playback.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }

    Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { onSeekChapter(playback.chapterIndex - 1) },
            enabled = isActive && playback.chapterIndex > 0,
        ) {
            Icon(SharedReaderIcons.FastRewind, contentDescription = readerString("audiobooks_previous_chapter", "Previous chapter"), modifier = Modifier.size(30.dp))
        }
        IconButton(
            onClick = { onSeekChunk(playback.chunkIndex - 1) },
            enabled = isActive && !inOverlayMode && playback.chunkIndex > 0,
        ) {
            Icon(Icons.Default.SkipPrevious, contentDescription = readerString("audiobooks_previous_passage", "Previous spoken passage"), modifier = Modifier.size(27.dp))
        }
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, shadowElevation = 8.dp) {
            IconButton(onClick = onTogglePlayback, modifier = Modifier.size(76.dp)) {
                AnimatedPlayPauseIcon(
                    isPlaying = isActive && playback.isPlaying,
                    contentDescription = readerString(
                        if (isActive && playback.isPlaying) "content_desc_pause_tts" else "content_desc_start_tts",
                        if (isActive && playback.isPlaying) "Pause" else "Play",
                    ),
                    modifier = Modifier.size(42.dp),
                    tint = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        IconButton(
            onClick = { onSeekChunk(playback.chunkIndex + 1) },
            enabled = isActive && !inOverlayMode && playback.chunkCount > 0 && playback.chunkIndex in 0 until playback.chunkCount - 1,
        ) {
            Icon(Icons.Default.SkipNext, contentDescription = readerString("audiobooks_next_passage", "Next spoken passage"), modifier = Modifier.size(27.dp))
        }
        IconButton(
            onClick = { onSeekChapter(playback.chapterIndex + 1) },
            enabled = isActive && playback.chapterCount > 0 && playback.chapterIndex < playback.chapterCount - 1,
        ) {
            Icon(SharedReaderIcons.FastForward, contentDescription = readerString("audiobooks_next_chapter", "Next chapter"), modifier = Modifier.size(30.dp))
        }
    }

}

@Composable
private fun TtsDock(
    playback: SharedBookTtsListenState,
    isActive: Boolean,
    panel: TtsPlayerPanel,
    selectPanel: (TtsPlayerPanel) -> Unit,
    openSpeed: () -> Unit,
    openTimer: () -> Unit,
    onSleepTimer: (Int?) -> Unit,
) {
    val sleepTimerActive = playback.sleepTimerRemainingMs > 0L
    PlayerControlDock(modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp)) {
        PlayerDockAction(
            icon = SpeedIcon,
            label = audiobookSpeedLabel(playback.speechRate.takeIf { it > 0f } ?: 1f),
            selected = false,
            onClick = { openSpeed() },
        )
        PlayerDockAction(
            icon = SharedReaderIcons.Chapters,
            label = if (isActive) {
                readerString("listen_chapter_number", "Chapter %1\$d", playback.chapterIndex + 1)
            } else {
                readerString("audiobooks_chapters", "Chapters")
            },
            selected = panel == TtsPlayerPanel.CHAPTERS,
            onClick = { selectPanel(if (panel == TtsPlayerPanel.CHAPTERS) TtsPlayerPanel.COVER else TtsPlayerPanel.CHAPTERS) },
        )
        PlayerDockAction(
            icon = Icons.Default.Book,
            label = readerString("audiobooks_transcript", "Transcript"),
            selected = panel == TtsPlayerPanel.TRANSCRIPT,
            onClick = { selectPanel(if (panel == TtsPlayerPanel.TRANSCRIPT) TtsPlayerPanel.COVER else TtsPlayerPanel.TRANSCRIPT) },
        )
        PlayerDockAction(
            icon = TimerIcon,
            label = if (sleepTimerActive) {
                formatSharedSleepTimerLabel(playback.sleepTimerRemainingMs)
            } else {
                readerString("listen_timer", "Timer")
            },
            selected = sleepTimerActive,
            onClick = {
                if (sleepTimerActive) {
                    onSleepTimer(null)
                } else {
                    openTimer()
                }
            },
        )
    }
}

@Composable
private fun TtsChaptersPanel(
    playback: SharedBookTtsListenState,
    chapterTitles: List<String>?,
    onSeekChapter: (Int) -> Unit,
    modifier: Modifier = Modifier,
    narratedChapterIndices: Set<Int> = emptySet(),
    enabledChapterIndices: Set<Int>? = null,
) {
    when {
        chapterTitles == null && !playback.error.isNullOrBlank() -> {
            Box(modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                Text(
                    playback.error,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }
        }
        chapterTitles == null -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    readerString("listen_chapters_loading", "Loading chapters..."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        chapterTitles.isEmpty() -> {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    readerString("listen_no_readable_text", "This book contains no readable text"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        else -> {
            LazyColumn(
                modifier = modifier.fillMaxSize().testTag("AudiobookChapterList"),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(chapterTitles, key = { index, _ -> index }) { index, title ->
                    val isCurrent = playback.connected && playback.chapterIndex == index
                    val isEnabled = enabledChapterIndices?.contains(index) ?: true
                    val containerColor by animateColorAsState(
                        if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        animationSpec = tween(220),
                        label = "ChapterContainerColor",
                    )
                    val scale by animateFloatAsState(
                        if (isCurrent) 1f else 0.985f,
                        animationSpec = tween(220),
                        label = "ChapterScale",
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .clip(RoundedCornerShape(16.dp))
                            .background(containerColor)
                            .clickable(enabled = isEnabled) { onSeekChapter(index) }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .alpha(if (isEnabled) 1f else 0.4f),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = title,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 16.dp),
                        )
                        AnimatedContent(
                            targetState = isCurrent,
                            transitionSpec = {
                                (fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.6f)) togetherWith
                                    (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.6f))
                            },
                            label = "SelectedChapterIcon",
                        ) { selected ->
                            if (selected) Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                            else if (index in narratedChapterIndices) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = readerString("media_overlay_title", "Narration"),
                                    modifier = Modifier.size(18.dp).testTag("ListenNarratedChapter-$index"),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            } else Spacer(Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TtsTranscriptPanel(playback: SharedBookTtsListenState, modifier: Modifier = Modifier) {
    val chunks = playback.transcriptChunks
    if (chunks.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "Spoken text will appear when playback starts",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val currentLocalIndex = playback.chunkIndex - playback.transcriptStartIndex
    val listState = rememberLazyListState()
    LaunchedEffect(playback.chunkIndex, playback.transcriptStartIndex, chunks.size) {
        if (currentLocalIndex >= 0) {
            listState.animateSharedAudiobookScrollToCenter(currentLocalIndex.coerceAtMost(chunks.lastIndex))
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().testTag("AudiobookTranscript"),
        contentPadding = PaddingValues(top = 18.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(chunks, key = { index, _ -> playback.transcriptStartIndex + index }) { index, chunkText ->
            val isCurrent = index == currentLocalIndex
            val containerColor by animateColorAsState(
                if (isCurrent) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                animationSpec = tween(260),
                label = "TranscriptContainerColor",
            )
            val textColor by animateColorAsState(
                if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(260),
                label = "TranscriptTextColor",
            )
            val scale by animateFloatAsState(
                if (isCurrent) 1f else 0.985f,
                animationSpec = tween(260),
                label = "TranscriptItemScale",
            )
            Surface(
                modifier = Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale },
                shape = RoundedCornerShape(16.dp),
                color = containerColor,
                tonalElevation = if (isCurrent) 2.dp else 0.dp,
            ) {
                Text(
                    text = chunkText,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    color = textColor,
                )
            }
        }
    }
}
