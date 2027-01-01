package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.shared.LocalTtsInterruptionAction
import io.github.fpqc.doxa.shared.LocalTtsInterruptionEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceSpeechFocusTest {
    private var generation = 1
    private var granted = false
    private var requests = 0
    private val spoken = mutableListOf<LocalTtsUtterance>()
    private val failures = mutableListOf<LocalTtsUtterance>()
    private val held = LocalTtsUtterance(1, 5, 22)

    private fun TestScope.focus() = DeviceSpeechFocus(
        this, { generation == it }, { requests++; granted },
        { spoken.add(it) }, { failures.add(it) }, StandardTestDispatcher(testScheduler),
    )

    @Test fun gainAndRetryCannotBothResumeTheSameSentence() = runTest {
        val focus = focus()
        focus.hold(held)
        advanceTimeBy(601)
        granted = true
        focus.resumeHeld()
        advanceTimeBy(1000)
        assertEquals(listOf(held), spoken)
        assertEquals(2, requests)
        assertTrue(failures.isEmpty())
    }

    @Test fun heldRequestExpiresAfterTwoAttemptsAndWillNotReplay() = runTest {
        val focus = focus()
        focus.hold(held)
        advanceTimeBy(1200)
        assertTrue(failures.isEmpty())
        runCurrent()
        assertEquals(listOf(held), failures)
        granted = true
        focus.resumeHeld()
        assertTrue(spoken.isEmpty())
        assertEquals(2, requests)
    }

    @Test fun replacementAndExplicitPauseBothSuppressDelayedFocusRequests() = runTest {
        val focus = focus()
        focus.hold(held)
        generation++
        granted = true
        advanceTimeBy(1300)
        focus.hold(held.copy(generation = generation))
        focus.reset()
        advanceTimeBy(1300)
        assertEquals(0, requests)
        assertTrue(spoken.isEmpty())
        assertTrue(failures.isEmpty())
    }

    @Test fun focusGainAfterOwnerChangeCannotResumeSpeech() = runTest {
        val focus = focus()
        assertEquals(LocalTtsInterruptionAction.PAUSE, focus.transition(LocalTtsInterruptionEvent.Began(true)))
        focus.reset()
        assertEquals(LocalTtsInterruptionAction.NONE, focus.transition(LocalTtsInterruptionEvent.Ended(true)))
        focus.transition(LocalTtsInterruptionEvent.Began(true))
        assertEquals(LocalTtsInterruptionAction.RESUME, focus.transition(LocalTtsInterruptionEvent.Ended(true)))
    }
}
