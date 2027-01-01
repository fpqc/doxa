package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfSpeechChromeTest {
    private val chrome = PdfSpeechChrome()
    private val reading = TtsState(bookId = "a", playbackSource = "READER", currentText = "first", isPlaying = true)

    private class PdfSpeechChrome {
        var sessionActive = false
        var playingOrLoading = false
        fun update(ttsState: TtsState, isTtsPlaybackForThisPane: Boolean, isAutoPagingForTts: Boolean) {
            val isTtsSessionActive =
                ((ttsState.currentText != null || ttsState.isLoading) &&
                    ttsState.playbackSource == "READER" &&
                    isTtsPlaybackForThisPane) ||
                    (isAutoPagingForTts && isTtsPlaybackForThisPane)
            val isTtsPlayingOrLoading = isTtsPlaybackForThisPane &&
                (ttsState.isPlaying || ttsState.isLoading || isAutoPagingForTts)
            sessionActive = isTtsSessionActive
            playingOrLoading = isTtsPlayingOrLoading
        }
    }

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
}
