package io.github.fpqc.doxa

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import io.github.fpqc.doxa.shared.MobileSettingsMutation
import io.github.fpqc.doxa.shared.MobileSettingsMutationState
import io.github.fpqc.doxa.shared.MobileStrictFileFilterEffect
import io.github.fpqc.doxa.shared.SharedSettingsAction
import io.github.fpqc.doxa.shared.SharedSettingsDestination
import io.github.fpqc.doxa.shared.parentDestination
import io.github.fpqc.doxa.shared.planMobileSettingsMutation

internal class SettingsNavigation(hideAi: Boolean) {
    var hideReaderAi by mutableStateOf(hideAi)
        private set
    var query by mutableStateOf("")
    var settingsDestination by mutableStateOf(SharedSettingsDestination.ROOT)
    private var dialog by mutableStateOf<SharedSettingsAction?>(null)

    fun back(onBackClick: () -> Unit) {
        if (query.isNotBlank()) {
            query = ""
            return
        }
        val parent = settingsDestination.parentDestination()
        if (parent != null) {
            settingsDestination = parent
        } else {
            onBackClick()
        }
    }

    fun act(
        action: SharedSettingsAction,
        context: Context,
        viewModel: MainViewModel,
        uiState: ReaderScreenState,
        navController: NavHostController,
        fpsOverlayEnabled: Boolean,
        debugMarketingThemeEnabled: Boolean,
    ) {
        val portableMutation = planMobileSettingsMutation(
            action = action,
            state = MobileSettingsMutationState(
                tabsEnabled = uiState.isTabsEnabled,
                strictFileFilterEnabled = uiState.useStrictFileFilter,
                pdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
                folderSyncEnabled = false,
                hideReaderAi = hideReaderAi,
            ),
        )
        when (portableMutation) {
            is MobileSettingsMutation.SetTabsEnabled ->
                viewModel.setTabsEnabled(portableMutation.enabled)
            is MobileSettingsMutation.ChangeStrictFileFilter -> when (portableMutation.effect) {
                MobileStrictFileFilterEffect.DISABLE -> viewModel.setStrictFileFilter(false)
                MobileStrictFileFilterEffect.CONFIRM_ENABLE -> dialog = action
            }
            is MobileSettingsMutation.SetPdfFileNameAsDisplayName ->
                viewModel.setUsePdfFileNameAsDisplayName(portableMutation.enabled)
            is MobileSettingsMutation.SetFolderSyncEnabled -> Unit
            is MobileSettingsMutation.SetHideReaderAi -> {
                saveHideReaderAiFeatures(context, portableMutation.hidden)
                hideReaderAi = portableMutation.hidden
            }
            null -> Unit
        }
        when (action) {
            SharedSettingsAction.APP_THEME -> settingsDestination = SharedSettingsDestination.APP_COLORS
            SharedSettingsAction.LANGUAGE -> dialog = action
            SharedSettingsAction.EXTERNAL_FILE_BEHAVIOR -> dialog = action
            SharedSettingsAction.STARTUP_BEHAVIOR -> dialog = action
            SharedSettingsAction.SCREEN_CAPTURE_PROTECTION -> {
                val next = !uiState.isScreenCaptureProtectionEnabled
                viewModel.setScreenCaptureProtectionEnabled(next)
                val messageRes = if (next) {
                    R.string.banner_screen_capture_protection_on
                } else {
                    R.string.banner_screen_capture_protection_off
                }
                viewModel.showBanner(context.getString(messageRes))
            }
            SharedSettingsAction.CUSTOM_FONTS -> navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.FONTS)
            // These shared actions are unavailable on Android.
            SharedSettingsAction.SIGN_IN, SharedSettingsAction.SIGN_OUT,
            SharedSettingsAction.DELETE_ACCOUNT, SharedSettingsAction.CLOUD_SYNC,
            SharedSettingsAction.FOLDER_SYNC, SharedSettingsAction.DEVICE_MANAGEMENT,
            SharedSettingsAction.CLEAR_CLOUD_LOCAL_DATA -> Unit
            SharedSettingsAction.AI_SETTINGS -> navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.AI_SETTINGS)
            SharedSettingsAction.HIDE_READER_AI -> Unit
            SharedSettingsAction.TTS_SETTINGS -> settingsDestination = SharedSettingsDestination.VOICE_SPEECH
            SharedSettingsAction.CLEAR_BOOK_CACHE -> dialog = action
            SharedSettingsAction.CLEAR_REFLOW_CACHE -> dialog = action
            SharedSettingsAction.TEST_PANEL_DETECTION -> viewModel.comics.testPanelDetection(context)
            SharedSettingsAction.TEST_SPEECH_BUBBLE_DETECTION -> viewModel.comics.testSpeechBubbleDetection(context)
            SharedSettingsAction.EXPORT_LOGS -> viewModel.exportLogsToFile(context)
            SharedSettingsAction.FPS_OVERLAY ->
                DebugFpsStore.setEnabled(context, !fpsOverlayEnabled)
            SharedSettingsAction.DEBUG_MARKETING_THEME ->
                DebugMarketingThemeStore.setEnabled(context, !debugMarketingThemeEnabled)
            SharedSettingsAction.HELP_FEEDBACK -> navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.FEEDBACK)
            SharedSettingsAction.SUPPORT -> navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.SUPPORT_PROJECT)
            SharedSettingsAction.ABOUT -> dialog = action
            SharedSettingsAction.PDF_READER_DEFAULTS -> viewModel.showBanner(context.getString(R.string.settings_hub_pdf_tools_summary))
            SharedSettingsAction.TEXT_READER_DEFAULTS,
            SharedSettingsAction.READER_TOOLBAR,
            SharedSettingsAction.TTS_REPLACEMENTS,
            SharedSettingsAction.LOCAL_OVERRIDE_NOTE,
            SharedSettingsAction.TABS_TOGGLE,
            SharedSettingsAction.STRICT_FILE_FILTER,
            SharedSettingsAction.PDF_FILENAME_DISPLAY_NAME -> Unit
        }
    }

    @Composable
    fun Dialog(viewModel: MainViewModel, uiState: ReaderScreenState) {
        val context = LocalContext.current
        if (dialog == SharedSettingsAction.STARTUP_BEHAVIOR) {
            StartupBehaviorDialog(
                currentBehavior = uiState.startupBehavior,
                onDismiss = { dialog = null },
                onSelect = { viewModel.setStartupBehavior(it) },
            )
        }

        if (dialog == SharedSettingsAction.EXTERNAL_FILE_BEHAVIOR) {
            ExternalFileBehaviorDialog(
                currentBehavior = uiState.externalFileBehavior,
                onDismiss = { dialog = null },
                onSelect = { viewModel.setExternalFileBehavior(it) }
            )
        }

        if (dialog == SharedSettingsAction.STRICT_FILE_FILTER) {
            StrictFilterConfirmationDialog(
                onConfirm = {
                    viewModel.setStrictFileFilter(true)
                    dialog = null
                },
                onDismiss = { dialog = null }
            )
        }

        if (dialog == SharedSettingsAction.CLEAR_BOOK_CACHE) {
            DangerousFolderActionDialog(
                title = context.getString(R.string.dialog_clear_book_cache),
                message = context.getString(R.string.dialog_clear_book_cache_desc),
                onConfirm = {
                    viewModel.clearBookCache()
                    dialog = null
                },
                onDismiss = { dialog = null }
            )
        }

        if (dialog == SharedSettingsAction.CLEAR_REFLOW_CACHE) {
            DangerousFolderActionDialog(
                title = context.getString(R.string.dialog_clear_reflow_cache),
                message = context.getString(R.string.dialog_clear_reflow_cache_desc),
                onConfirm = {
                    viewModel.removals.clearReflowCache()
                    dialog = null
                },
                onDismiss = { dialog = null }
            )
        }

        if (dialog == SharedSettingsAction.LANGUAGE) {
            LanguageSelectionDialog(onDismiss = { dialog = null })
        }

        if (dialog == SharedSettingsAction.ABOUT) {
            AboutDialog(onDismiss = { dialog = null })
        }
    }
}
