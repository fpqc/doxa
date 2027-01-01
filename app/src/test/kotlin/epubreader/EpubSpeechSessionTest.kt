package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class EpubSpeechSessionTest {
    private val live = mutableStateOf(TtsState())
    private val session = EpubSpeechSession("book", mutableStateOf(null), mutableStateOf(null), live)
    private val passage = EpubSpeechStart(listOf(TtsChunk("next", "cfi", 3, sentenceId = 5L shl 32)), 0)

    @Test fun retargetChecksTheLiveReaderAfterPreparation() {
        val reading = TtsState(bookId = "book", playbackSource = "READER", isPlaying = true)
        live.value = reading
        assertTrue(session.canRetarget("Title"))
        live.value = reading.copy(sessionEndedByStop = true)
        assertFalse(session.canRetarget("Title"))
        live.value = reading.copy(sessionFinished = true)
        assertFalse(session.canRetarget("Title"))
        live.value = reading.copy(bookId = "other")
        assertFalse(session.canRetarget("Title"))
        live.value = TtsState()
        assertFalse(session.canRetarget("Title"))
    }

    @Test fun pageFollowsSilentChapterButSelectionKeepsExplicitSource() = runTest {
        val request = ReaderSpeechRequests.next()
        assertSame(passage, session.resolve(request, null, { true }) { passage })
        assertEquals(5, session.pendingSource)
        assertSame(passage, session.resolve(request, 2, { true }) { passage })
        assertEquals(2, session.pendingSource)
        session.ended()
        assertNull(session.pendingSource)
    }

    @Test fun delayedPageCannotReplaceSelectedSourceOrCancelNewStart() = runTest {
        val first = ReaderSpeechRequests.next()
        session.begin(first, SpeechPosition.Page(2))
        val gate = CompletableDeferred<EpubSpeechStart>()
        val late = async(start = CoroutineStart.UNDISPATCHED) {
            session.sync.prepareStart(first) {
                session.resolve(first, null, { true }) { gate.await() } != null
            }
        }
        val next = ReaderSpeechRequests.next()
        val target = SpeechPosition.Passage(2, "cfi", 3, false)
        session.begin(next, target)
        assertSame(passage, session.resolve(next, 2, { true }) { passage })
        gate.complete(passage)
        late.await()
        assertEquals(2, session.pendingSource)
        assertEquals(SyncPhase.Starting(target, true), session.sync.state.phase)
    }

    @Test fun replacementDuringPreparationRejectsOldProjection() = runTest {
        val request = ReaderSpeechRequests.next()
        var current = true
        assertNull(session.resolve(request, 2, { current }) { current = false; passage })
        assertNull(session.pendingSource)
        assertNull(session.resolve(request, 2, { current }) { error("obsolete projection") })
    }
}
