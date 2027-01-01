package io.github.fpqc.doxa.epubreader

import android.view.KeyEvent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubPageInputTest {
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
