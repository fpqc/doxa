package io.github.fpqc.doxa

import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.SpeechRange
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.tts.TaskRemovalResume
import io.github.fpqc.doxa.tts.TtsPlaybackManager
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class TaskResumeTest {
    @Test fun dismissedSpeechIsConsumedOnceForItsOwnBook() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val row = RecentFileItem(id, "file:///test.epub", FileType.EPUB, "test.epub", 1)
        val unit = TtsChunk("Next", "/4", 15, sentenceId = 3L shl 32, authored = SpeechRange(412, 416, null))
        val state = TtsPlaybackManager.TtsState(isPlaying = true, bookStream = true, chapterIndex = 3,
            bookId = id, currentChunkIndex = 0, playbackSource = "READER", sourceCfi = "/4", startOffsetInSource = 15)
        try {
            TaskRemovalResume.save(context, state, listOf(unit))
            assertNull(TaskRemovalResume.take(context, row.copy(bookId = "$id-other")))
            val point = requireNotNull(TaskRemovalResume.take(context, row))
            assertEquals(SourcePoint(3, 412), SourceResume.seed(point.locator, point.cfi))
            assertNull(TaskRemovalResume.take(context, row))
            TaskRemovalResume.save(context, state, listOf(unit))
            assertNull(TaskRemovalResume.take(context, row.copy(readingPositionModifiedTimestamp = Long.MAX_VALUE)))
        } finally {
            TaskRemovalResume.take(context, row)
        }
    }
}
