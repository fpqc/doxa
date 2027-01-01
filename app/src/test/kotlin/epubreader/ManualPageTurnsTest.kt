package io.github.fpqc.doxa.epubreader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ManualPageTurnsTest {
    private val sync = ReadAloudSyncController()
    private val actions = mutableListOf<SyncAction>()
    private fun send(event: SyncEvent) { actions += sync.dispatch(event) }

    @Test fun obsoleteSettleCannotRedirectANewerTurn() = runTest {
        val idle = CompletableDeferred<Unit>()
        var page = 3
        var browsed = 0
        var enabled = false
        val turns = ManualPageTurns(this, null, sync, ::send, { browsed++ }, { enabled }, { page }) { idle.await() }
        assertNull(turns.begin())
        enabled = true
        sync.dispatch(SyncEvent.Enable(true, true))
        turns.finish(turns.begin())
        runCurrent()
        page = 4
        val second = turns.begin()
        idle.complete(Unit)
        runCurrent()
        assertEquals(listOf(SyncAction.Silence), actions)
        page = 5
        turns.finish(second)
        runCurrent()
        assertEquals(SpeechPosition.Page(5), (actions.last() as SyncAction.Load).position)
        assertEquals(3, browsed)
    }

    @Test fun spreadChangeBeforeReleaseResumesOnceAndTheNextDragCanRetarget() = runTest {
        var page = 3
        fun turns() = ManualPageTurns(this, null, sync, ::send, {}, { true }, { page }) {}
        sync.dispatch(SyncEvent.Enable(true, true))
        val old = turns()
        val drag = old.begin()
        page = 8
        val replacement = turns()
        old.dispose(replacement)
        assertEquals(listOf(SyncAction.Silence, SyncAction.Resume), actions)
        val next = replacement.begin()
        old.finish(drag)
        runCurrent()
        assertTrue(sync.state.phase is SyncPhase.Turning)
        page = 10
        replacement.finish(next)
        runCurrent()
        assertEquals(listOf(SyncAction.Silence, SyncAction.Resume, SyncAction.Silence), actions.dropLast(1))
        assertEquals(SpeechPosition.Page(10), (actions.last() as SyncAction.Load).position)
        replacement.dispose()
    }

    @Test fun newLayoutAbandonsOldDestinationAndLateRelease() = runTest {
        val idle = CompletableDeferred<Unit>()
        var page = 2
        val turns = ManualPageTurns(this, null, sync, ::send, {}, { true }, { page }) { idle.await() }
        sync.dispatch(SyncEvent.Enable(true, true))
        turns.finish(turns.begin())
        runCurrent()
        page = 9
        val next = ManualPageTurns(this, null, sync, ::send, {}, { true }, { page }) {}
        turns.dispose(next)
        idle.complete(Unit)
        runCurrent()
        assertEquals(listOf(SyncAction.Silence, SyncAction.Resume), actions)
        assertTrue(sync.state.phase is SyncPhase.Playing)
    }

    @Test fun exitingTheReaderCancelsTheIdleWaitWithoutResumingSpeech() = runTest {
        val idle = CompletableDeferred<Unit>()
        val turns = ManualPageTurns(this, null, sync, ::send, {}, { true }, { 2 }) { idle.await() }
        sync.dispatch(SyncEvent.Enable(true, true))
        turns.finish(turns.begin())
        runCurrent()
        turns.dispose()
        runCurrent()
        assertEquals(listOf(SyncAction.Silence), actions)
    }
}
