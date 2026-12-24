package io.github.fpqc.doxa.epubreader

import androidx.annotation.OptIn
import androidx.compose.ui.text.AnnotatedString
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.RenderMode
import io.github.fpqc.doxa.paginatedreader.IPaginator
import io.github.fpqc.doxa.paginatedreader.ParagraphBlock
import io.github.fpqc.doxa.paginatedreader.TtsWordHighlight
import io.github.fpqc.doxa.paginatedreader.localRangeFor
import io.github.fpqc.doxa.paginatedreader.ttsWordHighlightFromState
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(UnstableApi::class)
class TtsCrossPageFollowTest {
    private val speech = TtsState(
        chapterIndex = 3,
        sourceCfi = "passage",
        startOffsetInSource = 2,
        currentWordSourceCfi = "word",
        currentWordStartOffset = 12,
        currentWordEndOffset = 15,
    )

    @Test
    fun `word position takes priority and incomplete word fields fall back together`() {
        assertEquals("word" to 12, activeSpeechPosition(speech))
        assertEquals("passage" to 2, activeSpeechPosition(speech.copy(currentWordSourceCfi = " ")))
        assertEquals("passage" to 2, activeSpeechPosition(speech.copy(currentWordStartOffset = -1)))
        assertNull(activeSpeechPosition(speech.copy(currentWordSourceCfi = null, startOffsetInSource = -1)))
    }

    private fun target(
        state: TtsState,
        paginator: IPaginator,
        follow: Boolean = true,
        mode: RenderMode = RenderMode.PAGINATED,
    ) = resolveTtsFollowTargetSpread(follow, mode, state, paginator, 3, false, 10)

    @Test
    fun `only crossing the page boundary changes the target within a passage`() {
        val paginator = mockk<IPaginator>()
        every { paginator.findPageForCfiAndOffset(3, "passage", any()) } answers {
            if (thirdArg<Int>() < 20) 4 else 5
        }
        val passage = speech.copy(currentWordSourceCfi = "passage")
        assertEquals(4, target(passage, paginator))
        assertEquals(4, target(passage.copy(currentWordStartOffset = 16), paginator))
        assertEquals(5, target(passage.copy(currentWordStartOffset = 20), paginator))
    }

    @Test
    fun `inactive follow vertical mode and stale chapters skip page lookup`() {
        val paginator = mockk<IPaginator>()
        assertNull(target(speech, paginator, follow = false))
        assertNull(target(speech, paginator, mode = RenderMode.VERTICAL_SCROLL))
        assertNull(target(speech.copy(chapterIndex = 4), paginator))
    }

    @Test
    fun `word range clips to the matching chapter and block slice`() {
        val slice = ParagraphBlock(AnnotatedString("hello"), cfi = "word", blockIndex = 7, startCharOffsetInSource = 10)
        val word = TtsWordHighlight(3, "word", 12, 18)
        assertEquals(2 until 5, word.localRangeFor(3, slice))
        assertEquals(0 until 2, word.copy(wordStart = 8, wordEnd = 12).localRangeFor(3, slice))
        assertNull(word.copy(wordStart = 15).localRangeFor(3, slice))
        assertNull(word.localRangeFor(4, slice))
        assertNull(word.localRangeFor(null, slice))
        assertNull(word.localRangeFor(3, slice.copy(cfi = "other")))
    }

    @Test
    fun `only active book speech with a complete word range produces a highlight`() {
        fun highlight(state: TtsState) = ttsWordHighlightFromState(state, 3, true, false)
        assertEquals(TtsWordHighlight(3, "word", 12, 15), highlight(speech))
        assertNull(ttsWordHighlightFromState(speech, 3, activeForBook = false, mediaOverlayActive = false))
        assertNull(ttsWordHighlightFromState(speech, 3, activeForBook = true, mediaOverlayActive = true))
        assertNull(highlight(speech.copy(sessionEndedByStop = true)))
        assertNull(highlight(speech.copy(sessionFinished = true)))
        assertNull(highlight(speech.copy(currentWordEndOffset = 12)))
        assertNull(highlight(speech.copy(currentWordEndOffset = -1)))
    }
}
