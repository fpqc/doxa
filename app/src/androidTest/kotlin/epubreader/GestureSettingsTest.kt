package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.paginatedreader.EbookTaps
import io.github.fpqc.doxa.paginatedreader.rememberEbookTaps
import io.github.fpqc.doxa.shared.ui.LocalSettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class GestureSettingsTest {
    @get:Rule val ui = createComposeRule()

    @Test fun settingsUpdateActiveReaderAndKeepTimingWhenDisabled() = checkGestures(true)
    @Test fun quickMenuExpandsAndSavesSliderSettings() = checkGestures(false)

    private fun checkGestures(inline: Boolean) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = context.getSharedPreferences(SETTINGS_PREFS_NAME, 0)
        val keys = listOf("epub_double_tap_zoom", "epub_overview_delay_twelfths", "epub_slider_preview_ms", "epub_animate_slider_jumps")
        val saved = keys.associateWith { store.all[it] }
        try {
            check(store.edit().apply { keys.forEach { remove(it) } }.commit())
            lateinit var taps: EbookTaps
            ui.setContent {
                taps = rememberEbookTaps {}
                val platform = LocalViewConfiguration.current
                val config = object : ViewConfiguration by platform {
                    override val doubleTapTimeoutMillis = 300L
                }
                CompositionLocalProvider(LocalSettingsPage provides inline, LocalViewConfiguration provides config) {
                    ReaderGestures(true, true, false, {}, {}, {})
                }
            }
            val toggle = ui.onNodeWithText(context.getString(R.string.epub_double_tap_zoom))
            val slider = ui.onNodeWithContentDescription(context.getString(R.string.epub_overview_timeout))
            val advanced = ui.onNodeWithText(context.getString(R.string.epub_advanced_gestures))
            if (!inline) {
                slider.assertDoesNotExist()
                advanced.performClick()
            }
            toggle.assertIsOn()
            val originalHandler = taps
            ui.onNodeWithText(context.getString(R.string.epub_timeout_ms, 200)).assertIsDisplayed()
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(12f) }
            ui.waitUntil(3000) { taps.settings.delaySteps == 12 }
            ui.onNodeWithText(context.getString(R.string.epub_timeout_ms, 300)).assertIsDisplayed()
            toggle.performClick()
            slider.assertIsNotEnabled()
            ui.runOnIdle { assertEquals(EbookGestureSettings(false, 12), taps.settings) }
            toggle.performClick()
            slider.assertIsEnabled()
            ui.runOnIdle { assertEquals(EbookGestureSettings(true, 12), taps.settings) }
            ui.onNode(hasText(context.getString(R.string.action_reset)) and isEnabled()).performClick()
            ui.waitUntil(3000) { taps.settings == EbookGestureSettings() }
            val animate = ui.onNodeWithText(context.getString(R.string.trial_scrub_animate))
            animate.assertIsOn().performClick()
            fun preview(ms: Int) = ui.onNodeWithContentDescription(context.getString(R.string.trial_scrub_interval, ms))
            var previous = 13
            for (ms in listOf(1, 30, 17)) {
                preview(previous).performSemanticsAction(SemanticsActions.SetProgress) { it(ms.toFloat()) }
                ui.waitUntil(3000) { taps.settings.previewMillis == ms }
                previous = ms
            }
            advanced.performClick()
            preview(17).assertDoesNotExist()
            advanced.performClick()
            preview(17).assertExists()
            animate.assertIsOff()
            assertEquals(EbookGestureSettings(previewMillis = 17, animateScrub = false), store.gestureSettings())
            ui.onNode(hasText(context.getString(R.string.action_reset)) and isEnabled()).performClick()
            preview(13).assertExists()
            animate.assertIsOff().performClick()
            ui.waitUntil(3000) { taps.settings == EbookGestureSettings() }
            ui.runOnIdle { assertSame(originalHandler, taps) }
        } finally {
            val restore = store.edit()
            for ((key, value) in saved) when (value) {
                null -> restore.remove(key)
                is Boolean -> restore.putBoolean(key, value)
                is Int -> restore.putInt(key, value)
            }
            check(restore.commit())
        }
    }
}
