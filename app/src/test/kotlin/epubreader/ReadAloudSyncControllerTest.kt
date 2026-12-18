package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import org.junit.Assert.*
import org.junit.Test

class ReadAloudSyncControllerTest {
    private val sync = ReadAloudSyncController()
    private val origin = SpeechPosition.Page(4)
    private val next = SpeechPosition.Page(5)
    private fun send(event: SyncEvent) = sync.dispatch(event)
    private fun open(playing: Boolean = true, position: SpeechPosition = origin) {
        send(SyncEvent.Adopt(playing))
        send(SyncEvent.Open(position))
    }

    @Test fun emptyOrSupersededStartOnlyAbandonsItsOwnTransition() {
        send(SyncEvent.Start(origin))
        sync.trackStart(12)
        send(SyncEvent.Start(next))
        sync.trackStart(13)
        sync.abandonStart(12)
        assertEquals(SyncPhase.Starting(next, true), sync.state.phase)
        sync.abandonStart(13)
        assertEquals(SyncPhase.Inactive, sync.state.phase)
    }

    @Test fun restoringAnArmedHoldResumesWithoutReplayingTheDetachedLoad() {
        send(SyncEvent.Start(next))
        send(SyncEvent.Open(origin))
        val stale = sync.state.request
        sync.detach(20)
        sync.restoreHold(20, samePausedSession = true)
        send(SyncEvent.Adopt(false))
        send(SyncEvent.Open(next))
        send(SyncEvent.Ready(stale))
        assertEquals(listOf(SyncAction.Resume), send(SyncEvent.Close(origin)))
    }

    @Test fun explicitTransportWhileDetachedDisarmsTheHold() {
        open()
        sync.detach(20)
        sync.restoreHold(21, samePausedSession = true)
        open(false)
        assertTrue(send(SyncEvent.Close(origin)).isEmpty())
    }

    @Test fun permissionContinuationSurvivesOnlyItsOwnDetachAndRunsOnce() {
        val permission = PendingSpeechPermission()
        var selectedOffset = 0
        permission.queue { selectedOffset += 17 }
        val old = ReaderSpeechRequests.current()
        permission.onDetach(old, ReaderSpeechRequests.next())
        permission.complete()
        permission.complete()
        assertEquals(17, selectedOffset)
        permission.queue { selectedOffset++ }
        ReaderSpeechRequests.stop(null)
        val stopped = ReaderSpeechRequests.current()
        permission.onDetach(stopped, ReaderSpeechRequests.next())
        permission.complete()
        assertEquals(17, selectedOffset)
    }

    @Test fun enablingDuringPlaybackClosesControlsWithoutRestartingSpeech() {
        assertEquals(listOf(SyncAction.CloseControls), send(SyncEvent.Enable(active = true, playing = true)))
        assertEquals(SyncPhase.Playing, sync.state.phase)
        send(SyncEvent.Disable)
        assertTrue(send(SyncEvent.Enable(active = false, playing = false)).isEmpty())
        assertEquals(SyncPhase.Inactive, sync.state.phase)
    }

    @Test fun stopAndPauseWinOverDelayedStarts() {
        for (cancel in listOf(SyncEvent.Stop, SyncEvent.Pause)) {
            send(SyncEvent.Start(origin))
            val load = sync.state.request
            send(cancel)
            val after = sync.state
            assertTrue(send(SyncEvent.Ready(load)).isEmpty())
            assertEquals(after, sync.state)
        }
    }

    @Test fun reselectingOriginResumesHeldChunk() {
        open()
        assertEquals(listOf(SyncAction.Resume), send(SyncEvent.Close(origin, selected = true)))
    }

    @Test fun changedPageLoadsPlayingOrPausedAccordingToIntent() {
        for (playing in listOf(true, false)) {
            send(SyncEvent.Detach)
            open(playing)
            assertEquals(listOf(SyncAction.Load(next, sync.state.request + 1, playing)),
                send(SyncEvent.Close(next, selected = true)))
        }
    }

    @Test fun switchingBetweenOverviewSearchAndFormattingRetainsFirstHold() {
        open()
        val held = sync.state
        repeat(3) { assertTrue(send(SyncEvent.Open(next)).isEmpty()) }
        assertEquals(held, sync.state)
        assertEquals(listOf(SyncAction.Resume), send(SyncEvent.Close(origin)))
    }

    @Test fun unchangedVerticalViewportResumesRegardlessOfSpokenChunk() {
        val visible = SpeechPosition.Vertical(2, 5, 13)
        open(position = visible)
        assertEquals(listOf(SyncAction.Resume), send(SyncEvent.Close(visible)))
        send(SyncEvent.Open(visible))
        val moved = visible.copy(offset = 18)
        assertEquals(listOf(SyncAction.Load(moved, sync.state.request + 1, true)), send(SyncEvent.Close(moved)))
    }

    @Test fun appPlayClosesControlsAndResumesTheHeldPassage() {
        open(false)
        assertEquals(listOf(SyncAction.CloseControls, SyncAction.Resume), send(SyncEvent.Play))
        assertTrue(send(SyncEvent.Close(next)).isEmpty())
    }

    @Test fun headphonePlayArmsSilentHoldAndLaterPauseOrStopCancelsIt() {
        for (cancel in listOf(SyncEvent.Pause, SyncEvent.Stop, SyncEvent.Detach)) {
            send(SyncEvent.Detach)
            open(false)
            assertTrue(send(SyncEvent.ExternalPlay).isEmpty())
            assertTrue(sync.suppressPlayback)
            send(cancel)
            assertTrue(send(SyncEvent.Close(origin)).isEmpty())
        }
        open(false)
        send(SyncEvent.ExternalPlay)
        assertEquals(listOf(SyncAction.Resume), send(SyncEvent.Close(origin)))
    }

    @Test fun secondSwipeSupersedesFirstSettleAndRetainsOriginalPage() {
        send(SyncEvent.Adopt(true))
        send(SyncEvent.BeginTurn(origin))
        val first = sync.state.request
        send(SyncEvent.BeginTurn(next))
        assertTrue(send(SyncEvent.Settle(first, next)).isEmpty())
        assertEquals(listOf(SyncAction.Resume), send(SyncEvent.Settle(sync.state.request, origin)))
    }

    @Test fun turnDuringLoadInvalidatesLoadAndStartsAtSettledTarget() {
        send(SyncEvent.Start(origin))
        val load = sync.state.request
        send(SyncEvent.BeginTurn(origin))
        send(SyncEvent.Ready(load))
        assertTrue(sync.state.phase is SyncPhase.Turning)
        assertEquals(listOf(SyncAction.Load(next, sync.state.request + 1, true)),
            send(SyncEvent.Settle(sync.state.request, next)))
        send(SyncEvent.Ready(sync.state.request))
        assertEquals(SyncPhase.Playing, sync.state.phase)
    }

    @Test fun disablingDuringInterruptedLoadReleasesTheOriginalTarget() {
        val target = SpeechPosition.Passage(1, "/6/2", 12, true)
        send(SyncEvent.Start(target))
        send(SyncEvent.BeginTurn(origin))
        val turn = sync.state.request
        assertEquals(listOf(SyncAction.Load(target, turn + 1, true)), send(SyncEvent.Disable))
        send(SyncEvent.Enable(active = true, playing = true))
        assertTrue(send(SyncEvent.Settle(turn, next)).isEmpty())
    }

    @Test fun disablingMidTurnReleasesOnlyAnUncancelledHold() {
        send(SyncEvent.Adopt(true))
        send(SyncEvent.BeginTurn(origin))
        val turn = sync.state.request
        assertEquals(listOf(SyncAction.Resume), send(SyncEvent.Disable))
        assertTrue(send(SyncEvent.Settle(turn, next)).isEmpty())
        send(SyncEvent.Adopt(true))
        send(SyncEvent.BeginTurn(origin))
        send(SyncEvent.Pause)
        assertTrue(send(SyncEvent.Disable).isEmpty())
    }

    @Test fun closeDuringTransientInterruptionWaitsForGainAndRespectsLaterPause() {
        open()
        send(SyncEvent.Interrupted)
        assertTrue(send(SyncEvent.Close(origin)).isEmpty())
        assertEquals(listOf(SyncAction.Resume), send(SyncEvent.FocusReturned))
        send(SyncEvent.Open(origin))
        send(SyncEvent.Interrupted)
        send(SyncEvent.Close(next))
        send(SyncEvent.Pause)
        assertTrue(send(SyncEvent.FocusReturned).isEmpty())
    }

    @Test fun teardownDropsArmedHoldBeforeBackgroundTransport() {
        open()
        assertTrue(send(SyncEvent.Detach).isEmpty())
        assertFalse(sync.suppressPlayback)
        assertTrue(send(SyncEvent.Close(next)).isEmpty())
    }

    @Test fun replacingTheBookReleasesTheHoldWithoutInvalidatingTheNewReaderLoad() {
        open()
        val binding = object : ReaderSpeechRequests.VisibleReader {
            override val bookId = "old"
            override val suppressPlayback get() = sync.suppressPlayback
            override fun stop() { send(SyncEvent.Stop) }
            override fun ready(request: Long) = Unit
            override fun interruption(active: Boolean) = Unit
            override fun externalPlay() = false
            override fun pause() = Unit
        }
        ReaderSpeechRequests.visible = binding
        try {
            val newLoad = ReaderSpeechRequests.next()
            ReaderSpeechRequests.sessionStarting("new", "READER", tagged = true)
            assertTrue(ReaderSpeechRequests.valid(newLoad))
            assertEquals(SyncPhase.Inactive, sync.state.phase)
            assertTrue(send(SyncEvent.Close(next)).isEmpty())
        } finally {
            ReaderSpeechRequests.visible = null
        }
    }

    @Test fun delayedChapterCompletionCannotStartAnotherChapterAfterPause() {
        val completion = io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState(
            completionCount = 1, completionRequest = ReaderSpeechRequests.current()
        )
        ReaderSpeechRequests.invalidate()
        assertNull(completion.completionRequest?.takeIf(ReaderSpeechRequests::valid))
    }

    @Test fun stopInvalidatesExtractionEvenIfAnotherReadStartsBeforeItReturns() {
        val extraction = ReaderSpeechRequests.next()
        ReaderSpeechRequests.stop(null)
        assertFalse(ReaderSpeechRequests.valid(extraction))
        val replacement = ReaderSpeechRequests.next()
        assertFalse(ReaderSpeechRequests.valid(extraction))
        assertTrue(ReaderSpeechRequests.valid(replacement))
    }
}
