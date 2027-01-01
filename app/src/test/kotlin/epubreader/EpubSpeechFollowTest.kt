package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubSpeechFollowTest {
    private val saved = mutableStateOf(SpeechViewport.Attached)
    private val follow = EpubSpeechFollow(false, saved)

    @Test fun nextSentenceInSameParagraphRetiresLookupButAllowsFreshReturn() = runTest {
        val live = mutableStateOf(TtsState(
            playbackSource = "READER", bookId = "a", chapterIndex = 3,
            sourceCfi = "paragraph", startOffsetInSource = 12,
        ))
        follow.returnToSpeech()
        val request = requireNotNull(follow.pending)
        val gate = CompletableDeferred<Locator>()
        val old = async(start = CoroutineStart.UNDISPATCHED) {
            val start = live.value
            val position = start.resolveEpubSpeechPosition(null) { _, _ -> gate.await() }
            position.takeIf { request.currentFor(start, live.value) }
        }
        live.value = live.value.copy(startOffsetInSource = 300)
        gate.complete(Locator(3, 0, 0))
        assertNull(old.await())
        assertTrue(request.current)
        val start = live.value
        assertTrue(request.currentFor(start, start.copy(currentWordStartOffset = 309)))
        assertFalse(request.currentFor(start, start.copy(playbackSource = "AUDIOBOOK_TTS")))
        assertFalse(request.currentFor(start, start.copy(bookId = "b")))
        assertTrue(request.currentFor(start, live.value))
    }

    @Test fun delayedVerticalLookupLosesAuthorityOnHandoffStopOrDetach() = runTest {
        val start = TtsState(
            playbackSource = "READER", bookId = "a", chapterIndex = 3,
            sourceCfi = "paragraph", startOffsetInSource = 12,
        )
        val live = mutableStateOf(start)
        val ready = CompletableDeferred<Unit>()
        val old = async(start = CoroutineStart.UNDISPATCHED) {
            ready.await()
            follow.currentFor(start, live.value)
        }
        live.value = start.copy(playbackSource = "AUDIOBOOK_TTS")
        ready.complete(Unit)
        assertFalse(old.await())
        assertFalse(follow.currentFor(start, start.copy(bookId = "b")))
        assertFalse(follow.currentFor(start, start.copy(sessionEndedByStop = true)))
        assertTrue(follow.currentFor(start, start.copy(currentWordStartOffset = 16)))
        follow.browse(active = true)
        assertFalse(follow.currentFor(start, start))
    }

    @Test fun newSpeechStartRetiresReturnEvenAtIdenticalLocation() {
        follow.returnToSpeech()
        val stale = requireNotNull(follow.pending)
        follow.start()
        assertFalse(stale.current)
        assertNull(follow.pending)
        assertTrue(follow.follows)
        assertFalse(follow.syncState.value)
    }

    @Test fun detachedAcrossResumeAndRecreationUntilExplicitReturn() {
        assertTrue(follow.followsPages(showBars = true))
        follow.restore()
        val stale = requireNotNull(follow.pending)
        follow.browse(active = true)
        assertFalse(stale.current)
        follow.resume()
        assertNull(follow.pending)
        val recreated = EpubSpeechFollow(false, saved)
        recreated.restore()
        assertFalse(recreated.follows)
        assertNull(recreated.pending)
        recreated.returnToSpeech()
        assertTrue(requireNotNull(recreated.pending).current)
        assertFalse(recreated.syncState.value)
        assertTrue(recreated.followsPages(showBars = true))
    }

    @Test fun completionOnlyConsumesItsOwnAttemptAndRestoreHappensOnce() {
        follow.resume()
        val first = requireNotNull(follow.pending)
        follow.restore()
        assertTrue(first.current)
        follow.resume()
        val second = requireNotNull(follow.pending)
        assertFalse(first.current)
        first.finish()
        assertTrue(second.current)
        second.finish()
        follow.restore()
        assertNull(follow.pending)
    }

    @Test fun syncKeepsAttachmentButHoldsPageFollowUnderControls() {
        follow.browse(active = false)
        assertTrue(follow.follows)
        follow.browse(active = true)
        follow.sync(true)
        val locate = requireNotNull(follow.pending)
        assertEquals(EpubSpeechFollow.Reason.Overlay, locate.reason)
        follow.browse(active = true)
        assertTrue(locate.current)
        assertFalse(follow.followsPages(showBars = true))
        assertTrue(follow.followsPages(showBars = false))
        follow.cancel()
        assertFalse(locate.current)
        follow.sync(false)
        assertTrue(follow.followsPages(showBars = true))
        assertNull(follow.pending)
    }
}
