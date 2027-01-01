package io.github.fpqc.doxa.epubreader

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EpubAutoScrollSessionTest {
    @Test fun closeBackOrRsvpDuringTemporaryPauseAllowsCleanRestart() = runTest {
        val session = EpubAutoScrollSession(this)
        session.start()
        session.pauseTemporarily(1000)
        runCurrent()
        session.stop()
        assertFalse(session.temporarilyPaused)
        session.toggle() // Disappearing controls cannot reopen the session.
        advanceTimeBy(1001)
        assertFalse(session.active)
        session.start()
        assertTrue(session.scrolling)
    }

    @Test fun olderResumeCannotShortenNewSessionOrExtendedPause() = runTest {
        val session = EpubAutoScrollSession(this)
        session.start()
        session.pauseTemporarily(100)
        advanceTimeBy(50)
        session.stop()
        session.start()
        assertTrue(session.scrolling)
        session.pauseTemporarily(100)
        advanceTimeBy(60)
        assertTrue(session.temporarilyPaused)
        session.pauseTemporarily(100)
        advanceTimeBy(100)
        assertTrue(session.temporarilyPaused)
        runCurrent()
        assertTrue(session.scrolling)
    }

    @Test fun manualPauseAndEndOfBookRequireExplicitResume() = runTest {
        val session = EpubAutoScrollSession(this)
        session.start()
        session.pauseTemporarily(100)
        runCurrent()
        assertTrue(session.playing)
        assertFalse(session.scrolling)
        session.toggle()
        session.pauseTemporarily(100)
        advanceTimeBy(101)
        assertTrue(session.active)
        assertFalse(session.playing)
        session.toggle()
        assertTrue(session.scrolling)
        session.pause()
        assertTrue(session.active)
        assertFalse(session.playing)
    }

    @Test fun explicitStartReplacesTemporaryPauseAndItsDeadline() = runTest {
        val session = EpubAutoScrollSession(this)
        session.start()
        session.pauseTemporarily(300)
        advanceTimeBy(100)
        session.start()
        assertTrue(session.scrolling)
        session.pauseTemporarily(600)
        advanceTimeBy(201)
        assertTrue(session.temporarilyPaused)
        advanceTimeBy(399)
        runCurrent()
        assertTrue(session.scrolling)
    }
}
