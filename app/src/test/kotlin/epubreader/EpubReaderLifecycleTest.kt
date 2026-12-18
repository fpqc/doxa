package io.github.fpqc.doxa.epubreader

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class EpubReaderLifecycleTest {
    private val owner = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }
    private val events = mutableListOf<String>()
    private fun actions(mode: String, follow: Boolean, gate: CompletableDeferred<Unit>? = null) =
        ReaderLifecycleActions(
            followsSpeech = follow,
            flush = { events += "$mode $it" },
            saveSpeech = {
                events += "start"
                gate?.await()
                events += "saved"
            },
            locateSpeech = { events += "locate" },
            cancelAutoScrollResume = { events += "cancel" },
        )

    @Test fun stopRetriesTheLatestViewportWhileSpeechIsSuspended() = runTest {
        val gate = CompletableDeferred<Unit>()
        var active = actions("page", true, gate)
        val observer = ReaderPositionObserver(this) { active }
        observer.onStateChanged(owner, Lifecycle.Event.ON_PAUSE)
        assertEquals(listOf("page lifecycle_pause"), events)
        testScheduler.runCurrent()
        active = actions("vertical", true)
        observer.onStateChanged(owner, Lifecycle.Event.ON_STOP)
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(listOf("page lifecycle_pause", "start", "vertical lifecycle_stop", "saved"), events)
    }

    @Test fun detachedViewportNeverSavesOrLocatesSpeech() = runTest {
        val observer = ReaderPositionObserver(this) { actions("vertical", false) }
        owner.lifecycle.addObserver(observer)
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        owner.lifecycle.currentState = Lifecycle.State.CREATED
        testScheduler.runCurrent()
        owner.lifecycle.currentState = Lifecycle.State.RESUMED
        observer.detach(owner.lifecycle)
        owner.lifecycle.currentState = Lifecycle.State.DESTROYED
        assertEquals(listOf("vertical lifecycle_pause", "vertical lifecycle_stop"), events)
    }

    @Test fun resumeCancelsAnObsoleteSaveBeforeLocatingSpeech() = runTest {
        val gate = CompletableDeferred<Unit>()
        val observer = ReaderPositionObserver(this) { actions("page", true, gate) }
        observer.onStateChanged(owner, Lifecycle.Event.ON_PAUSE)
        testScheduler.runCurrent()
        observer.onStateChanged(owner, Lifecycle.Event.ON_RESUME)
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(listOf("page lifecycle_pause", "start", "locate"), events)
    }

    @Test fun outgoingBookCannotFinishItsSpeechSaveAfterDetaching() = runTest {
        val gate = CompletableDeferred<Unit>()
        val observer = ReaderPositionObserver(this) { actions("old", true, gate) }
        observer.onStateChanged(owner, Lifecycle.Event.ON_PAUSE)
        testScheduler.runCurrent()
        observer.detach(owner.lifecycle)
        gate.complete(Unit)
        testScheduler.runCurrent()
        assertEquals(listOf("old lifecycle_pause", "start"), events)
    }
}
