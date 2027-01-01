package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.shared.SharedListeningActivity
import io.github.fpqc.doxa.shared.SharedNowListeningBarState
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubPlaybackChromeTest {
    @Test fun speechReturnOnlyUsesThePendingSourceForTheCurrentActiveBook() {
        val speech = TtsState(playbackSource = "READER", bookId = "one", bookTitle = "Book", sourceCfi = "a")
        fun TtsState.target(sync: Boolean = false, blocked: Boolean = false) =
            returnChapter("one", "Book", 7, sync, blocked)

        assertEquals(7, speech.target())
        assertEquals(0, speech.copy(chapterIndex = 0).target())
        assertNull(speech.copy(bookId = "another").target())
        assertNull(speech.copy(sessionEndedByStop = true).target())
        assertNull(speech.copy(sessionFinished = true).target())
        assertNull(speech.target(sync = true))
        assertNull(speech.target(blocked = true))
    }

    @Test fun syncedPauseRecordsHoldBeforeTransportAndResumeGoesThroughSyncOnly() {
        val transport = mockk<TtsController>()
        val actions = mutableListOf<Any>()
        every { transport.pause() } answers { actions += "pause" }
        every { transport.resume() } answers { actions += "resume" }
        transport.toggleReaderSpeech(playing = true, sync = true) { actions.add(it) }
        transport.toggleReaderSpeech(playing = false, sync = true) { actions.add(it) }
        assertEquals(listOf(SyncEvent.Pause, "pause", SyncEvent.Play), actions)
        actions.clear()
        transport.toggleReaderSpeech(playing = true, sync = false) { error("unexpected Sync") }
        transport.toggleReaderSpeech(playing = false, sync = false) { error("unexpected Sync") }
        assertEquals(listOf("pause", "resume"), actions)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun narrationHasNoSecondTransportAndAListenSessionRevealsForFourSeconds() = runTest {
        val current = mutableStateOf<SharedNowListeningBarState?>(SharedNowListeningBarState(
            SharedListeningActivity.LISTEN_NARRATION, "book", "Title", null, true, false, 0f, emptySet(),
        ))
        val action = mutableStateOf<() -> Unit>({ error("unexpected transport command") })
        val listen = EpubReaderListenUi(current, action, action, action, action, action, action)
        assertNull(listen.session)
        assertFalse(listen.revealBar)
        current.value = current.value!!.copy(activity = SharedListeningActivity.IMPORTED_AUDIOBOOK)
        val reveal = launch { listen.revealOnEntry() }
        advanceTimeBy(3_999L)
        assertTrue(listen.revealBar)
        current.value = current.value!!.copy(progress = 0.75f)
        advanceTimeBy(1L)
        testScheduler.runCurrent()
        assertTrue(reveal.isCompleted)
        assertFalse(listen.revealBar)
        assertEquals(0.75f, listen.session?.progress)
    }
}
