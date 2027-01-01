package io.github.fpqc.doxa.tts

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.SessionCommand
import io.github.fpqc.doxa.paginatedreader.TimedWord
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TtsSessionPresentationTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val presentation = TtsSessionPresentation(context)
    private val chunks = List(10) { TtsChunk("line $it", "cfi-$it", it * 10) }

    @Test fun readerCommandKeepsZeroBasedPositionsButDropsUnknownCounts() {
        val args = Bundle().apply {
            putString(KEY_BOOK_ID, "bk")
            putString(KEY_BOOK_TITLE, "Title")
            putString(KEY_CHAPTER_TITLE, "First")
            putString(KEY_COVER_IMAGE_URI, "file:///cover.jpg")
            putInt(KEY_CHAPTER_INDEX, 0)
            putInt(KEY_TOTAL_CHAPTERS, 0)
            putInt(KEY_PAGE_INDEX, 0)
        }
        val metadata = TtsBookMetadata(args)
        assertEquals("bk", metadata.bookId)
        assertEquals("Title", metadata.bookTitle)
        assertEquals("First", metadata.chapterTitle)
        assertEquals("file:///cover.jpg", metadata.coverImageUri)
        assertEquals(0, metadata.chapterIndex)
        assertEquals(0, metadata.pageIndex)
        assertNull(metadata.totalChapters)
        assertNull(TtsBookMetadata(Bundle.EMPTY).chapterIndex)
        assertNull(TtsBookMetadata(Bundle.EMPTY).pageIndex)
    }

    @Test fun commandDispatchPreservesMedia3EqualityWithoutSharingExtras() {
        val start = ttsSessionCommand(START_TTS_COMMAND)
        start.customExtras.putInt("extra", 1)
        val other = ttsSessionCommand(START_TTS_COMMAND)
        assertTrue(other.customExtras.isEmpty)
        assertEquals(other, start)
        assertEquals("com.aryan.reader.tts.START", start.ttsAction)
        assertNull(SessionCommand(SessionCommand.COMMAND_CODE_SESSION_SET_RATING).ttsAction)
    }

    @Test
    fun transportCommandsStayAvailableOutsideTheStateOnlyLayout() {
        assertTrue(presentation.buttonPreferences.isEmpty())
        val button = presentation.layout(TtsState(), emptyList(), null).single()
        assertEquals("com.aryan.reader.tts.STATE_UPDATE", button.sessionCommand?.customAction)
        val external = presentation.allowedCommands(Process.myUid() + 1)
        assertTrue(external.contains(ttsSessionCommand(STOP_TTS_COMMAND)))
        assertTrue(external.contains(ttsSessionCommand(FLUSH_PREFETCH_COMMAND)))
        assertTrue(external.contains(ttsSessionCommand(SLICE_CURRENT_AND_RELOAD_COMMAND)))
        assertTrue(external.contains(ttsSessionCommand(SKIP_TO_PREVIOUS_TTS_CHUNK_COMMAND)))
        assertTrue(external.contains(ttsSessionCommand(SKIP_TO_NEXT_TTS_CHUNK_COMMAND)))
        assertFalse(external.contains(ttsSessionCommand(READER_SYNC_TRANSPORT)))
        assertTrue(presentation.allowedCommands(Process.myUid()).contains(ttsSessionCommand(READER_SYNC_TRANSPORT)))
    }

    @Test
    fun localTranscriptUsesActualChunkWindowAndIgnoresDormantPlayer() {
        val state = TtsState(
            playbackSource = "AUDIOBOOK_TTS",
            ttsMode = TtsMode.BASE.name,
            playbackState = Player.STATE_IDLE,
            isPlaying = true,
            currentChunkIndex = 5,
            totalChunks = 300,
            completionCount = 7,
            completionRequest = 9,
        )
        val extras = presentation.layout(state, chunks, Player.STATE_READY).single().extras
        assertEquals(Player.STATE_READY, extras.getInt("playbackState"))
        assertTrue(extras.getBoolean("isPlaying"))
        assertEquals(3, extras.getInt("transcriptStartIndex"))
        assertEquals((3..8).map { "line $it" }, extras.getStringArrayList("transcriptChunks"))
        assertEquals(7L, extras.getLong("completionCount"))
        assertEquals(9L, extras.getLong("completionRequest"))
        assertFalse(extras.containsKey("streamText"))
    }

    @Test
    fun readerStateIncludesOnlyTheActiveStreamAndRetainsWordCoordinates() {
        val state = TtsState(
            playbackSource = "READER",
            ttsMode = TtsMode.BASE.name,
            playbackState = Player.STATE_BUFFERING,
            bookStream = true,
            currentText = "line",
            currentWordSourceCfi = "word",
            currentWordStartOffset = 13,
            currentWordEndOffset = 17,
        )
        val extras = presentation.layout(state, chunks, null).single().extras
        assertEquals(Player.STATE_BUFFERING, extras.getInt("playbackState"))
        assertEquals("line", extras.getString("streamText"))
        assertEquals("word", extras.getString("currentWordSourceCfi"))
        assertEquals(13, extras.getInt("currentWordStartOffset"))
        assertEquals(17, extras.getInt("currentWordEndOffset"))
        assertFalse(extras.containsKey("completionRequest"))
        assertTrue(extras.getStringArrayList("transcriptChunks")!!.isEmpty())
    }

    @Test
    fun notificationReturnPrefersWordThenChunkThenLauncher() {
        val state = TtsState(
            bookId = "book", chapterIndex = 3, pageIndex = 4, playbackSource = "READER",
            sourceCfi = "sentence", startOffsetInSource = 5, currentWordSourceCfi = "word",
            currentWordStartOffset = 8,
        )
        val word = presentation.activityIntent(state).toMobileTtsHandoffRequest()!!
        assertEquals("tts:book:word:8:3:4", word.requestId)
        assertEquals(8, word.ttsTarget?.startOffset)
        val fallback = presentation.activityIntent(state.copy(currentWordSourceCfi = " ", currentWordStartOffset = -1))
        assertEquals("tts:book:sentence:5:3:4", fallback.toMobileTtsHandoffRequest()?.requestId)
        val launcher = presentation.activityIntent(TtsState())
        assertEquals(Intent.ACTION_MAIN, launcher.action)
        assertTrue(launcher.hasCategory(Intent.CATEGORY_LAUNCHER))
        assertNull(launcher.toMobileTtsHandoffRequest())
    }

    @Test
    fun detachingStopsInvalidationIncludingQueuedStateChanges() {
        var updates = 0
        presentation.observeLocalPlayer { updates++ }
        assertEquals(1, updates)
        presentation.update(TtsState(), chunks, null)
        presentation.detach()
        presentation.update(TtsState(), chunks, null)
        assertEquals(2, updates)
    }

    @Test
    fun directMetadataHasAPlayableIdentityWithoutFileTimingData() {
        val metadata = TtsBookMetadata(bookTitle = "Title", totalChapters = 6)
        val chunk = chunks[2].copy(text = "   two\n  words ", sentenceId = 2L shl 32, sectionTitle = "Chapter")
        val item = metadata.mediaItem(context, chunk, 2, chunks, audioFile = null)
        assertEquals("2", item.mediaId)
        assertEquals("tts-local://chunk/2", item.localConfiguration?.uri.toString())
        assertEquals("Title", item.mediaMetadata.title)
        assertEquals("Chapter 3 of 6: Chapter", item.mediaMetadata.artist)
        assertEquals("two words", item.mediaMetadata.subtitle)
        val extras = item.mediaMetadata.extras!!
        assertEquals(chunk.text, extras.getString("ttsText"))
        assertEquals("cfi-2", extras.getString("sourceCfi"))
        assertEquals(20, extras.getInt("startOffset"))
        assertFalse(extras.containsKey("bookId"))
        assertFalse(extras.containsKey(KEY_WORD_TIMESTAMPS))
    }

    @Test
    fun generatedAudioCarriesTheFileTimingAndPageInsteadOfASyntheticUri() {
        val metadata = TtsBookMetadata(bookId = "id", chapterTitle = "One", pageIndex = 17)
        val chunk = chunks[1].copy(timedWords = listOf(TimedWord("line", 0.5, 0), TimedWord("1", 1.75, 5)))
        val file = File(context.cacheDir, "generated.mp3")
        val item = metadata.mediaItem(context, chunk, 1, chunks, file)
        assertEquals(Uri.fromFile(file), item.localConfiguration?.uri)
        assertEquals("One", item.mediaMetadata.title)
        assertEquals(2, item.mediaMetadata.trackNumber)
        assertEquals(10, item.mediaMetadata.totalTrackCount)
        val extras = item.mediaMetadata.extras!!
        assertEquals("id", extras.getString("bookId"))
        assertEquals(17, extras.getInt("pageIndex"))
        assertArrayEquals(doubleArrayOf(0.5, 1.75), extras.getDoubleArray(KEY_WORD_TIMESTAMPS), 0.0)
        assertArrayEquals(intArrayOf(0, 5), extras.getIntArray(KEY_WORD_OFFSETS))
    }

    @Test
    fun progressDistinguishesOpeningWindowBookStreamAndChapter() {
        val metadata = TtsBookMetadata(chapterIndex = 1, totalChapters = 4)
        val stream = chunks.map { it.copy(sentenceId = 0L) }
        assertEquals(38, metadata.progress(chunks, 4))
        assertEquals(50, metadata.progress(stream, 4))
        assertEquals(100, metadata.progress(stream, 12))
        assertNull(metadata.progress(StartingSpeech(stream, Any(), CompletableDeferred(), 10), 4))
        assertNull(TtsBookMetadata().progress(chunks, 4))
    }
}
