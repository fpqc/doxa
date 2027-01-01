package io.github.fpqc.doxa.tts

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.audiobook.ListeningBook
import io.github.fpqc.doxa.audiobook.ListeningChapter
import io.github.fpqc.doxa.audiobook.ListeningChapterContent
import io.github.fpqc.doxa.mediaoverlay.mediaOverlayTestWavBytes
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Exercise the AI voice playback path with actual files, without contacting a voice provider. */
@OptIn(UnstableApi::class)
class CachedVoicePlaybackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun cachedChunksPlayInOrderAndCompleteEachChapterOnce() {
        val context = compose.activity.applicationContext
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val routing = context.getSharedPreferences("media_button_routing", 0)
        val previous = routing.getString("last_playback_service", null)
        val chapters = List(2) { ListeningChapter(it, "c$it", "Chapter $it", 64) }
        val book = ListeningBook(UUID.randomUUID().toString(), "Voice test", null, null, FileType.EPUB, chapters)
        val audio = mediaOverlayTestWavBytes(850)
        val files = mutableListOf<File>()
        val played = mutableListOf<String>()
        var player: ExoPlayer? = null
        var manager: TtsPlaybackManager? = null
        try {
            repeat(2) {
                files += File.createTempFile("doxa voice ", ".wav", context.cacheDir).apply { writeBytes(audio) }
            }
            instrumentation.runOnMainSync {
                val exo = ExoPlayer.Builder(context).build()
                player = exo
                exo.volume = 0f
                exo.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        if (mediaItem != null) played += mediaItem.mediaId
                    }
                })
                manager = TtsPlaybackManager(
                    context = context,
                    player = exo,
                    onResetContext = {},
                    generateAudioChunk = { _, _, index, _, text, _, _ ->
                        TtsAudioData(audioFile = files[index], serverText = text, wordTimings = emptyList())
                    },
                )
            }
            val playback = checkNotNull(manager)
            for (chapter in chapters) {
                val chunks = List(2) { index ->
                    TtsChunk(
                        text = "Chapter ${chapter.index}, chunk $index.",
                        sourceCfi = "/4/${2 * (index + 1)}",
                        startOffsetInSource = 0,
                    )
                }
                instrumentation.runOnMainSync {
                    played.clear()
                    playback.startBookListeningChapter(
                        book, ListeningChapterContent(chapter, chunks),
                        startChunkIndex = 0, continueSession = chapter.index > 0,
                        speechRate = 1f, pitch = 1f, ttsMode = TtsPlaybackManager.TtsMode.CLOUD,
                        speakerId = "default",
                    )
                }
                compose.waitUntil(15_000) {
                    val state = playback.ttsState.value
                    check(state.errorMessage == null) { state.errorMessage.orEmpty() }
                    state.chapterIndex == chapter.index && state.sessionFinished
                }
                instrumentation.runOnMainSync {
                    assertEquals(listOf("0", "1"), played)
                    assertEquals(chapter.index + 1L, playback.ttsState.value.completionCount)
                    assertEquals(1, playback.ttsState.value.currentChunkIndex)
                }
                assertTrue(files.all { it.readBytes().contentEquals(audio) })
            }
        } finally {
            try {
                instrumentation.runOnMainSync {
                    try { manager?.release() } finally { player?.release() }
                }
            } finally {
                files.forEach { it.delete() }
                check(routing.edit().putString("last_playback_service", previous).commit())
            }
        }
    }
}
