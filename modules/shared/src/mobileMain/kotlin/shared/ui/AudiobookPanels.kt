package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.shared.SharedAudiobook
import io.github.fpqc.doxa.shared.SharedAudiobookChapter
import io.github.fpqc.doxa.shared.effectiveChapters
import io.github.fpqc.doxa.shared.formatSharedPlaybackTime

internal enum class AudiobookPlayerPanel { COVER, CHAPTERS, BOOKMARKS }

@Composable
internal fun ColumnScope.AudiobookPanels(
    audiobook: SharedAudiobook,
    panel: AudiobookPlayerPanel,
    playerPalette: SharedCoverPalette,
    bookmarks: SharedAudiobookBookmarkControls?,
    isActive: Boolean,
    dragging: Boolean,
    duration: Long,
    displayedPosition: Long,
    currentChapterIndex: Int,
    onSeek: (Long) -> Unit,
    showCover: () -> Unit,
) {
    val coverPath = audiobook.coverPath
    val chapters = audiobook.effectiveChapters
    Box(
        Modifier.fillMaxWidth().weight(1f).padding(top = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = panel,
            transitionSpec = {
                val movingForward = targetState.ordinal > initialState.ordinal
                (fadeIn(tween(220)) + slideInHorizontally(tween(300)) { if (movingForward) it / 7 else -it / 7 }) togetherWith
                    (fadeOut(tween(160)) + slideOutHorizontally(tween(240)) { if (movingForward) -it / 7 else it / 7 })
            },
            label = "AudiobookPlayerPanel",
        ) { target ->
            when (target) {
                AudiobookPlayerPanel.COVER -> SharedPlayerHero(
                    coverPath = coverPath,
                    title = audiobook.title,
                    palette = playerPalette,
                    progress = if (duration > 0L) {
                        (displayedPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    },
                    modifier = Modifier.padding(vertical = 6.dp).aspectRatio(0.72f),
                )
                AudiobookPlayerPanel.BOOKMARKS -> if (bookmarks != null) {
                    androidx.compose.runtime.key(audiobook.bookId) {
                        AudiobookBookmarksPanel(
                            bookmarks = bookmarks,
                            positionMs = displayedPosition,
                            enabled = isActive && bookmarks.ready && !dragging,
                            onSeek = {
                                onSeek(it)
                                showCover()
                            },
                        )
                    }
                }
                AudiobookPlayerPanel.CHAPTERS -> AudiobookChaptersPanel(
                    chapters = chapters,
                    currentChapterIndex = currentChapterIndex,
                    enabled = isActive,
                    onSeekChapter = { index ->
                        chapters.getOrNull(index)?.let { onSeek(it.startMs) }
                        showCover()
                    },
                )
            }
        }
    }
}

@Composable
private fun AudiobookBookmarksPanel(
    bookmarks: SharedAudiobookBookmarkControls,
    positionMs: Long,
    enabled: Boolean,
    onSeek: (Long) -> Unit,
) {
    var addingAt by remember { mutableStateOf<Long?>(null) }
    var removingAt by remember { mutableStateOf<Long?>(null) }
    val addLabel = readerString("audiobooks_add_bookmark", "Add bookmark")
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Button(onClick = { addingAt = positionMs }, enabled = enabled) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(addLabel)
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f).testTag("AudiobookBookmarks"),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (bookmarks.ready && bookmarks.positions.isEmpty()) {
                item {
                    Text(
                        readerString("desktop_no_bookmarks_yet", "No bookmarks yet"),
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            items(bookmarks.positions.keys.toList(), key = { it }) { at ->
                val time = formatSharedPlaybackTime(at)
                val name = bookmarks.positions[at].orEmpty()
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable(enabled = enabled) { onSeek(at) }
                        .padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(time, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                    Text(name, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { removingAt = at }, enabled = enabled) {
                        Icon(Icons.Default.Delete, readerString("menu_remove_bookmark", "Remove bookmark") + " " + time)
                    }
                }
            }
        }
    }

    // Capture the instant tapped, even while playback advances during naming.
    addingAt?.let { at ->
        var name by remember(at) { mutableStateOf(bookmarks.positions[at].orEmpty()) }
        AlertDialog(
            onDismissRequest = { addingAt = null },
            title = { Text(addLabel) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(formatSharedPlaybackTime(at))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { if (it.length <= 100) name = it },
                        label = { Text(readerString("audiobooks_bookmark_name", "Name (optional)")) },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = enabled, onClick = {
                    bookmarks.add(at, name.trim())
                    addingAt = null
                }) { Text(readerString("action_save", "Save")) }
            },
            dismissButton = {
                TextButton(onClick = { addingAt = null }) { Text(readerString("action_cancel", "Cancel")) }
            },
        )
    }
    removingAt?.let { at ->
        AlertDialog(
            onDismissRequest = { removingAt = null },
            title = { Text(readerString("dialog_delete_bookmark", "Delete Bookmark?")) },
            text = { Text((formatSharedPlaybackTime(at) + " " + bookmarks.positions[at].orEmpty()).trim()) },
            confirmButton = {
                TextButton(enabled = enabled, onClick = {
                    bookmarks.remove(at)
                    removingAt = null
                }) { Text(readerString("action_delete", "Delete")) }
            },
            dismissButton = {
                TextButton(onClick = { removingAt = null }) { Text(readerString("action_cancel", "Cancel")) }
            },
        )
    }
}

@Composable
private fun AudiobookChaptersPanel(
    chapters: List<SharedAudiobookChapter>,
    currentChapterIndex: Int,
    onSeekChapter: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (chapters.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                readerString("audiobooks_no_chapters", "This audiobook contains no chapters"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("AudiobookPlayerChapterList"),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(chapters, key = { _, chapter -> chapter.chapterId }) { index, chapter ->
            val isCurrent = index == currentChapterIndex
            val containerColor by animateColorAsState(
                if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                animationSpec = tween(220),
                label = "AudiobookChapterContainerColor",
            )
            val scale by animateFloatAsState(
                if (isCurrent) 1f else 0.985f,
                animationSpec = tween(220),
                label = "AudiobookChapterScale",
            )
            Row(
                modifier = Modifier.fillMaxWidth()
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(16.dp))
                    .background(containerColor)
                    .clickable(enabled = enabled) { onSeekChapter(index) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = chapter.title,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 16.dp),
                )
                Text(
                    text = formatSharedPlaybackTime((chapter.endMs ?: chapter.startMs) - chapter.startMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (isCurrent) {
                    Icon(
                        Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp).padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun AudiobookCaption(audiobook: SharedAudiobook, headline: String) {
    val authorLine = audiobook.authors.joinToString(", ").ifBlank {
        audiobook.author?.takeIf(String::isNotBlank)
            ?: readerString("audiobooks_unknown_author", "Unknown author")
    }
    AnimatedContent(
        targetState = headline,
        transitionSpec = {
            (fadeIn(tween(SharedMotion.DurationShort4)) + slideInVertically(tween(SharedMotion.DurationMedium2)) { it / 3 }) togetherWith
                (fadeOut(tween(SharedMotion.DurationShort2)) + slideOutVertically(tween(SharedMotion.DurationShort4)) { -it / 3 })
        },
        label = "AudiobookHeadline",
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
    val caption = if (headline == audiobook.title) {
        authorLine
    } else {
        listOf(audiobook.title, authorLine).filter { it.isNotBlank() }.joinToString(" · ")
    }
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
