package io.github.fpqc.doxa.epubreader

import android.view.KeyEvent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import io.github.fpqc.doxa.RenderMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EpubPageInputTest {
    @Test fun keyboardFocusOnEntryAndVolumeTogglesControlPageObservation() = runTest {
        val mode = mutableStateOf<RenderMode?>(null)
        val page = mutableIntStateOf(0)
        val requests = mutableListOf<Long>()
        var reads = 0
        val observing = launch {
            observeReaderFocus({ mode.value }, { reads++; page.intValue }) { requests += testScheduler.currentTime }
        }
        fun change(next: RenderMode?) {
            mode.value = next
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
        runCurrent()
        assertEquals(listOf(0L), requests)
        assertEquals(0, reads)
        advanceTimeBy(10)
        change(RenderMode.PAGINATED)
        advanceTimeBy(150)
        change(null)
        advanceTimeBy(250)
        assertEquals(listOf(0L, 10L), requests)
        val disabledReads = reads
        page.intValue++
        change(RenderMode.VERTICAL_SCROLL)
        advanceTimeBy(250)
        assertEquals(disabledReads, reads)
        assertEquals(listOf(0L, 10L, 410L), requests)
        observing.cancelAndJoin()
    }

    @Test fun onlyLatestPageCanRequestFocusAndLeavingForSearchCancelsTheDelay() = runTest {
        val page = mutableIntStateOf(0)
        val requests = mutableListOf<Int>()
        val observing = launch {
            observeReaderFocus({ RenderMode.PAGINATED }, { page.intValue }) { requests += page.intValue }
        }
        fun move(next: Int) {
            page.intValue = next
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
        advanceTimeBy(100)
        move(1)
        advanceTimeBy(100)
        move(2)
        advanceTimeBy(199)
        assertEquals(listOf(0), requests)
        advanceTimeBy(2)
        assertEquals(listOf(0, 2), requests)
        move(3)
        observing.cancelAndJoin()
        advanceTimeBy(300)
        assertEquals(listOf(0, 2), requests)
    }

    @Test fun searchSuppressesVolumeTurnsUntilClosedWithoutQueryingAudio() {
        for (key in listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN)) {
            fun owns(enabled: Boolean, searching: Boolean) =
                readerOwnsVolumeKey(key, volumeNavigationEnabled(enabled, searching), false) {
                    if (searching) error("search must not query audio")
                    false
                }
            assertTrue(owns(enabled = true, searching = false))
            assertFalse(owns(enabled = true, searching = true))
            assertTrue(owns(enabled = true, searching = false))
            assertFalse(owns(enabled = false, searching = false))
        }
    }

    @Test fun musicChangesApplyOnTheNextVolumePress() {
        var active = false
        fun owns() = readerOwnsVolumeKey(KeyEvent.KEYCODE_VOLUME_DOWN, true, false) { active }
        assertTrue(owns())
        active = true
        assertFalse(owns())
    }

    @Test fun unrelatedKeysAndDisabledScrollingNeverQueryAudio() {
        assertFalse(readerOwnsVolumeKey(KeyEvent.KEYCODE_A, true, false) { error("letter") })
        assertFalse(readerOwnsVolumeKey(KeyEvent.KEYCODE_VOLUME_UP, false, false) { error("disabled") })
        assertFalse(readerOwnsVolumeKey(KeyEvent.KEYCODE_VOLUME_DOWN, true, true) { error("speech") })
    }
}
