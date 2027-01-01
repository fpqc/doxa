package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderSpeechStateTest {
    @Test fun wordTicksInvalidateThePageWithoutInvalidatingTheReader() {
        val live = mutableStateOf(TtsState(currentWordSourceCfi = "a", currentWordStartOffset = 4, currentWordEndOffset = 6))
        val host = readerSpeechState(live)
        val read = playbackWordReader(live)
        val band = SharedPlaybackFragment("a", 3, 30)
        val invalid = mutableSetOf<String>()
        val observer = SnapshotStateObserver { it() }
        Snapshot.sendApplyNotifications()
        observer.start()
        try {
            observer.observeReads("host", { invalid.add(it) }) { host.value }
            observer.observeReads("page", { invalid.add(it) }) { read(band) }
            observer.observeReads("vertical", { invalid.add(it) }) { live.value.currentWordStartOffset }
            live.value = live.value.copy(currentWordStartOffset = 7, currentWordEndOffset = 12)
            Snapshot.sendApplyNotifications()
            assertEquals(setOf("page", "vertical"), invalid)
            assertEquals(SharedPlaybackFragment("a", 7, 12), read(band).word)
            assertNull(read(band.copy(blockCfi = "b")).word)
            assertNull(read(band.copy(endAbs = 9)).word)

            live.value = live.value.copy(completionCount = 1, sessionFinished = true)
            Snapshot.sendApplyNotifications()
            assertEquals(setOf("page", "vertical", "host"), invalid)
            assertEquals(1L, host.value.completionCount)
        } finally {
            observer.stop()
            observer.clear()
        }
    }
}
