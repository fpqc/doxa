package io.github.fpqc.doxa.epubreader

import android.content.Context
import io.github.fpqc.doxa.ReaderScreenOrientationMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class EpubDisplaySheetsTest {
    @Test fun orientationTapLocksCurrentAxisAndReturnsToSystem() {
        val system = ReaderScreenOrientationMode.FOLLOW_SYSTEM
        assertFalse(system.isLocked)
        assertTrue(system.toggled(true).isLocked)
        assertTrue(system.toggled(false).isLocked)
        assertEquals(ReaderScreenOrientationMode.LANDSCAPE, system.toggled(true))
        assertEquals(ReaderScreenOrientationMode.PORTRAIT, system.toggled(false))
        assertEquals(system, system.toggled(true).toggled(false))
        assertEquals(system, system.toggled(false).toggled(true))
    }

    private val context: Context = RuntimeEnvironment.getApplication()
    private fun prefs() = EpubReaderReadingPrefsState(context)

    @Test fun visualChangesApplyNowAndSurviveReopen() {
        val state = prefs()
        val mode = SystemUiMode.entries.first { it != state.systemUiMode }
        state.changeSystemUiMode(mode)
        state.changePageInfoMode(PageInfoMode.HIDDEN)
        state.changePageInfoPosition(PageInfoPosition.TOP)
        state.changeHideImages(true)
        state.changePageSpreadMode(ReaderPageSpreadMode.TWO_PAGE)
        state.changeScreenOrientationMode(ReaderScreenOrientationMode.LANDSCAPE)
        for (current in listOf(state, prefs())) {
            assertEquals(mode, current.systemUiMode)
            assertEquals(PageInfoMode.HIDDEN, current.pageInfoMode)
            assertEquals(PageInfoPosition.TOP, current.pageInfoPosition)
            assertTrue(current.hideImages)
            assertEquals(ReaderPageSpreadMode.TWO_PAGE, current.pageSpreadMode)
            assertEquals(ReaderScreenOrientationMode.LANDSCAPE, current.screenOrientationMode)
        }
    }

    @Test fun perceptionLinesAreSanitizedAndSheetVisibilityIsTransient() {
        val state = prefs()
        val lines = ReaderPerceptionLinesSettings(enabled = true, opacity = 4f, lineWidthDp = -5f)
        state.showVisualOptionsSheet = true
        state.showScreenOrientationSheet = true
        state.showPerceptionLinesSheet = true
        state.changePerceptionLines(lines)
        assertEquals(lines.sanitized(), state.perceptionLines)
        val next = prefs()
        assertEquals(lines.sanitized(), next.perceptionLines)
        assertFalse(next.showPerceptionLinesSheet)
        assertFalse(next.showScreenOrientationSheet)
        assertFalse(next.showVisualOptionsSheet)
    }
}
