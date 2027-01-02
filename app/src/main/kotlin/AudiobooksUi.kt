package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.forListenSheet
import io.github.fpqc.doxa.data.toSharedAudiobook
import io.github.fpqc.doxa.shared.chapterAt
import io.github.fpqc.doxa.shared.effectiveDurationMs
import io.github.fpqc.doxa.shared.effectiveParts
import io.github.fpqc.doxa.shared.isOverlay
import io.github.fpqc.doxa.shared.progressFraction
import io.github.fpqc.doxa.shared.toPlaybackRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import coil3.compose.AsyncImage
import io.github.fpqc.doxa.data.localChapterFallback
import io.github.fpqc.doxa.audiobook.AudiobookController
import io.github.fpqc.doxa.audiobook.rememberAudiobookBookmarks
import io.github.fpqc.doxa.shared.ui.SharedAudiobookBookmarkControls
import io.github.fpqc.doxa.audiobook.AudiobookPlaybackRequest
import io.github.fpqc.doxa.audiobook.BookTtsAudiobookController
import io.github.fpqc.doxa.audiobook.BookTtsListeningProgressEntity
import io.github.fpqc.doxa.tts.loadListenNativeVoice
import io.github.fpqc.doxa.tts.loadListenTtsMode
import io.github.fpqc.doxa.tts.loadListenTtsSpeaker
import io.github.fpqc.doxa.tts.saveListenNativeVoice
import io.github.fpqc.doxa.tts.saveListenTtsMode
import io.github.fpqc.doxa.tts.saveListenTtsSpeaker
import io.github.fpqc.doxa.tts.saveListenTtsSpeakerName
import io.github.fpqc.doxa.data.AudiobookWithParts
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epubreader.loadTtsPitch
import io.github.fpqc.doxa.epubreader.loadTtsSpeechRate

internal data class AudiobookUiItem(
    val id: String,
    val title: String,
    val author: String,
    val narrator: String,
    val chapter: String,
    val progress: Float,
    val remaining: String,
    val isTts: Boolean = false,
    val playbackRequest: AudiobookPlaybackRequest? = null,
    val coverPath: String? = playbackRequest?.coverPath,
    val sourceBook: RecentFileItem? = null,
    val autoStart: Boolean = false,
    val addedAt: Long = 0L,
    val lastListenedAt: Long = 0L,
    val sharedAudiobook: io.github.fpqc.doxa.shared.SharedAudiobook? = null,
)

internal fun RecentFileItem.toTtsAudiobookUiItem(
    progress: BookTtsListeningProgressEntity? = null
) = AudiobookUiItem(
    id = "tts-$bookId",
    title = title ?: displayName.substringBeforeLast('.'),
    author = author ?: "Unknown author",
    narrator = "Text-to-speech",
    chapter = progress?.let { "Chapter ${it.chapterIndex + 1}" }
        ?: if ((progressPercentage ?: 0f) > 0f) {
            "Continue from your reading position"
        } else {
            "Start listening"
        },
    progress = ((progress?.progressPercent ?: 0f) / 100f)
        .coerceIn(0f, 1f),
    remaining = "Generated as you listen",
    isTts = true,
    coverPath = coverImagePath,
    sourceBook = this,
    addedAt = dateAddedTimestamp.takeIf { it > 0L } ?: timestamp,
    lastListenedAt = progress?.updatedAt ?: 0L
)

/**
 * Everything a Listen voice pick can change, as one comparable key.
 *
 * The voice sheet's tabs have no uniform change callback (the device tab
 * saves through its own prefs), so the sheet snapshots this on open and
 * restarts the session on dismiss only when it moved — one restart for any
 * number of picks, and none for a peek.
 */
internal fun listenVoicePickKey(context: android.content.Context): String =
    listOf(
        loadListenTtsMode(context).name,
        loadListenTtsSpeaker(context),
        loadListenNativeVoice(context),
    ).joinToString("\u001F")

internal fun AudiobookWithParts.toUiItem(): AudiobookUiItem {
    val model = toSharedAudiobook()
    val progress = model.progressFraction
    val remainingMs = (model.effectiveDurationMs - model.positionMs).coerceAtLeast(0L)
    val minutes = remainingMs / 60_000L

    val remaining = when {
        model.effectiveDurationMs <= 0L -> "Duration unavailable"
        minutes >= 60L -> "${minutes / 60} hr ${minutes % 60} min"
        else -> "$minutes min"
    }
    val chapter = model.chapterAt(model.positionMs)?.title
        ?: model.effectiveParts.takeIf { it.size > 1 }?.let { "${it.size} parts" }
        ?: model.format

    return AudiobookUiItem(
        id = model.bookId,
        title = model.title,
        author = model.author ?: "Unknown author",
        narrator = model.narrator ?: model.author ?: "Unknown narrator",
        chapter = chapter,
        progress = progress,
        remaining = remaining,
        playbackRequest = model.toPlaybackRequest(),
        coverPath = model.coverPath,
        addedAt = model.addedAt,
        lastListenedAt = model.lastListenedAt,
        sharedAudiobook = model,
    )
}

@Composable
internal fun AudiobooksLibrarySection(
    modifier: Modifier,
    audiobooks: List<AudiobookWithParts>,
    libraryBooks: List<RecentFileItem>,
    ttsProgress: List<BookTtsListeningProgressEntity>,
    playback: io.github.fpqc.doxa.shared.SharedAudiobookPlaybackState,
    ttsPlayback: io.github.fpqc.doxa.shared.SharedBookTtsListenState,
    activeItemId: String?,
    onPlayAudiobookClick: (AudiobookUiItem) -> Unit,
    onListenWithTtsClick: (RecentFileItem) -> Unit,
    onAddAudiobookClick: () -> Unit,
    onPlayTtsClick: (RecentFileItem) -> Unit = onListenWithTtsClick,
) {
    val adapterLibraryBooksById = remember(libraryBooks) { libraryBooks.associateBy(RecentFileItem::bookId) }
    val sharedAudiobooks = remember(audiobooks) {
        audiobooks.map(AudiobookWithParts::toSharedAudiobook)
    }
    val sharedTtsItems = remember(libraryBooks, ttsProgress) {
        io.github.fpqc.doxa.shared.buildSharedTtsListenItems(
            books = libraryBooks.map(RecentFileItem::toSharedBookItem),
            progress = ttsProgress.map { progress ->
                io.github.fpqc.doxa.shared.SharedBookTtsListeningProgress(
                    bookId = progress.bookId,
                    chapterIndex = progress.chapterIndex,
                    chunkIndex = progress.chunkIndex,
                    sourceCfi = progress.sourceCfi,
                    sourceOffset = progress.sourceOffset,
                    progressPercent = progress.progressPercent,
                    speechRate = progress.speechRate,
                    pitch = progress.pitch,
                    voiceId = progress.voiceId,
                    completed = progress.completed,
                    updatedAt = progress.updatedAt,
                )
            },
        )
    }

    io.github.fpqc.doxa.shared.ui.SharedMobileAudiobooksSection(
        audiobooks = sharedAudiobooks,
        playback = playback,
        ttsItems = sharedTtsItems,
        ttsPlayback = ttsPlayback,
        onPlayAudiobook = { sharedBook ->
            audiobooks.firstOrNull { it.audiobook.bookId == sharedBook.bookId }
                ?.toUiItem()
                ?.let(onPlayAudiobookClick)
        },
        onOpenTtsPlayer = { item, _ ->
            adapterLibraryBooksById[item.book.id]?.let(onListenWithTtsClick)
        },
        onPlayTtsPlayer = { item ->
            adapterLibraryBooksById[item.book.id]?.let(onPlayTtsClick)
        },
        onAddAudiobook = onAddAudiobookClick,
        modifier = modifier,
    )
}

@Composable private fun MockAudioCover(item: AudiobookUiItem, modifier: Modifier) {
    val coverPath = item.coverPath
    if (coverPath != null) {
        AsyncImage(
            model = coverPath,
            contentDescription = item.title,
            modifier = modifier.clip(RoundedCornerShape(18.dp)),
            contentScale = ContentScale.Crop
        )
        return
    }
    val colors = if (item.isTts) listOf(Color(0xFF34495E), Color(0xFF6C5CE7)) else listOf(Color(0xFF6D4C41), Color(0xFFD7A86E))
    Box(modifier.clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(colors)).padding(12.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(34.dp), tint = Color.White.copy(alpha = .9f))
            Text(item.title, Modifier.padding(top = 8.dp), color = Color.White, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AudiobookAddSheet(
    onChooseFiles: () -> Unit,
    onChooseFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    io.github.fpqc.doxa.shared.ui.SharedMobileAudiobookAddSheet(
        onChooseFiles = onChooseFiles,
        onChooseFolder = onChooseFolder,
        onDismiss = onDismiss,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun AudiobookPlayerSheet(
    item: AudiobookUiItem,
    onDismiss: () -> Unit,
    controller: AudiobookController,
    listenTtsController: BookTtsAudiobookController,
) {
    if (item.isTts) {
        BookTtsPlayerSheet(item, onDismiss, listenTtsController)
        return
    }
    val context = LocalContext.current
    var customSleepTimers by remember(context) { mutableStateOf(loadCustomSleepTimerMinutes(context)) }
    val playback by controller.state.collectAsStateWithLifecycle()
    val request = item.playbackRequest ?: return
    // Only a library tap starts imported audio. Expanding or recreating
    // this sheet must not issue another command against the active player.
    val storedBook = remember(item) {
        item.sharedAudiobook ?: io.github.fpqc.doxa.shared.SharedAudiobook(
            bookId = item.id,
            filePath = request.filePath,
            format = item.chapter,
            title = item.title,
            author = item.author,
            album = request.album,
            narrator = item.narrator,
            durationMs = request.durationMs,
            positionMs = request.positionMs,
            playbackSpeed = request.speed,
            coverPath = item.coverPath,
            addedAt = item.addedAt,
            lastListenedAt = item.lastListenedAt,
            parts = request.parts,
            chapters = request.chapters,
        )
    }
    val bookmarks = rememberAudiobookBookmarks(item.id, storedBook.effectiveParts)
    var sharedAudiobook by remember(storedBook) { mutableStateOf(storedBook) }
    LaunchedEffect(storedBook) {
        val chapters = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            storedBook.localChapterFallback()
        }
        if (chapters.isNotEmpty()) sharedAudiobook = storedBook.copy(chapters = chapters)
    }
    io.github.fpqc.doxa.shared.ui.SharedMobileAudiobookPlayerSheet(
        bookmarks = SharedAudiobookBookmarkControls(
            positions = bookmarks.positions,
            ready = bookmarks.ready,
            add = bookmarks::add,
            remove = bookmarks::remove,
        ),
        audiobook = sharedAudiobook,
        playback = playback,
        onTogglePlayback = controller::togglePlay,
        onSeek = controller::seekTo,
        onSpeedChange = controller::setSpeed,
        onSleepTimer = { minutes ->
            if (minutes == null) controller.toggleSleepTimer() else controller.toggleSleepTimer(minutes)
        },
        customSleepTimerMinutes = customSleepTimers,
        onCustomSleepTimerMinutesChange = { updated ->
            customSleepTimers = updated
            saveCustomSleepTimerMinutes(context, updated)
        },
        onStopPlayback = controller::stop,
        onDismiss = onDismiss,
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookTtsPlayerSheet(
    item: AudiobookUiItem,
    onDismiss: () -> Unit,
    listenTtsController: BookTtsAudiobookController? = null,
) {
    val context = LocalContext.current
    var customSleepTimers by remember(context) { mutableStateOf(loadCustomSleepTimerMinutes(context)) }
    val sourceBook = item.sourceBook ?: return
    // Only a standalone notification sheet owns its controller. Shared playback survives dismissal.
    val controller = listenTtsController ?: remember(sourceBook.bookId) {
        BookTtsAudiobookController(context)
    }
    val ownsController = listenTtsController == null
    val preparation by controller.uiState.collectAsStateWithLifecycle()
    val prepared = if (preparation.book?.bookId?.let { it != sourceBook.bookId } == true) {
        io.github.fpqc.doxa.audiobook.BookTtsAudiobookUiState(loading = true)
    } else preparation
    val live by controller.listenPlaybackState.collectAsStateWithLifecycle()
    val playback = live.forListenSheet(sourceBook.bookId)
    val overlayInfo by controller.overlayInfo.collectAsStateWithLifecycle()
    val listenSource by controller.listenSource.collectAsStateWithLifecycle()
    val overlaySpeed by controller.overlaySpeed.collectAsStateWithLifecycle()
    val inOverlayMode = listenSource.isOverlay() && overlayInfo.hasNarration
    // Listen voice is independent from the Reader voice: bound to the Listen
    // prefs, with the full Reader sheet feature set (cloud/device/cache tabs).
    var showListenVoiceSettings by remember(sourceBook.bookId) { mutableStateOf(false) }
    var listenMode by remember(context) { mutableStateOf(loadListenTtsMode(context)) }
    var listenSpeaker by remember(context) { mutableStateOf(loadListenTtsSpeaker(context)) }
    // Listen applies its independent voice choice when the picker closes.
    var adapterRate by remember(sourceBook.bookId) { mutableFloatStateOf(prepared.savedProgress?.speechRate ?: loadTtsSpeechRate(context)) }
    var adapterPitch by remember(sourceBook.bookId) { mutableFloatStateOf(prepared.savedProgress?.pitch ?: loadTtsPitch(context)) }
    val sharedItem = remember(sourceBook, prepared.savedProgress, overlayInfo) {
        io.github.fpqc.doxa.shared.SharedTtsListenItem(
            book = sourceBook.toSharedBookItem(),
            progress = prepared.savedProgress?.let { progress ->
                io.github.fpqc.doxa.shared.SharedBookTtsListeningProgress(
                    bookId = progress.bookId,
                    chapterIndex = progress.chapterIndex,
                    chunkIndex = progress.chunkIndex,
                    sourceCfi = progress.sourceCfi,
                    sourceOffset = progress.sourceOffset,
                    progressPercent = progress.progressPercent,
                    speechRate = progress.speechRate,
                    pitch = progress.pitch,
                    voiceId = progress.voiceId,
                    completed = progress.completed,
                    updatedAt = progress.updatedAt,
                )
            },
            mediaOverlay = io.github.fpqc.doxa.shared.SharedListenMediaOverlayInfo(
                hasNarration = overlayInfo.hasNarration,
                narrator = overlayInfo.narrator,
                narratedChapterIndices = overlayInfo.narratedChapterIndices,
            ),
        )
    }
    val isThisBookActive = playback.connected && playback.bookId == sourceBook.bookId
    DisposableEffect(controller, sourceBook.bookId) {
        val preparation = controller.connect(sourceBook.bookId, item.autoStart)
        onDispose { preparation.cancel() }
    }
    LaunchedEffect(sourceBook.bookId, prepared.savedProgress?.updatedAt) {
        prepared.savedProgress?.let { progress ->
            adapterRate = progress.speechRate
            adapterPitch = progress.pitch
        }
    }
    val adapterChapterIndex = if (isThisBookActive) playback.chapterIndex else prepared.savedProgress?.chapterIndex ?: 0
    val adapterChapterTitle = prepared.book?.chapters?.getOrNull(adapterChapterIndex)?.title ?: item.chapter
    io.github.fpqc.doxa.shared.ui.SharedMobileTtsPlayerSheet(
        item = sharedItem,
        playback = playback.copy(
            speechRate = if (inOverlayMode) overlaySpeed else adapterRate,
            pitch = adapterPitch,
            chapterIndex = adapterChapterIndex,
            chapterCount = prepared.book?.chapters?.size ?: playback.chapterCount,
            chapterTitle = adapterChapterTitle,
            progressPercent = if (isThisBookActive) playback.progressPercent else item.progress,
            error = playback.error ?: prepared.error,
        ),
        chapterTitles = prepared.book?.chapters?.map { it.title },
        onTogglePlayback = { controller.toggleListenPlayback(sourceBook.bookId) },
        onSeekChunk = { target ->
            if (target < playback.chunkIndex) controller.previousChunk() else controller.nextChunk()
        },
        onSeekChapter = { target -> controller.seekListenChapter(sourceBook.bookId, target) },
        onSpeedChange = { selectedSpeed ->
            if (!inOverlayMode) adapterRate = selectedSpeed
            controller.setListenSpeed(selectedSpeed)
        },
        onSleepTimer = { minutes -> controller.startSleepTimer(minutes ?: 0) },
        customSleepTimerMinutes = customSleepTimers,
        onCustomSleepTimerMinutesChange = { updated ->
            customSleepTimers = updated
            saveCustomSleepTimerMinutes(context, updated)
        },
        onStopPlayback = controller::stop,
        onDismiss = onDismiss,
        onOpenVoiceSettings = { showListenVoiceSettings = true },
        listenSource = listenSource,
        onListenSourceChange = { source -> controller.selectListenSource(source) },
    )
    DisposableEffect(controller) {
        onDispose { if (ownsController) controller.release() }
    }

    // Voice picks across every tab (engine, cloud speaker, device voice)
    // funnel through one restart: the service applies voice/mode only at
    // session start, so a single stop-chained restart on dismiss both covers
    // tabs with no change callback and avoids a restart per tap.
    var voicePickBaseline by remember { mutableStateOf("") }
    LaunchedEffect(showListenVoiceSettings) {
        if (showListenVoiceSettings) voicePickBaseline = listenVoicePickKey(context)
    }
    if (showListenVoiceSettings) {
        TtsSettingsSheet(
            isVisible = true,
            onDismiss = {
                showListenVoiceSettings = false
                // Re-read in case the device-voice tab changed the native pick.
                listenMode = loadListenTtsMode(context)
                listenSpeaker = loadListenTtsSpeaker(context)
                if (listenVoicePickKey(context) != voicePickBaseline) {
                    voicePickBaseline = listenVoicePickKey(context)
                    controller.restartListenSessionForVoiceChange(sourceBook.bookId)
                }
            },
            currentMode = listenMode,
            onModeChange = { newMode ->
                saveListenTtsMode(context, newMode)
                listenMode = loadListenTtsMode(context)
            },
            currentSpeakerId = listenSpeaker,
            onSpeakerChange = { newSpeaker ->
                saveListenTtsSpeaker(context, newSpeaker)
                listenSpeaker = loadListenTtsSpeaker(context)
            },
            // Canonical cache title so the Cache tab lists the same files the
            // service reads/writes (shared with Reader for identical chunks).
            bookTitle = prepared.book?.cacheTitle ?: item.title,
            loadDeviceVoiceName = ::loadListenNativeVoice,
            saveDeviceVoiceName = ::saveListenNativeVoice,
            saveCloudVoiceName = ::saveListenTtsSpeakerName
        )
    }
}

@Composable
internal fun AudiobookMiniPlayer(
    item: AudiobookUiItem,
    isPlaying: Boolean,
    progress: Float,
    onTogglePlay: () -> Unit,
    onExpand: () -> Unit,
    onStop: () -> Unit,
) {
    io.github.fpqc.doxa.shared.ui.SharedMobileAudiobookMiniPlayerFrame(
        title = item.title,
        subtitle = item.chapter,
        progress = progress,
        isPlaying = isPlaying,
        onTogglePlayback = onTogglePlay,
        onExpand = onExpand,
        onStopPlayback = onStop,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        cover = {
            MockAudioCover(
                item = item,
                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(11.dp)),
            )
        },
    )
}
