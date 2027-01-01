package io.github.fpqc.doxa.audiobook

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.util.UnstableApi
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.requestReaderSpeech
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsPlaybackManager
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Run with -e speech true in the idle Test profile. Neither fixture creates a library row. */
@OptIn(UnstableApi::class)
class RealPlaybackHandoffTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun main(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private fun writeSilence(file: File) {
        val bytes = 8_000 * 2 * 30
        val wav = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(bytes + 36).put("WAVEfmt ".toByteArray())
        wav.putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
        wav.put("data".toByteArray()).putInt(bytes)
        file.writeBytes(wav.array())
    }

    @Test fun listenAndReadAloudResumeEachOtherWithoutReplayingTheBeginning() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("speech") == "true")
        val context = compose.activity.applicationContext
        val notifications = context.getSystemService(NotificationManager::class.java)
        fun mediaCards() = notifications.activeNotifications.filter {
            it.notification.channelId in setOf("tts_playback", "audiobook_playback")
        }
        check(mediaCards().isEmpty()) { "Start the handoff test with both players stopped" }
        fun onlyCard(channel: String): Boolean {
            val notification = mediaCards().singleOrNull()?.notification ?: return false
            return notification.channelId == channel && notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
        }

        val routing = context.getSharedPreferences("media_button_routing", Context.MODE_PRIVATE)
        val previous = routing.getString("last_playback_service", null)
        val readerId = "handoff-${UUID.randomUUID()}"
        val text = List(12) { index ->
            TtsChunk(
                text = "Marker $index. The lighthouse stands beside the harbor and guides the ships safely home.",
                sourceCfi = "/4/${(index + 1) * 2}",
                startOffsetInSource = 0,
                sentenceId = index.toLong(),
                sectionTitle = "Handoff",
            )
        }
        val listen = AudiobookController(context)
        lateinit var speech: TtsController
        main { speech = TtsController(context) }
        fun await(timeout: Long, condition: () -> Boolean) {
            try {
                compose.waitUntil(timeout) {
                    listen.state.value.error?.let { error(it) }
                    speech.ttsState.value.errorMessage?.let { error(it) }
                    condition()
                }
            } catch (failure: androidx.compose.ui.test.ComposeTimeoutException) {
                val audio = listen.state.value
                val voice = speech.ttsState.value
                throw AssertionError(
                    "owner=${PlaybackHandoff.owner.value} audio=${audio.isPlaying} position=${audio.positionMs} " +
                        "speech=${voice.isPlaying} loading=${voice.isLoading} chunk=${voice.currentChunkIndex} " +
                        "cards=${mediaCards().map { it.notification.channelId }}",
                    failure,
                )
            }
        }

        val track = File.createTempFile("doxa-handoff-", ".wav", context.cacheDir)
        try {
            writeSilence(track)
            val book = AudiobookPlaybackRequest(
                bookId = UUID.randomUUID().toString(), filePath = track.path, title = "Handoff audio",
                positionMs = 9000L, durationMs = 30_000L,
            )
            main { listen.connect(book, autoStart = true) }
            await(12_000) {
                val live = listen.state.value
                live.bookId == book.bookId && live.isPlaying && live.positionMs >= 9800L &&
                    onlyCard("audiobook_playback")
            }
            main {
                speech.start(
                    chunks = text, bookTitle = "Handoff speech", chapterTitle = "Handoff",
                    coverImageUri = null, bookId = readerId, chapterIndex = 0, totalChapters = 1,
                    ttsMode = TtsPlaybackManager.TtsMode.BASE, readerRequest = requestReaderSpeech(),
                )
            }
            await(30_000) {
                val voice = speech.ttsState.value
                voice.bookId == readerId && voice.isPlaying && voice.currentChunkIndex >= 1 &&
                    !listen.state.value.isPlaying && listen.state.value.bookId == null && onlyCard("tts_playback")
            }
            check(PlaybackHandoff.owner.value == PlaybackHost.SPEECH)
            val pausedAt = listen.state.value.positionMs
            check(pausedAt >= 9800L)
            // Supply a stale saved cursor. The retained live playlist must win, even on an explicit card tap.
            main { listen.connect(book.copy(positionMs = 0L), autoStart = true) }
            await(8_000) {
                val voice = speech.ttsState.value
                val live = listen.state.value
                live.isPlaying && live.bookId == book.bookId && live.positionMs > pausedAt &&
                    !voice.isPlaying && !voice.isLoading && voice.bookId == readerId && onlyCard("audiobook_playback")
            }
            check(PlaybackHandoff.owner.value == PlaybackHost.LISTEN)
            val chunk = speech.ttsState.value.currentChunkIndex
            check(chunk in 1 until text.lastIndex)
            main { speech.resume() }
            await(10_000) {
                val voice = speech.ttsState.value
                voice.isPlaying && voice.bookId == readerId && voice.currentChunkIndex == chunk &&
                    !listen.state.value.isPlaying && onlyCard("tts_playback")
            }
            check(PlaybackHandoff.owner.value == PlaybackHost.SPEECH)
            val frozen = listen.state.value.positionMs
            await(20_000) { speech.ttsState.value.currentChunkIndex > chunk }
            check(!listen.state.value.isPlaying && listen.state.value.positionMs == frozen)
        } finally {
            val stopped = CompletableDeferred<Unit>()
            try {
                main {
                    listen.stop()
                    speech.stop { stopped.complete(Unit) }
                }
                runBlocking { withTimeout(5000) { stopped.await() } }
                compose.waitUntil(8000) { mediaCards().isEmpty() }
            } finally {
                try {
                    main { try { listen.release() } finally { speech.release() } }
                } finally {
                    track.delete()
                    check(routing.edit().putString("last_playback_service", previous).commit())
                }
            }
        }
    }
}
