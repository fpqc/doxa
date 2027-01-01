package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.SharedSettingsAction
import io.github.fpqc.doxa.shared.SharedSettingsDestination
import io.github.fpqc.doxa.shared.SharedFeaturePolicy
import io.github.fpqc.doxa.shared.SharedSettingsHubModel
import io.github.fpqc.doxa.shared.SharedSettingsItemModel
import io.github.fpqc.doxa.shared.sharedSettingsHubModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidSettingsHubModelsTest {
    @Test fun unrelatedReaderUpdatesDoNotChangeTheHubInput() {
        val initial = ReaderScreenState()
        val input = androidSettingsHubInput(initial)
        assertEquals(input, androidSettingsHubInput(initial.copy(isLoading = true, readerOpenId = 11)))
        assertFalse(input == androidSettingsHubInput(initial.copy(tabState = AppTabState(isEnabled = false))))
    }

    @Test fun backClearsSearchBeforePoppingTheSettingsPage() {
        val nav = SettingsNavigation(false)
        nav.settingsDestination = SharedSettingsDestination.APP_COLORS
        nav.query = "test"
        nav.back { error("left settings") }
        assertEquals("", nav.query)
        assertEquals(SharedSettingsDestination.APP_COLORS, nav.settingsDestination)
        nav.back { error("left settings") }
        assertFalse(nav.settingsDestination == SharedSettingsDestination.APP_COLORS)
    }


    @Test
    fun `offline android settings hide network backed sections`() {
        val model = sharedSettingsHubModel(
            androidSettingsHubInput(
                uiState = ReaderScreenState(),
                isOfflineBuild = true,
                isDebugBuild = false
            )
        )
        val actions = model.visibleNestedActions()

        assertFalse(SharedSettingsAction.AI_SETTINGS in actions)
        assertFalse(SharedSettingsAction.HIDE_READER_AI in actions)
        assertFalse(SharedSettingsAction.SIGN_IN in actions)
        assertFalse(SharedSettingsAction.CLOUD_SYNC in actions)
        assertFalse(SharedSettingsAction.FOLDER_SYNC in actions)
        assertFalse(SharedSettingsAction.HELP_FEEDBACK in actions)
        assertFalse(SharedSettingsAction.SUPPORT in actions)
        assertTrue(SharedSettingsAction.TTS_SETTINGS in actions)
        assertTrue(SharedSettingsAction.CUSTOM_FONTS in actions)
    }

    @Test
    fun `oss online settings hide sync rows but keep oss ai key settings`() {
        val input = androidSettingsHubInput(
            uiState = ReaderScreenState(),
            isOfflineBuild = false,
            isDebugBuild = true
        )
        val model = sharedSettingsHubModel(input)
        val actions = model.visibleNestedActions()

        assertTrue(SharedSettingsAction.AI_SETTINGS in actions)
        assertTrue(SharedSettingsAction.HIDE_READER_AI in actions)
        assertFalse(SharedSettingsAction.SIGN_OUT in actions)
        assertFalse(SharedSettingsAction.CLOUD_SYNC in actions)
        assertFalse(SharedSettingsAction.FOLDER_SYNC in actions)
        assertFalse(SharedSettingsAction.DEVICE_MANAGEMENT in actions)
        assertFalse(SharedSettingsAction.CLEAR_CLOUD_LOCAL_DATA in actions)
        assertTrue(SharedSettingsAction.SUPPORT in actions)
        assertEquals(SharedFeaturePolicy.OssOnline, input.featurePolicy)
        assertEquals(
            "Speech & AI",
            model.rootCategories.single { it.destination == SharedSettingsDestination.TTS_AI }.title.fallback
        )
    }

    @Test
    fun `android settings expose debug-only storage actions only in debug`() {
        val releaseActions = sharedSettingsHubModel(
            androidSettingsHubInput(
                uiState = ReaderScreenState(),
                isOfflineBuild = false,
                isDebugBuild = false
            )
        ).visibleNestedActions()
        val debugActions = sharedSettingsHubModel(
            androidSettingsHubInput(
                uiState = ReaderScreenState(),
                isOfflineBuild = false,
                isDebugBuild = true
            )
        ).visibleNestedActions()

        assertFalse(SharedSettingsAction.EXPORT_LOGS in releaseActions)
        assertTrue(SharedSettingsAction.EXPORT_LOGS in debugActions)
    }

    @Test
    fun `marketing theme toggle is debug only and reports its state`() {
        val releaseActions = sharedSettingsHubModel(
            androidSettingsHubInput(
                uiState = ReaderScreenState(),
                isDebugBuild = false,
                debugMarketingThemeEnabled = true,
            )
        ).visibleNestedActions()
        assertFalse(SharedSettingsAction.DEBUG_MARKETING_THEME in releaseActions)

        val debugModel = sharedSettingsHubModel(
            androidSettingsHubInput(
                uiState = ReaderScreenState(),
                isDebugBuild = true,
                debugMarketingThemeEnabled = true,
            )
        )
        val row = debugModel.page(SharedSettingsDestination.HELP_ABOUT)
            .items
            .single { it.action == SharedSettingsAction.DEBUG_MARKETING_THEME }
        assertEquals(true, row.checked)
    }

    @Test
    fun `android settings reflect global toggles from reader state`() {
        val model = sharedSettingsHubModel(
            androidSettingsHubInput(
                uiState = ReaderScreenState(
                    tabState = AppTabState(isEnabled = true),
                    useStrictFileFilter = true,
                    usePdfFileNameAsDisplayName = true,
                    isScreenCaptureProtectionEnabled = true
                ),
                isOfflineBuild = false,
                isDebugBuild = false
            )
        )
        val toggles = model.visibleNestedItems().associateBy { it.action }

        assertTrue(toggles.getValue(SharedSettingsAction.TABS_TOGGLE).checked == true)
        assertTrue(toggles.getValue(SharedSettingsAction.STRICT_FILE_FILTER).checked == true)
        assertTrue(toggles.getValue(SharedSettingsAction.PDF_FILENAME_DISPLAY_NAME).checked == true)
        assertTrue(toggles.getValue(SharedSettingsAction.SCREEN_CAPTURE_PROTECTION).checked == true)
    }

    @Test
    fun `android home overflow actions keep their rearranged homes`() {
        val model = sharedSettingsHubModel(
            androidSettingsHubInput(
                uiState = ReaderScreenState(),
                isOfflineBuild = false,
                isDebugBuild = true
            )
        )
        val libraryActions = model.page(SharedSettingsDestination.APP_LIBRARY).items.map { it.action }
        val storageActions = model.page(SharedSettingsDestination.STORAGE_PRIVACY).items.map { it.action }
        val helpActions = model.page(SharedSettingsDestination.HELP_ABOUT).items.map { it.action }

        // App behaviour and file handling live with the library.
        assertTrue(SharedSettingsAction.TABS_TOGGLE in libraryActions)
        assertTrue(SharedSettingsAction.LANGUAGE in libraryActions)
        assertTrue(SharedSettingsAction.EXTERNAL_FILE_BEHAVIOR in libraryActions)
        assertTrue(SharedSettingsAction.STRICT_FILE_FILTER in libraryActions)
        assertTrue(SharedSettingsAction.PDF_FILENAME_DISPLAY_NAME in libraryActions)
        // Cache maintenance belongs to storage, not to a generic overflow page.
        assertTrue(SharedSettingsAction.CLEAR_BOOK_CACHE in storageActions)
        assertTrue(SharedSettingsAction.CLEAR_REFLOW_CACHE in storageActions)
        assertFalse(SharedSettingsAction.CLEAR_CLOUD_LOCAL_DATA in storageActions)
        // Debug diagnostics are grouped under Developer in Help & About.
        assertTrue(SharedSettingsAction.TEST_PANEL_DETECTION in helpActions)
        assertTrue(SharedSettingsAction.TEST_SPEECH_BUBBLE_DETECTION in helpActions)
    }

    @Test
    fun `android never exposes retired account or sync actions`() {
        val retired = setOf(SharedSettingsAction.SIGN_IN, SharedSettingsAction.SIGN_OUT,
            SharedSettingsAction.CLOUD_SYNC, SharedSettingsAction.FOLDER_SYNC,
            SharedSettingsAction.DELETE_ACCOUNT, SharedSettingsAction.DEVICE_MANAGEMENT,
            SharedSettingsAction.CLEAR_CLOUD_LOCAL_DATA)
        for (debug in listOf(false, true)) {
            val actions = sharedSettingsHubModel(androidSettingsHubInput(
                ReaderScreenState(), isDebugBuild = debug
            )).visibleNestedActions()
            assertTrue(actions.none { it in retired })
        }
    }
}

private fun SharedSettingsHubModel.visibleNestedItems(): List<SharedSettingsItemModel> {
    return rootCategories.flatMap { category ->
        page(category.destination).items
    }
}

private fun SharedSettingsHubModel.visibleNestedActions(): List<SharedSettingsAction> {
    return visibleNestedItems().map { it.action }
}
