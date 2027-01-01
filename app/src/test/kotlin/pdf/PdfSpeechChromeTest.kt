package io.github.fpqc.doxa.pdf

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfSpeechChromeTest {
    private val chrome = PdfSpeechChrome()
    private val reading = TtsState(bookId = "a", playbackSource = "READER", currentText = "first", isPlaying = true)

    @Test fun pausedReadingKeepsControlsAndAutoPagingBridgesAnUtteranceGap() {
        chrome.update(reading.copy(isPlaying = false), true, false)
        assertEquals(true, chrome.sessionActive)
        assertEquals(false, chrome.playingOrLoading)
        chrome.update(TtsState(), true, true)
        assertEquals(true, chrome.sessionActive)
        assertEquals(true, chrome.playingOrLoading)
        chrome.update(reading, false, true)
        assertEquals(false, chrome.sessionActive)
        assertEquals(false, chrome.playingOrLoading)
    }

    @Test fun loadingAndNonReaderPlaybackKeepSeparateSessionAndTransportRules() {
        chrome.update(reading.copy(currentText = null, isLoading = true, isPlaying = false), true, false)
        assertEquals(true, chrome.sessionActive)
        assertEquals(true, chrome.playingOrLoading)
        chrome.update(reading.copy(playbackSource = "OTHER"), true, false)
        assertEquals(false, chrome.sessionActive)
        assertEquals(true, chrome.playingOrLoading)
    }

    @Test fun onlyTheLiveOverlayObservesWordTicksButPausedSessionExitStillUpdatesNavigation() {
        chrome.update(reading, true, false)
        val invalid = mutableSetOf<String>()
        val observer = SnapshotStateObserver { it() }
        Snapshot.sendApplyNotifications()
        observer.start()
        try {
            observer.observeReads("overlay", { invalid.add(it) }) { chrome.playback }
            observer.observeReads("navigation", { invalid.add(it) }) {
                chrome.sessionActive
                chrome.playingOrLoading
            }
            observer.observeReads("settings", { invalid.add(it) }) { chrome.speakerId }
            chrome.update(reading.copy(currentWordStartOffset = 5), true, false)
            Snapshot.sendApplyNotifications()
            assertEquals(setOf("overlay"), invalid)
            chrome.update(reading.copy(speakerId = "second"), true, false)
            Snapshot.sendApplyNotifications()
            assertEquals(setOf("overlay", "settings"), invalid)
            assertEquals("second", chrome.speakerId)

            val paused = reading.copy(isPlaying = false)
            chrome.update(paused, true, false)
            Snapshot.sendApplyNotifications()
            observer.clear()
            invalid.clear()
            observer.observeReads("navigation", { invalid.add(it) }) { chrome.sessionActive }
            chrome.update(paused.copy(currentText = null), true, false)
            Snapshot.sendApplyNotifications()
            assertEquals(setOf("navigation"), invalid)
        } finally {
            observer.stop()
            observer.clear()
        }
    }

    @Test fun switchingBooksDuringDrawerCloseDoesNotStopTheOtherPane() = runTest {
        chrome.update(reading, true, false)
        val drawer = CompletableDeferred<Unit>()
        var liveBook = "a"
        val close = launch {
            chrome.loseFocus("a", { drawer.await() }, { liveBook }, { error("stopped new book") })
        }
        testScheduler.runCurrent()
        liveBook = "b"
        drawer.complete(Unit)
        close.join()
    }

    @Test fun onlyContinuousOwnershipStopsSpeechAndAlwaysClosesTheDrawer() = runTest {
        var closed = 0
        var stopped = 0
        chrome.update(reading, true, false)
        chrome.loseFocus("b", { closed++ }, { "b" }, { stopped++ })
        assertEquals(0, stopped)
        chrome.loseFocus("a", { closed++ }, { "a" }, { stopped++ })
        assertEquals(2, closed)
        assertEquals(1, stopped)
    }
}
