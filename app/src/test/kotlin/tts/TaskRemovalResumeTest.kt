package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.SourceResume
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.SpeechRange
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import org.junit.Assert.*
import org.junit.Test

class TaskRemovalResumeTest {
    private val unit = TtsChunk("Next", "/4", 15, sentenceId = 3L shl 32, authored = SpeechRange(412, 416, null))
    private val playing = TtsPlaybackManager.TtsState(isPlaying = true, bookStream = true,
        chapterIndex = 3, bookId = "book", currentChunkIndex = 1, playbackSource = "READER",
        sourceCfi = "/4", startOffsetInSource = 15, currentWordStartOffset = 17)
    private fun save(state: TtsPlaybackManager.TtsState = playing, attached: Boolean = true) =
        TaskRemovalResume.checkpoint(state, listOf(unit.copy(sentenceId = 1L), unit), attached)

    @Test fun savesAuthoredUtteranceStartAcrossChapterBoundary() {
        assertEquals(SourcePoint(3, 412), save())
        val resume = requireNotNull(TaskRemovalResume.decode("123:3:412", 122))
        assertEquals(save(), SourceResume.seed(resume.locator, resume.cfi))
    }

    @Test fun rejectsStaleOrUnrelatedAudio() {
        assertNull(save(attached = false))
        assertNull(save(playing.copy(playbackSource = "AUDIOBOOK_TTS")))
        assertNull(save(playing.copy(bookStream = false)))
        assertNull(save(playing.copy(isPlaying = false)))
        assertNull(save(playing.copy(currentChunkIndex = 0)))
        assertNull(save(playing.copy(currentChunkIndex = -1)))
        assertNull(save(playing.copy(sourceCfi = "/6")))
        assertNull(save(playing.copy(startOffsetInSource = 1)))
        assertNull(save(playing.copy(sessionFinished = true)))
        assertNull(TaskRemovalResume.checkpoint(playing, listOf(unit, unit.copy(authored = null)), true))
    }

    @Test fun newerPositionsAndCorruptSnapshotsAreNeverOverridden() {
        assertNull(TaskRemovalResume.decode("123:3:412", 124))
        assertNull(TaskRemovalResume.decode("123:3:412", 123))
        assertNull(TaskRemovalResume.decode("123:3:-1", 111))
        assertNull(TaskRemovalResume.decode("123:3", 111))
    }

    @Test fun checkpointsOnParagraphChangesAndLongBlockBoundariesButNotWords() {
        val writer = SpeechCheckpointWriter()
        fun next(start: Int, block: String = "/4", word: Int = 10): SourcePoint? {
            val chunk = unit.copy(sourceCfi = block, authored = SpeechRange(start, start + 4, null))
            return writer.next(playing.copy(sourceCfi = block, currentWordStartOffset = word), listOf(unit, chunk))
        }
        assertEquals(SourcePoint(3, 10), next(10))
        assertNull(next(10, word = 12))
        assertNull(next(210))
        assertEquals(SourcePoint(3, 1010), next(1010))
        assertEquals(SourcePoint(3, 1100), next(1100, "/6"))
        assertEquals(SourcePoint(3, 1010), next(1010))
        assertEquals(SourcePoint(3, 10), next(10))
        assertEquals(SourcePoint(3, 40), next(40, ""))
        assertNull(next(40, "", word = 45))
        assertEquals(SourcePoint(3, 80), next(80, ""))
    }
}
