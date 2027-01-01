package io.github.fpqc.doxa

import android.content.Context
import io.github.fpqc.doxa.epubreader.loadTapToNavigateSetting
import io.github.fpqc.doxa.epubreader.saveTapToNavigateSetting
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SettingsScopeTest {
    @Test fun launchingTheTexturePickerKeepsTheCurrentThemeUntilImportCompletes() {
        val context: Context = RuntimeEnvironment.getApplication()
        var launched = 0
        val textures = androidx.compose.runtime.mutableStateOf(emptyList<String>())
        val defaults = SettingsDefaults(context, textures) { launched++ }
        val current = defaults.pdf
        assertSame(current, defaults.importTexture(current))
        assertEquals(1, launched)
        assertTrue(defaults.textures.isEmpty())
        textures.value = listOf("new")
        assertEquals(listOf("new"), defaults.textures)
    }

    @Test fun pdfDirectionSurvivesReloadWithoutOverwritingNewReaderPreferences() {
        val context: Context = RuntimeEnvironment.getApplication()
        saveEpubRightToLeftPagination(context, false)
        savePdfRightToLeftPagination(context, false)
        val before = loadAndroidPdfReaderDefaultSettings(context)
        saveTapToNavigateSetting(context, !before.tapToNavigateEnabled)
        saveGlobalTextureTransparency(context, 0.37f)
        saveAndroidPdfReaderDefaultSettings(context, before, before.copy(rightToLeftPagination = true))
        assertTrue(loadAndroidPdfReaderDefaultSettings(context).rightToLeftPagination)
        assertFalse(loadEpubRightToLeftPagination(context))
        assertEquals(!before.tapToNavigateEnabled, loadTapToNavigateSetting(context))
        assertEquals(0.37f, loadGlobalTextureTransparency(context), 0.001f)
    }
}
