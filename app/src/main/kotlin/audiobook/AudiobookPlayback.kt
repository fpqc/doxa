package io.github.fpqc.doxa.audiobook

import android.content.ComponentName
import android.content.Context
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaController
import androidx.media3.session.MediaNotification
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import io.github.fpqc.doxa.PlaybackForegroundStartGuard
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.logMediaTransport
import io.github.fpqc.doxa.pinPostedPlaybackNotification
import io.github.fpqc.doxa.mediaButtonKeyEventDetails
import io.github.fpqc.doxa.playerTransportSnapshot
import io.github.fpqc.doxa.shared.SharedAudiobookPlaybackRequest
import io.github.fpqc.doxa.shared.SharedAudiobookPlaybackState
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

typealias AudiobookPlaybackState = SharedAudiobookPlaybackState
typealias AudiobookPlaybackRequest = SharedAudiobookPlaybackRequest

@OptIn(UnstableApi::class)
private class MediaTransportDiagnosticsCallback : MediaSession.Callback {
    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): MediaSession.ConnectionResult {
        logMediaTransport(
            "audiobook-on-connect",
            "package=${controller.packageName} uid=${controller.uid} ${playerTransportSnapshot(session.player)}"
        )
        return super.onConnect(session, controller)
    }

    override fun onMediaButtonEvent(
        mediaSession: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent
    ): Boolean {
        logMediaTransport(
            "audiobook-on-media-button",
            "package=${controllerInfo.packageName} ${mediaButtonKeyEventDetails(intent)} " +
                playerTransportSnapshot(mediaSession.player)
        )
        return super.onMediaButtonEvent(mediaSession, controllerInfo, intent)
    }
}

@OptIn(UnstableApi::class)
private class LoggingAudiobookNotificationProvider(
    context: Context
) : DefaultMediaNotificationProvider(
    context,
    { _ -> AUDIOBOOK_NOTIFICATION_ID },
    AUDIOBOOK_NOTIFICATION_CHANNEL_ID,
    io.github.fpqc.doxa.R.string.audiobook_notification_channel_name
) {
    override fun addNotificationActions(
        mediaSession: MediaSession,
        mediaButtons: ImmutableList<CommandButton>,
        builder: NotificationCompat.Builder,
        actionFactory: MediaNotification.ActionFactory
    ): IntArray {
        val actions = super.addNotificationActions(mediaSession, mediaButtons, builder, actionFactory)
        logMediaTransport(
            "audiobook-notification-actions",
            "buttons=${mediaButtons.size} actions=${actions.joinToString()} " +
                playerTransportSnapshot(mediaSession.player)
        )
        return actions
    }
}

@OptIn(UnstableApi::class)
class AudiobookPlaybackService : MediaSessionService(), Player.Listener {
    private lateinit var player: ExoPlayer
    private lateinit var sessionPlayer: AudiobookSessionPlayer
    private var session: MediaSession? = null
    private var unregisterPlayback: (() -> Unit)? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val database by lazy { AppDatabase.getDatabase(this) }
    private var saveJob: Job? = null
    private var sleepTimerJob: Job? = null
    private val diagnosticsCallback = MediaTransportDiagnosticsCallback()
    private val foregroundStartGuard by lazy {
        PlaybackForegroundStartGuard(
            service = this,
            notificationId = AUDIOBOOK_NOTIFICATION_ID,
            channelId = AUDIOBOOK_NOTIFICATION_CHANNEL_ID,
            channelName = getString(io.github.fpqc.doxa.R.string.audiobook_notification_channel_name),
            diagnosticsTag = "AUDIOBOOK_DIAG"
        )
    }

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(LoggingAudiobookNotificationProvider(this))
        // Never keep a media notification around for a stopped/idle player.
        setShowNotificationForIdlePlayer(SHOW_NOTIFICATION_FOR_IDLE_PLAYER_NEVER)
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(this)
        sessionPlayer = AudiobookSessionPlayer(player)
        session = MediaSession.Builder(this, sessionPlayer)
            .setId(AUDIOBOOK_MEDIA_SESSION_ID)
            .setCallback(diagnosticsCallback)
            // Serve artwork synchronously so notification re-posts never bypass the pinning path.
            .setBitmapLoader(io.github.fpqc.doxa.MediaNotificationBitmapLoader(this))
            .build()
        logMediaTransport(
            "audiobook-service-created",
            "session=reader-audiobook-playback sessionAvailable=${session != null}"
        )
        unregisterPlayback = PlaybackHandoff.register(PlaybackHost.LISTEN) {
            sleepTimerJob?.cancel()
            sleepTimerJob = null
            // IDLE withdraws the Media3 notification. Keep the playlist and
            // exact part cursor so opening Listen again needs no database race.
            player.pause()
            player.stop()
        }
        saveJob = scope.launch {
            while (isActive) {
                delay(5_000)
                if (PlaybackHandoff.canPublish(PlaybackHost.LISTEN)) persistPosition()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        logMediaTransport(
            "audiobook-on-get-session",
            "package=${controllerInfo.packageName} sessionAvailable=${session != null}"
        )
        return session
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != null) {
            val keyEventDetails = if (intent.action == Intent.ACTION_MEDIA_BUTTON) {
                " ${mediaButtonKeyEventDetails(intent)}"
            } else {
                ""
            }
            logMediaTransport(
                "audiobook-on-start-command",
                "action=${intent.action} startId=$startId$keyEventDetails ${playerTransportSnapshot(player)}"
            )
        }
        when (intent?.action) {
            ACTION_AUDIOBOOK_STOP -> {
                sleepTimerJob?.cancel()
                sleepTimerJob = null

                scope.launch {
                    persistPosition()
                    player.stop()
                    player.clearMediaItems()
                    stopSelf()
                }
            }

            ACTION_AUDIOBOOK_SLEEP_TIMER -> {
                sleepTimerJob?.cancel()
                sleepTimerJob = null

                val minutes = intent.getIntExtra(
                    EXTRA_AUDIOBOOK_SLEEP_MINUTES,
                    0
                )

                if (minutes > 0) {
                    sleepTimerJob = scope.launch {
                        var remainingSeconds = minutes * 60
                        while (remainingSeconds > 0) {
                            delay(1_000)
                            remainingSeconds = io.github.fpqc.doxa.shared.advanceSharedSleepTimer(remainingSeconds, player.isPlaying)
                        }

                        persistPosition()

                        sleepTimerJob = null
                        player.stop()
                        player.clearMediaItems()
                        stopSelf()
                    }
                }
            }

            ACTION_AUDIOBOOK_CANCEL_SLEEP_TIMER -> {
                sleepTimerJob?.cancel()
                sleepTimerJob = null
            }
        }
        val result = super.onStartCommand(intent, flags, startId)
        // A media button is routed here whenever this service was the last to make a sound, which
        // is exactly the state a dead process or a cleared playlist leaves behind. Media3 only
        // moves a session to the foreground once it has a playlist, so without this the start ends
        // in RemoteServiceException(ForegroundServiceDidNotStartInTimeException). The stop/sleep
        // actions above are sent with startService() and carry no foreground obligation.
        if (intent?.action !in AUDIOBOOK_CONTROL_ACTIONS) {
            foregroundStartGuard.onStartCommand(startId, ::canReachForeground)
        }
        return result
    }

    /**
     * Whether this start can reach the foreground by itself: Media3 is already running the service
     * there, or the player has a playlist for Media3 to post its notification for. A media button
     * that finds an empty player — the process died, or the playlist was cleared — cannot.
     */
    private fun canReachForeground(): Boolean {
        if (isPlaybackOngoing()) return true
        return ::player.isInitialized && player.mediaItemCount > 0
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        logMediaTransport(
            "audiobook-is-playing-changed",
            "isPlaying=$isPlaying ${playerTransportSnapshot(player)}"
        )
        if (isPlaying) {
            io.github.fpqc.doxa.MediaButtonRouting.recordPlaybackService(
                this,
                AudiobookPlaybackService::class.java
            )
        }
        if (!isPlaying) scope.launch { persistPosition() }
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        // A bookmark or chapter jump while paused does not change isPlaying.
        // Save the resolved part immediately instead of waiting for the next periodic tick.
        if (reason == Player.DISCONTINUITY_REASON_SEEK) scope.launch { persistPosition() }
        // A playing playlist can be replaced without a pause event. Save the
        // outgoing cursor before another callback starts reporting the new book.
        if (reason == Player.DISCONTINUITY_REASON_REMOVE && newPosition.mediaItem != null) {
            val previous = oldPosition.mediaItem ?: return
            if (previous.mediaId == newPosition.mediaItem?.mediaId) return
            val partId = previous.mediaMetadata.extras?.getString(EXTRA_AUDIOBOOK_PART_ID) ?: return
            val speed = player.playbackParameters.speed
            scope.launch {
                database.audiobookDao().updatePartPlayback(
                    previous.mediaId, partId, oldPosition.positionMs.coerceAtLeast(0L), speed, System.currentTimeMillis(),
                )
            }
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) scope.launch { persistPosition(completed = true) }
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        logMediaTransport(
            "audiobook-on-update-notification",
            "startInForegroundRequired=$startInForegroundRequired ${playerTransportSnapshot(player)}"
        )
        super.onUpdateNotification(session, startInForegroundRequired)
        pinPostedPlaybackNotification(
            context = this,
            notificationId = AUDIOBOOK_NOTIFICATION_ID,
            playWhenReady = session.player.playWhenReady,
            playbackState = session.player.playbackState,
            diagnosticsTag = "AUDIOBOOK_DIAG"
        )
    }

    private suspend fun persistPosition(completed: Boolean = false) {
        if (!::player.isInitialized || player.mediaItemCount == 0) return
        val item = player.currentMediaItem ?: return
        val bookId = item.mediaId.takeIf(String::isNotBlank) ?: return
        val extras = item.mediaMetadata.extras
        val partStart = extras?.getLong(EXTRA_AUDIOBOOK_PART_START_MS, 0L) ?: 0L
        val bookDuration = extras?.getLong(EXTRA_AUDIOBOOK_DURATION_MS, 0L) ?: 0L
        val partDuration = player.duration.takeIf { it > 0 && it != C.TIME_UNSET }
            ?: (bookDuration - partStart).coerceAtLeast(0L)
        val partPosition = if (completed) partDuration else player.currentPosition.coerceIn(0L, partDuration)
        val partId = extras?.getString(EXTRA_AUDIOBOOK_PART_ID) ?: return
        database.audiobookDao().updatePartPlayback(
            bookId, partId, partPosition, player.playbackParameters.speed, System.currentTimeMillis(),
        )
    }

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (!player.playWhenReady) scope.launch {
            persistPosition()
            if (!player.playWhenReady) stopSelf()
        }
    }

    override fun onDestroy() {
        logMediaTransport("audiobook-service-destroyed", "sessionAlive=${session != null}")
        unregisterPlayback?.invoke()
        foregroundStartGuard.release()
        saveJob?.cancel()
        sleepTimerJob?.cancel()
        session?.release()
        if (::sessionPlayer.isInitialized) sessionPlayer.release()
        session = null
        scope.cancel()
        super.onDestroy()
    }
}

/** Actions this app sends with `startService()`; they carry no foreground start obligation. */
private val AUDIOBOOK_CONTROL_ACTIONS =
    setOf(ACTION_AUDIOBOOK_STOP, ACTION_AUDIOBOOK_SLEEP_TIMER, ACTION_AUDIOBOOK_CANCEL_SLEEP_TIMER)

internal const val AUDIOBOOK_MEDIA_SESSION_ID = "reader-audiobook-playback"
internal const val ACTION_AUDIOBOOK_STOP = "com.aryan.reader.audiobook.STOP"
internal const val ACTION_AUDIOBOOK_SLEEP_TIMER = "com.aryan.reader.audiobook.SLEEP_TIMER"
internal const val ACTION_AUDIOBOOK_CANCEL_SLEEP_TIMER = "com.aryan.reader.audiobook.CANCEL_SLEEP_TIMER"
internal const val EXTRA_AUDIOBOOK_SLEEP_MINUTES = "sleep_minutes"
internal const val EXTRA_AUDIOBOOK_PART_ID = "audiobook_part_id"
internal const val EXTRA_AUDIOBOOK_PART_START_MS = "audiobook_part_start_ms"
internal const val EXTRA_AUDIOBOOK_DURATION_MS = "audiobook_duration_ms"

internal fun audiobookPartIndexAt(
    parts: List<io.github.fpqc.doxa.shared.SharedAudiobookPart>,
    positionMs: Long,
): Int {
    if (parts.isEmpty()) return 0
    var index = 0
    parts.forEachIndexed { candidate, part ->
        if (positionMs >= part.startOffsetMs) index = candidate
    }
    return index.coerceIn(0, parts.lastIndex)
}
private const val AUDIOBOOK_NOTIFICATION_ID = 1002
private const val AUDIOBOOK_NOTIFICATION_CHANNEL_ID = "audiobook_playback"

@OptIn(UnstableApi::class)
class AudiobookController(context: Context) : Player.Listener {
    private val context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var currentBook: AudiobookPlaybackRequest? = null
    private var pollJob: Job? = null
    private val _state = MutableStateFlow(AudiobookPlaybackState())
    val state = _state.asStateFlow()
    private val opening = ImportedBookOpen(scope, state)
    private var sleepCountdownJob: Job? = null
    private var sleepTimerRemainingMs: Long = 0L

    private var unregisterPlayback: (() -> Unit)? = null
    private var yielded = false

    fun connect(book: AudiobookPlaybackRequest, autoStart: Boolean = false): Job {
        if (autoStart) PlaybackHandoff.claim(PlaybackHost.LISTEN)
        connectSession()
        return opening.select(
            book.bookId,
            load = {
                val player = controller
                val previous = player?.currentMediaItem?.mediaId
                val switching = previous != null && previous != book.bookId
                // Media3 preserves playWhenReady across setMediaItems. A passive preview
                // must not replace a different playlist, even when paused or buffering.
                if (player != null && (autoStart || !switching)) {
                    yielded = false
                    if (switching && sleepCountdownJob != null) toggleSleepTimer()
                    loadIfNeeded(player, book)
                }
            },
            autoPlay = if (!autoStart) null else ({
                val player = controller
                if (player != null && player.currentMediaItem?.mediaId == book.bookId && !player.playWhenReady) {
                    play(player)
                }
            }),
        )
    }

    fun connectSession() {
        if (!scope.isActive || future != null) return
        if (unregisterPlayback == null) {
            unregisterPlayback = PlaybackHandoff.register(PlaybackHost.LISTEN) {
                opening.cancel()
                clearCountdown()
                yielded = true
                _state.value = _state.value.copy(
                    bookId = null, isPlaying = false, isLoading = false, sleepTimerRemainingMs = 0L,
                )
            }
        }
        controller?.let { previous ->
            if (previous.isConnected) return
            previous.removeListener(this)
            previous.release()
            controller = null
            pollJob?.cancel()
            clearCountdown()
        }
        _state.value = AudiobookPlaybackState()
        val token = SessionToken(context, ComponentName(context, AudiobookPlaybackService::class.java))
        val building = MediaController.Builder(context, token).buildAsync()
        future = building
        building.addListener({
            runCatching { building.get() }.onSuccess { connected ->
                if (future !== building) { connected.release(); return@onSuccess }
                future = null
                controller = connected
                connected.addListener(this)
                _state.value = _state.value.copy(connected = true)
                startPolling()
            }.onFailure { failure ->
                if (future === building) {
                    future = null
                    _state.value = AudiobookPlaybackState(error = failure.message ?: failure.javaClass.simpleName)
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun loadIfNeeded(controller: MediaController, book: AudiobookPlaybackRequest) {
        currentBook = book
        val parts = book.parts.ifEmpty { listOf(book.fallbackPart()) }
        val chapterStarts = book.chapterStarts()
        val active = controller.currentMediaItem?.takeIf { it.mediaId == book.bookId }
        if (active != null && controller.mediaItemCount == parts.size && parts.indices.all { index ->
                val extras = controller.getMediaItemAt(index).mediaMetadata.extras ?: return@all false
                (index != 0 || chapterStarts.contentEquals(extras.getLongArray(EXTRA_AUDIOBOOK_CHAPTER_STARTS))) &&
                    extras.getString(EXTRA_AUDIOBOOK_PART_ID) == parts[index].partId &&
                    extras.getLong(EXTRA_AUDIOBOOK_PART_START_MS) == parts[index].startOffsetMs &&
                    extras.getLong(EXTRA_AUDIOBOOK_DURATION_MS) == book.durationMs
            }
        ) {
            updateState()
            return
        }
        _state.value = _state.value.copy(isLoading = true, error = null)
        val artworkUri = book.coverPath?.let { Uri.fromFile(File(it)) }
        // Decode the cover on IO now: the notification loader serves
        // synchronously on Main, so a prewarmed cache entry avoids a
        // content-resolver read + double decode on the touch path.
        io.github.fpqc.doxa.MediaNotificationBitmapLoader.prewarm(context, artworkUri)
        // A foreground import may have inserted tracks before the live player cursor.
        val activeId = active?.mediaMetadata?.extras?.getString(EXTRA_AUDIOBOOK_PART_ID)
        val liveIndex = parts.indexOfFirst { it.partId == activeId }
        val startIndex = liveIndex.takeIf { it >= 0 } ?: audiobookPartIndexAt(parts, book.positionMs)
        val startPosition = if (liveIndex >= 0) controller.currentPosition.coerceAtLeast(0L)
            else (book.positionMs - parts[startIndex].startOffsetMs).coerceAtLeast(0L)
        val speed = if (liveIndex >= 0) controller.playbackParameters.speed else book.speed
        val items = parts.mapIndexed { index, part ->
            val metadata = MediaMetadata.Builder()
                .setTitle(if (parts.size > 1) "${book.title} · ${part.title}" else book.title)
                .setArtist(book.author ?: book.narrator)
                .setAlbumTitle(book.album)
                .setArtworkUri(artworkUri)
                .setExtras(android.os.Bundle().apply {
                    // One timeline per playlist, never one copy per track.
                    if (index == 0) putLongArray(EXTRA_AUDIOBOOK_CHAPTER_STARTS, chapterStarts)
                    putString(EXTRA_AUDIOBOOK_PART_ID, part.partId)
                    putLong(EXTRA_AUDIOBOOK_PART_START_MS, part.startOffsetMs.coerceAtLeast(0L))
                    putLong(EXTRA_AUDIOBOOK_DURATION_MS, book.durationMs.coerceAtLeast(0L))
                })
                .build()
            MediaItem.Builder()
                .setMediaId(book.bookId)
                .setUri(Uri.fromFile(File(part.filePath)))
                .setMediaMetadata(metadata)
                .build()
        }
        controller.setMediaItems(items, startIndex, startPosition)
        controller.setPlaybackSpeed(speed)
        if (PlaybackHandoff.canPublish(PlaybackHost.LISTEN)) controller.prepare()
        updateState()
    }

    private fun AudiobookPlaybackRequest.fallbackPart(): io.github.fpqc.doxa.shared.SharedAudiobookPart =
        io.github.fpqc.doxa.shared.SharedAudiobookPart(
            partId = bookId,
            filePath = filePath,
            fileName = File(filePath).name,
            title = title,
            durationMs = durationMs,
            startOffsetMs = 0L,
            format = "AUDIOBOOK",
            fileSize = File(filePath).length().coerceAtLeast(0L),
        )

    private fun play(player: MediaController) {
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    fun togglePlay() {
        val player = controller ?: return
        if (player.isPlaying) player.pause() else {
            PlaybackHandoff.claim(PlaybackHost.LISTEN)
            yielded = false
            play(player)
        }
    }
    fun seekTo(positionMs: Long) {
        val controller = controller ?: return
        val book = currentBook ?: return
        val parts = book.parts.ifEmpty { listOf(book.fallbackPart()) }
        val index = audiobookPartIndexAt(parts, positionMs)
        val local = (positionMs - parts[index].startOffsetMs).coerceAtLeast(0L)
        controller.seekTo(index, local)
    }
    fun seekBy(deltaMs: Long) {
        val player = controller ?: return
        val start = player.currentMediaItem?.mediaMetadata?.extras?.getLong(EXTRA_AUDIOBOOK_PART_START_MS) ?: 0L
        seekTo(start + player.currentPosition + deltaMs)
    }
    fun setSpeed(speed: Float) { controller?.setPlaybackSpeed(speed) }
    private fun clearCountdown() {
        sleepCountdownJob?.cancel()
        sleepCountdownJob = null
        sleepTimerRemainingMs = 0L
    }

    fun stop() {
        opening.cancel()
        clearCountdown()
        _state.value = _state.value.copy(sleepTimerRemainingMs = 0L)

        context.startService(
            Intent(context, AudiobookPlaybackService::class.java)
                .setAction(ACTION_AUDIOBOOK_STOP)
        )
    }

    fun toggleSleepTimer(minutes: Int = 30) {
        if (sleepCountdownJob != null) {
            clearCountdown()
            _state.value = _state.value.copy(sleepTimerRemainingMs = 0L)
            context.startService(Intent(context, AudiobookPlaybackService::class.java).setAction(ACTION_AUDIOBOOK_CANCEL_SLEEP_TIMER))
            return
        }
        context.startService(Intent(context, AudiobookPlaybackService::class.java).apply {
            action = ACTION_AUDIOBOOK_SLEEP_TIMER
            putExtra(EXTRA_AUDIOBOOK_SLEEP_MINUTES, minutes)
        })
        sleepCountdownJob = scope.launch {
            var remaining = minutes * 60
            while (remaining > 0) {
                sleepTimerRemainingMs = remaining * 1_000L
                _state.value = _state.value.copy(sleepTimerRemainingMs = sleepTimerRemainingMs)
                delay(1_000)
                remaining = io.github.fpqc.doxa.shared.advanceSharedSleepTimer(remaining, _state.value.isPlaying)
            }
            sleepTimerRemainingMs = 0L
            _state.value = _state.value.copy(sleepTimerRemainingMs = 0L)
            sleepCountdownJob = null
        }
    }

    override fun onEvents(player: Player, events: Player.Events) = updateState()
    override fun onPlayerError(error: PlaybackException) { _state.value = _state.value.copy(error = error.message, isLoading = false) }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch { while (isActive) { updateState(); delay(500) } }
    }

    private fun updateState() {
        val player = controller ?: return
        // A stop from the notification bypasses the sheet.
        if (player.mediaItemCount == 0 && sleepCountdownJob != null) clearCountdown()
        val metadata = player.currentMediaItem?.mediaMetadata
        val extras = metadata?.extras
        val partStart = extras?.getLong(EXTRA_AUDIOBOOK_PART_START_MS, 0L) ?: 0L
        val bookDuration = extras?.getLong(EXTRA_AUDIOBOOK_DURATION_MS, 0L) ?: 0L
        val duration = bookDuration.takeIf { it > 0L }
            ?: player.duration.takeIf { it > 0 && it != C.TIME_UNSET }
            ?: 0L
        _state.value = AudiobookPlaybackState(
            connected = true,
            bookId = if (yielded) null else player.currentMediaItem?.mediaId,
            // The reader's "Now listening" bar names the book and has no library entry to look it
            // up from, so the title travels on the state instead of being resolved by id.
            title = currentBook?.takeIf { it.bookId == player.currentMediaItem?.mediaId }?.title
                ?: metadata?.title?.toString(),
            isPlaying = !yielded && player.isPlaying,
            isLoading = !yielded && player.playbackState == Player.STATE_BUFFERING,
            positionMs = (partStart + player.currentPosition.coerceAtLeast(0L)).coerceAtMost(duration.takeIf { it > 0L } ?: Long.MAX_VALUE),
            durationMs = duration,
            speed = player.playbackParameters.speed,
            sleepTimerRemainingMs = sleepTimerRemainingMs,
            error = player.playerError?.message,
        )
    }

    fun release() {
        unregisterPlayback?.invoke()
        pollJob?.cancel()
        sleepCountdownJob?.cancel()
        controller?.removeListener(this)
        controller?.release()
        controller = null
        future?.cancel(true)
        future = null
        scope.cancel()
    }
}
