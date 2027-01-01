package io.github.fpqc.doxa.audiobook

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.AudiobookEntity
import io.github.fpqc.doxa.shared.SharedAudiobookChapter
import io.github.fpqc.doxa.shared.SharedAudiobookPart
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class AudiobookNotificationTest {
    @get:Rule val compose = createComposeRule()

    // Keep a foreground activity during playback so Android can grant audio focus.
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun main(action: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(action)

    private fun silentTrack(): File {
        val length = 8_000 * 2 * 12
        val wav = ByteBuffer.allocate(44 + length).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(length + 36).put("WAVEfmt ".toByteArray())
        wav.putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
        wav.put("data".toByteArray()).putInt(length)
        return File.createTempFile("doxa-listen-", ".wav", context.cacheDir).apply { writeBytes(wav.array()) }
    }

    private fun notificationController(): MediaController? {
        val notifications = context.getSystemService(NotificationManager::class.java).activeNotifications
        val token = notifications.firstOrNull { it.notification.channelId == "audiobook_playback" }
            ?.notification?.extras?.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        return token?.let { MediaController(context, it) }
    }

    @Test fun platformNotificationNavigatesChaptersWithinAndAcrossTracks() {
        val routing = context.getSharedPreferences("media_button_routing", Context.MODE_PRIVATE)
        val previous = routing.getString("last_playback_service", null)
        val tracks = listOf(silentTrack(), silentTrack())
        val id = UUID.randomUUID().toString()
        val request = AudiobookPlaybackRequest(
            bookId = id, filePath = tracks.first().path, title = "Silent notification test",
            durationMs = 12_000L, chapters = listOf(0L, 4000L, 8000L).map {
                SharedAudiobookChapter("chapter-$it", "Chapter $it", it)
            },
        )
        val dao = AppDatabase.getDatabase(context).audiobookDao()
        val listen = AudiobookController(context)
        fun waitFor(condition: () -> Boolean) = compose.waitUntil(12_000) {
            val error = listen.state.value.error
            check(error == null) { error.orEmpty() }
            condition()
        }
        fun available(previous: Boolean, next: Boolean): Boolean {
            val actions = notificationController()?.playbackState?.actions ?: return false
            return (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) == previous &&
                (actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) == next
        }
        try {
            runBlocking {
                dao.insert(AudiobookEntity(
                    bookId = id, importKey = null, filePath = request.filePath, format = "WAV",
                    title = request.title, author = null, album = null, narrator = null,
                    durationMs = request.durationMs, coverPath = null, addedAt = System.currentTimeMillis(),
                ))
            }
            main { listen.connect(request) }
            waitFor { listen.state.value.bookId == id && !listen.state.value.isLoading }
            main { listen.togglePlay() }
            waitFor { listen.state.value.isPlaying && available(false, true) }
            val controls = checkNotNull(notificationController()).transportControls
            controls.pause()
            waitFor { !listen.state.value.isPlaying }
            controls.skipToNext()
            waitFor { listen.state.value.positionMs == 4000L && available(true, true) }
            // Paused chapter and bookmark seeks must survive leaving before the five-second tick.
            fun waitForCheckpoint(position: Long) = compose.waitUntil(3_000) {
                runBlocking { dao.findById(id)?.audiobook?.positionMs == position }
            }
            waitForCheckpoint(4000L)
            main { listen.seekTo(5500L) }
            waitForCheckpoint(5500L)
            // Even well past ExoPlayer's restart threshold, Previous means the previous chapter.
            controls.seekTo(7500L)
            waitFor { listen.state.value.positionMs == 7500L }
            controls.skipToPrevious()
            waitFor { listen.state.value.positionMs == 0L && available(false, true) }
            controls.skipToNext()
            waitFor { listen.state.value.positionMs == 4000L && available(true, true) }
            controls.skipToNext()
            waitFor { listen.state.value.positionMs == 8000L && available(true, false) }
            controls.skipToPrevious()
            waitFor { listen.state.value.positionMs == 4000L && available(true, true) }
            check(!listen.state.value.isPlaying)

            // Natural progression across a chapter does not change the current file.
            main { listen.seekTo(7400L) }
            controls.play()
            waitFor { listen.state.value.isPlaying && listen.state.value.positionMs >= 8000L && available(true, false) }
            controls.pause()
            waitFor { !listen.state.value.isPlaying }
            val extended = request.copy(
                durationMs = 24_000L,
                parts = tracks.mapIndexed { index, file ->
                    SharedAudiobookPart(if (index == 0) id else "part-$id", file.path, file.name,
                        "Track $index", 12_000L, index * 12_000L)
                },
                chapters = request.chapters + SharedAudiobookChapter("four", "Four", 13500L),
            )
            main { listen.connect(extended) }
            waitFor { listen.state.value.durationMs == 24_000L && available(true, true) }
            controls.skipToNext()
            waitFor { listen.state.value.positionMs == 13500L && available(true, false) }
            main { listen.seekBy(500L) }
            waitFor { listen.state.value.positionMs == 14000L }
            controls.skipToPrevious()
            waitFor { listen.state.value.positionMs == 8000L && available(true, true) }
            main { listen.connect(request.copy(chapters = emptyList())) }
            waitFor { listen.state.value.durationMs == 12_000L && available(true, false) }
            controls.skipToPrevious()
            waitFor { listen.state.value.positionMs == 0L }

            // A late controller attachment must not reclaim playback from Read Aloud.
            main {
                listen.connect(request, autoStart = true)
                PlaybackHandoff.claim(PlaybackHost.SPEECH)
            }
            waitFor { listen.state.value.bookId == null && notificationController() == null }

            main { listen.connect(request, autoStart = true) }
            waitFor { listen.state.value.isPlaying && notificationController() != null }
            val soughtAt = android.os.SystemClock.elapsedRealtime()
            main { listen.seekTo(4000L) }
            waitFor { listen.state.value.run { isPlaying && positionMs in 4250L..6500L } }
            main { listen.toggleSleepTimer(5) }
            waitFor { listen.state.value.sleepTimerRemainingMs > 0L }
            main { PlaybackHandoff.claim(PlaybackHost.SPEECH) }
            val latestPossible = 4000L + (android.os.SystemClock.elapsedRealtime() - soughtAt)
            waitFor {
                val paused = listen.state.value
                !paused.isPlaying && paused.bookId == null && paused.sleepTimerRemainingMs == 0L
            }
            waitFor { notificationController() == null }
            // MediaController extrapolates between events. Bound the service checkpoint by
            // actual elapsed playback, then check the retained controller cursor separately.
            waitFor {
                val stored = runBlocking { dao.findById(id)?.audiobook?.positionMs } ?: return@waitFor false
                stored in 4001L..latestPossible
            }
            val pausedAt = listen.state.value.positionMs
            check(pausedAt in 4001L..latestPossible)
            main { listen.connect(request) }
            waitFor { listen.state.value.bookId == id && listen.state.value.positionMs == pausedAt }
            check(!listen.state.value.isPlaying && notificationController() == null)
            main { listen.togglePlay() }
            waitFor { listen.state.value.isPlaying && listen.state.value.positionMs > pausedAt && notificationController() != null }

            // A passive open cannot replace the playlist. An explicit card tap starts
            // the second book at its own saved position and speed, preserving the first.
            val other = request.copy(
                bookId = UUID.randomUUID().toString(), filePath = tracks.last().path,
                title = "Second book", positionMs = 6500L, speed = 1.25f,
            )
            lateinit var opening: kotlinx.coroutines.Job
            main { opening = listen.connect(other) }
            runBlocking { opening.join() }
            val before = listen.state.value.positionMs
            waitFor { listen.state.value.positionMs > before }
            check(listen.state.value.run { bookId == id && isPlaying && speed == 1f })
            main { listen.connect(other, autoStart = true) }
            waitFor {
                listen.state.value.run {
                    bookId == other.bookId && isPlaying && positionMs >= 6500L && speed == 1.25f
                }
            }
            waitFor { runBlocking { (dao.findById(id)?.audiobook?.positionMs ?: 0L) > pausedAt } }

            // Explicit stop still clears the playlist and timer.
            main { listen.toggleSleepTimer(5) }
            waitFor { listen.state.value.sleepTimerRemainingMs > 0L }
            main {
                context.startService(
                    android.content.Intent(context, AudiobookPlaybackService::class.java)
                        .setAction(ACTION_AUDIOBOOK_STOP)
                )
            }
            waitFor { listen.state.value.bookId == null && listen.state.value.sleepTimerRemainingMs == 0L }
        } finally {
            main { listen.stop() }
            try {
                compose.waitUntil(8000) { notificationController() == null }
            } finally {
                main { listen.release() }
                runBlocking { dao.deleteById(id) }
                tracks.forEach { it.delete() }
                routing.edit().putString("last_playback_service", previous).commit()
            }
        }
    }
}
