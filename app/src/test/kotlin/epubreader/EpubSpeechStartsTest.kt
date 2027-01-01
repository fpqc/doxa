package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.ReaderAutoScrollSession
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class EpubSpeechStartsTest {
    @Test fun selectionKeepsItsSourceAcrossPermissionAndViewportChanges() {
        var chapter = 2
        val target = selectedSpeechPassage("cfi", 17, null, false) { chapter }
        var submitted: SpeechPosition.Passage? = null
        val permission = PendingSpeechPermission()
        permission.queue { submitted = target }
        chapter = 6
        permission.complete()
        assertEquals(SpeechPosition.Passage(2, "cfi", 17, false), submitted)
        assertEquals(6, selectedSpeechPassage("next", 3, null, false) { chapter }?.chapter)
    }

    @Test fun explicitSourcesWinAndWholeChunksNeverGuessAChapter() {
        for (whole in listOf(true, false)) {
            assertEquals(SpeechPosition.Passage(0, "cfi", 8, whole),
                selectedSpeechPassage("cfi", 8, 0, whole) { error("already have chapter") })
        }
        assertNull(selectedSpeechPassage("cfi", 8, null, true) { error("no fallback for Sync") })
        assertNull(selectedSpeechPassage("cfi", 8, null, false) { null })
    }

    @Test fun retargetAfterPermissionChecksOwnershipAndKeepsTheOriginalPassage() = runTest {
        val session = EpubSpeechSession("id", mutableStateOf(null), mutableStateOf(null), mutableStateOf(TtsState()))
        val follow = EpubSpeechFollow(true, mutableStateOf(SpeechViewport.Attached))
        val viewport = mockk<EpubViewport>()
        every { viewport.paginator } returns null
        val surface = mockk<EpubSpeechSurface>(relaxUnitFun = true)
        every { surface.speechSession } returns session
        every { surface.speechFollow } returns follow
        every { surface.viewport } returns viewport
        val scroll = ReaderAutoScrollSession(this)
        val starts = EpubSpeechStarts(
            surface, this, scroll, session.permission::queue, mockk(), mockk(), null, mockk(), mockk(), mockk(),
        )
        val passage = SpeechPosition.Passage(4, "cfi", 9, true)
        mockkObject(PlaybackHandoff)
        try {
            var allowed = true
            every { PlaybackHandoff.canPublish(PlaybackHost.SPEECH) } answers { allowed }
            scroll.start()
            starts.retarget(passage)
            assertFalse(scroll.active)
            allowed = false
            val queued = ReaderSpeechRequests.current()
            session.permission.complete()
            assertEquals(queued, ReaderSpeechRequests.current())
            assertEquals(SyncPhase.Inactive, session.sync.state.phase)
            verify(exactly = 0) { surface.enterSyncedReading() }

            allowed = true
            starts.retarget(passage)
            session.permission.complete()
            assertSame(passage, (session.sync.state.phase as SyncPhase.Starting).target)
            verify(exactly = 1) { surface.enterSyncedReading() }
            verify(exactly = 0) { PlaybackHandoff.claim(any()) }
        } finally {
            unmockkObject(PlaybackHandoff)
        }
    }
}
