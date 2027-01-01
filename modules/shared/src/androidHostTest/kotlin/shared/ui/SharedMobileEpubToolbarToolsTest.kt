package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.ReaderTool
import io.github.fpqc.doxa.shared.ReaderToolbarPreferences
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedMobileEpubToolbarToolsTest {

    @Test
    fun dictionaryIsPlaceableInMobileEpubToolbar() {
        assertContains(SharedMobileEpubToolbarTools, ReaderTool.DICTIONARY)
    }

    @Test
    fun dictionaryIsVisibleAndTopBarByDefault() {
        val defaults = ReaderToolbarPreferences()
        assertTrue(defaults.isVisible(ReaderTool.DICTIONARY))
        assertFalse(defaults.isBottom(ReaderTool.DICTIONARY))
    }

    @Test
    fun legacyToolbarConversionRecognizesBrightnessAndOrientation() {
        assertContains(SharedMobileEpubToolbarTools, ReaderTool.BRIGHTNESS)
        assertContains(SharedMobileEpubToolbarTools, ReaderTool.SCREEN_ORIENTATION)
    }
}