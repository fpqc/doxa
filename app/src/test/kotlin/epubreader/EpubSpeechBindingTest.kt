package io.github.fpqc.doxa.epubreader

import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class EpubSpeechBindingTest {
    private val previousReader = ReaderSpeechRequests.visible
    private val previousInterruption = ReaderSpeechRequests.interruptedBook
    private val controller = ReadAloudSyncController()
    private val permission = PendingSpeechPermission()
    private var active = true
    private var controls = false
    private var page = 4
    private var state = TtsState(bookId = "book", playbackSource = "READER", isPlaying = true)
    private val actions = mutableListOf<SyncAction>()
    private val binding = EpubSpeechBinding(
        "book", controller, permission, { active }, { controls }, { SpeechPosition.Page(page) }, { state }
    ) { actions.addAll(controller.dispatch(it)) }

    @After
    fun restoreRegistry() {
        ReaderSpeechRequests.visible = previousReader
        ReaderSpeechRequests.interruptedBook = previousInterruption
    }

    @Test fun legacyTitleOnlyAdoptsControlsWithoutRestoringAnIdentifiedHold() {
        controls = true
        binding.attach()
        binding.detach()
        state = state.copy(bookId = null, bookTitle = "Old", isPlaying = false, chapterIndex = 0)
        controls = false
        binding.attach()
        assertEquals(SyncPhase.Inactive, controller.state.phase)
        binding.reconcile(state, "Other")
        assertEquals(SyncPhase.Inactive, controller.state.phase)
        binding.reconcile(state, "Old")
        assertEquals(SyncPhase.Paused, controller.state.phase)
        assertEquals(listOf(SyncAction.Silence), actions)
    }

    @Test fun openingAndClosingOnceKeepsOneResumeAcrossObserverAndEffect() {
        controls = true
        binding.attach()
        binding.attach()
        binding.reconcile(state, "Title")
        controls = false
        binding.reconcile(state, "Title")
        binding.reconcile(state, "Title")
        assertEquals(listOf(SyncAction.Silence, SyncAction.Resume), actions)
    }

    @Test fun detachedCallbacksCannotRestartOrRetargetTheReader() {
        binding.attach()
        binding.detach()
        val afterExit = controller.state
        controls = true
        binding.reconcile(state, "Book")
        binding.pause()
        binding.stop()
        binding.interruption(true)
        binding.ready(ReaderSpeechRequests.current())
        assertFalse(binding.externalPlay())
        assertFalse(binding.suppressPlayback)
        assertEquals(afterExit, controller.state)
        assertTrue(actions.isEmpty())
    }

    @Test
    fun inactiveScreenDoesNotClaimTheSessionOrHandlePlay() {
        active = false
        binding.attach()
        assertSame(previousReader, ReaderSpeechRequests.visible)
        assertFalse(binding.externalPlay())
        assertFalse(binding.suppressPlayback)
    }

    @Test
    fun onlyTheOwningBindingCanInvalidatePendingWork() {
        binding.attach()
        val token = ReaderSpeechRequests.current()
        val replacement = EpubSpeechBinding(
            "other", ReadAloudSyncController(), PendingSpeechPermission(), { true }, { false },
            { error("unrelated book") }, { state }, { error("unrelated playback") }
        )
        replacement.attach()
        binding.detach()
        assertSame(replacement, ReaderSpeechRequests.visible)
        assertTrue(ReaderSpeechRequests.valid(token))
        replacement.detach()
        replacement.detach()
        assertEquals(token + 1, ReaderSpeechRequests.current())
        assertNull(ReaderSpeechRequests.visible)
    }

    @Test
    fun pausedSessionReattachesToTheHeldPassageAndReadsLatestPage() {
        controls = true
        binding.attach()
        assertEquals(listOf(SyncAction.Silence), actions)
        binding.detach()
        state = state.copy(isPlaying = false)
        controls = false
        page = 6
        binding.attach()
        val load = actions.last() as SyncAction.Load
        assertEquals(SpeechPosition.Page(6), load.position)
        assertTrue(load.play)
    }

    @Test
    fun replacementSessionDoesNotRestoreAnOldHold() {
        controls = true
        binding.attach()
        binding.detach()
        ReaderSpeechRequests.next()
        state = state.copy(isPlaying = false)
        controls = false
        binding.attach()
        assertEquals(SyncPhase.Paused, controller.state.phase)
        assertEquals(listOf(SyncAction.Silence), actions)
    }

    @Test
    fun detachPreservesOnlyTheCurrentPermissionCallback() {
        var starts = 0
        repeat(2) { attempt ->
            binding.attach()
            permission.queue { starts++ }
            binding.detach()
            if (attempt == 1) ReaderSpeechRequests.invalidate()
            permission.complete()
            permission.complete()
            assertEquals(1, starts)
        }
    }

    @Test
    fun obsoleteReadyCannotCompleteAReplacementStart() {
        binding.attach()
        val old = ReaderSpeechRequests.next()
        val current = ReaderSpeechRequests.next()
        controller.dispatch(SyncEvent.Start(SpeechPosition.Page(8)))
        binding.ready(old)
        assertTrue(controller.state.phase is SyncPhase.Starting)
        binding.ready(current)
        assertEquals(SyncPhase.Playing, controller.state.phase)
    }

    @Test
    fun returningFocusAndExternalPlayRespectVisibleControls() {
        ReaderSpeechRequests.interruptedBook = "book"
        binding.attach()
        assertTrue(binding.suppressPlayback)
        binding.interruption(false)
        assertFalse(binding.suppressPlayback)
        controls = true
        assertTrue(binding.externalPlay())
        assertTrue(binding.suppressPlayback)
        binding.pause()
        assertFalse((controller.state.phase as SyncPhase.Held).resumeOnClose)
        binding.stop()
        assertEquals(SyncPhase.Inactive, controller.state.phase)
    }
}
