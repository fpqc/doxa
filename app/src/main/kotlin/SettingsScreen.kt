package io.github.fpqc.doxa

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import android.content.Context
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import io.github.fpqc.doxa.epubreader.ReaderSettingsPage
import io.github.fpqc.doxa.epubreader.FormatSettingsPage
import io.github.fpqc.doxa.epubreader.formatBookId
import io.github.fpqc.doxa.epubreader.loadPageSpreadMode
import io.github.fpqc.doxa.epubreader.savePageSpreadMode
import io.github.fpqc.doxa.epubreader.FormatSettings as AndroidFormatSettings
import io.github.fpqc.doxa.epubreader.loadFormatSettings
import io.github.fpqc.doxa.epubreader.loadPageInfoMode
import io.github.fpqc.doxa.epubreader.loadPageInfoPosition
import io.github.fpqc.doxa.epubreader.loadSystemUiMode
import io.github.fpqc.doxa.epubreader.loadTapToNavigateSetting
import io.github.fpqc.doxa.pdf.savePdfThemeId
import io.github.fpqc.doxa.pdf.savePdfVerticalPageGapVisible
import io.github.fpqc.doxa.pdf.savePdfPageNumberOverlayVisible
import io.github.fpqc.doxa.pdf.loadPdfSystemUiMode
import io.github.fpqc.doxa.pdf.loadPdfThemeId
import io.github.fpqc.doxa.pdf.loadPdfVerticalPageGapVisible
import io.github.fpqc.doxa.pdf.loadPdfPageNumberOverlayVisible
import io.github.fpqc.doxa.loadPdfReverseColorMode
import io.github.fpqc.doxa.shared.BuiltInPdfReaderThemes
import io.github.fpqc.doxa.shared.CloudFolderSyncSelection
import io.github.fpqc.doxa.epubreader.SettingsControlEditor
import io.github.fpqc.doxa.epubreader.placedCount
import io.github.fpqc.doxa.epubreader.rememberReaderControls
import io.github.fpqc.doxa.epubreader.settingsPanel
import io.github.fpqc.doxa.shared.SharedSettingsAction
import io.github.fpqc.doxa.shared.MobileSettingsMutation
import io.github.fpqc.doxa.shared.MobileSettingsMutationState
import io.github.fpqc.doxa.shared.MobileStrictFileFilterEffect
import io.github.fpqc.doxa.shared.planMobileSettingsMutation
import io.github.fpqc.doxa.shared.SharedSettingsDestination
import io.github.fpqc.doxa.shared.parentDestination
import io.github.fpqc.doxa.shared.toReaderSettingsFontFamily
import io.github.fpqc.doxa.shared.toSharedReaderTextAlign
import io.github.fpqc.doxa.shared.reader.ReaderReadingMode
import io.github.fpqc.doxa.shared.reader.ReaderSettings
import io.github.fpqc.doxa.shared.readerThemeById
import io.github.fpqc.doxa.shared.sharedSettingsHubModel
import io.github.fpqc.doxa.shared.toReaderSettings
import io.github.fpqc.doxa.shared.ui.DebugMarketingThemeState
import io.github.fpqc.doxa.shared.ui.SharedSettingsHub
import io.github.fpqc.doxa.shared.ui.rememberSharedSettingsItemValues
import io.github.fpqc.doxa.shared.ui.rememberStartupBehaviorValue
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy
import io.github.fpqc.doxa.shared.ui.LocalSharedStringResolver
import io.github.fpqc.doxa.shared.ui.sharedFadeThrough
import io.github.fpqc.doxa.tts.loadTtsMode
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

private const val ANDROID_SETTINGS_GLOBAL_BOOK_ID = "__global_reader_defaults__"

@androidx.annotation.OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    navController: NavHostController,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val stringResolver = io.github.fpqc.doxa.shared.ui.LocalSharedStringResolver.current
    val scope = rememberCoroutineScope()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val cloudFolderRootStats by viewModel.cloudFolderRootStats.collectAsStateWithLifecycle()
    val cloudFolderLocalInventories by viewModel.cloudFolderLocalInventories.collectAsStateWithLifecycle()
    val cloudFolderRoots by viewModel.cloudFolderRoots.collectAsStateWithLifecycle()
    val cloudFolderBindings by viewModel.cloudFolderBindings.collectAsStateWithLifecycle()
    val cloudFolderSyncProgress by viewModel.cloudFolderSyncProgress.collectAsStateWithLifecycle()
    val cloudFolderConflicts by viewModel.cloudFolderConflicts.collectAsStateWithLifecycle()
    val fromReader = remember(navController) {
        navController.previousBackStackEntry?.destination?.route == io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.EPUB_READER.route
    }
    val book = uiState.selectedEpubBook.takeIf { fromReader }
    val formatBook = book?.let { formatBookId(uiState.selectedBookId, it.fileName, it.title) }
    val customFonts by viewModel.customFonts.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsController.ttsState.collectAsStateWithLifecycle()

    val reduceMotion = rememberReaderMotionPolicy().reduceMotion
    var query by remember { mutableStateOf("") }
    var settingsDestination by remember { mutableStateOf(SharedSettingsDestination.ROOT) }
    var showBehaviorDialog by remember { mutableStateOf(false) }
    var showStartupBehaviorDialog by remember { mutableStateOf(false) }
    var showStrictFilterDialog by remember { mutableStateOf(false) }
    var showClearBookCacheDialog by remember { mutableStateOf(false) }
    var showClearReflowCacheDialog by remember { mutableStateOf(false) }
    var showClearAllDataDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showSignOutConfirmDialog by remember { mutableStateOf(false) }
    var showCloudFolderSyncDialog by remember { mutableStateOf(false) }
    var hideReaderAi by remember { mutableStateOf(loadHideReaderAiFeatures(context)) }
    // Home > More owned the FPS toggle before that screen was retired; the store is
    // process-wide so Settings reads it to render the same switch state.
    val fpsOverlayEnabled = rememberDebugFpsEnabled()
    val debugMarketingThemeEnabled by DebugMarketingThemeState.enabled.collectAsStateWithLifecycle()
    var epubReaderDefaults by remember(context, uiState.renderMode) {
        mutableStateOf(loadAndroidEpubReaderDefaultSettings(context, uiState.renderMode))
    }
    var pdfReaderDefaults by remember(context) {
        mutableStateOf(loadAndroidPdfReaderDefaultSettings(context))
    }
    var ttsReplacementPreferences by remember(context) {
        mutableStateOf(loadTtsReplacementPreferences(context))
    }
    var ttsMode by remember(context) { mutableStateOf(loadTtsMode(context)) }
    var cloudFolderSelection by remember(context, uiState.currentUser?.uid) {
        mutableStateOf(
            uiState.currentUser?.uid?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { accountId -> CloudFolderSyncPrefs.load(context, accountId) }
                ?: CloudFolderSyncSelection.Default
        )
    }

    LaunchedEffect(uiState.currentUser?.uid, showCloudFolderSyncDialog) {
        if (showCloudFolderSyncDialog) {
            // Counts come from the repository manifest/scan, not only from
            // indexed library rows, so direct-cloud folders remain visible.
            viewModel.refreshCloudFolderSyncState()
        }
    }

    LaunchedEffect(uiState.renderMode) {
        epubReaderDefaults = loadAndroidEpubReaderDefaultSettings(context, uiState.renderMode)
    }

    val controls = rememberReaderControls(context)
    val aiAvailable = areReaderAiFeaturesEnabled(context)
    val panel = remember(context, controls.layout, aiAvailable) {
        settingsPanel(controls.layout, aiAvailable, context::getString)
    }
    val modeLocked = (ttsState.currentText != null || ttsState.isLoading) && ttsState.playbackSource == "READER"

    // D2: custom themes are stored per-platform; the shared Theme page needs them to show the
    // custom entries and to let them be created and edited.
    var customThemes by remember(context) { mutableStateOf(loadCustomThemes(context)) }

    // D3: imported texture ids back the custom-texture swatches in the shared Theme page.
    var importedTextureIds by remember(context) { mutableStateOf(getImportedTextures(context)) }
    val texturePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            importReaderTexture(context, uri)?.let { importedTextureIds = getImportedTextures(context) }
        }
    }

    // Current-value previews for the rows the host owns the data for. The shared model only knows a
    // row's identity, so the host is the one that can say "Literata · 100% · Justified" instead of
    // making the user open the page to read the value. Formatting is shared with iOS, which keeps the
    // previews identical when the persisted defaults are the same.
    val startupBehaviorValue = rememberStartupBehaviorValue(uiState.startupBehavior)
    val baseItemValues = rememberSharedSettingsItemValues(
        epubDefaults = epubReaderDefaults,
        pdfDefaults = pdfReaderDefaults,
        toolbarPreferences = controls.legacy,
        customFontCount = customFonts.count { !it.isDeleted },
        appVersion = BuildConfig.VERSION_NAME,
    )
    val toolCount = stringResource(R.string.settings_hub_value_tools, panel.placedCount, panel.entries.size)
    val settingsItemValues = remember(baseItemValues, startupBehaviorValue, toolCount) {
        baseItemValues + mapOf(
            SharedSettingsAction.STARTUP_BEHAVIOR.name to startupBehaviorValue,
            SharedSettingsDestination.READER_TOOLBAR_DEFAULTS.name to toolCount,
        )
    }
    // Model build allocates section/item lists; remember on its real inputs
    // so unrelated uiState emissions (progress, sync ticks) skip it.
    val settingsModel = remember(
        modeLocked,
        uiState,
        hideReaderAi,
        fpsOverlayEnabled,
        debugMarketingThemeEnabled,
        settingsItemValues,
    ) {
        sharedSettingsHubModel(
            androidSettingsHubInput(
                uiState = uiState,
                hideReaderAi = hideReaderAi,
                fpsOverlayEnabled = fpsOverlayEnabled,
                debugMarketingThemeEnabled = debugMarketingThemeEnabled,
            ).copy(itemValues = settingsItemValues, readingModeLocked = modeLocked)
        )
    }
    val settingsPage = remember(settingsModel, settingsDestination) {
        settingsModel.page(settingsDestination)
    }

    val cloudFolderOptions = remember(
        uiState.syncedFolders,
        uiState.rawLibraryFiles,
        cloudFolderRootStats,
        cloudFolderLocalInventories,
        cloudFolderRoots,
        cloudFolderBindings,
        cloudFolderSyncProgress,
    ) {
        cloudFolderSyncFolderOptions(
            folders = uiState.syncedFolders,
            indexedFiles = uiState.rawLibraryFiles,
            repositoryStats = cloudFolderRootStats,
            localInventories = cloudFolderLocalInventories,
            repositoryRoots = cloudFolderRoots,
            deviceBindings = cloudFolderBindings,
            syncProgress = cloudFolderSyncProgress,
        )
    }

    fun navigateBackFromSettings() {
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

    BackHandler(enabled = query.isNotBlank() || settingsDestination != SharedSettingsDestination.ROOT) {
        navigateBackFromSettings()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            CustomTopAppBar(
                title = {
                    // The title follows the page, so it fades through with it. Cutting to a new
                    // title while the body slides made the bar look detached from the content.
                    AnimatedContent(
                        targetState = stringResolver.sharedText(settingsPage.title),
                        transitionSpec = { sharedFadeThrough() },
                        label = "settings-title"
                    ) { title ->
                        Text(title)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = ::navigateBackFromSettings) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                }
            )
        },
        contentWindowInsets = WindowInsets.navigationBars
    ) { padding ->
        SharedSettingsHub(
            model = settingsModel,
            query = query,
            onQueryChange = { query = it },
            readerDefaultSettings = epubReaderDefaults,
            onReaderDefaultSettingsChange = { settings ->
                val previous = epubReaderDefaults
                if (previous.readingMode != settings.readingMode) viewModel.setRenderMode(settings.toAndroidRenderMode())
                if (previous.rightToLeftPagination != settings.rightToLeftPagination)
                    saveEpubRightToLeftPagination(context, settings.rightToLeftPagination)
                if (previous.pageSpreadMode != settings.pageSpreadMode) savePageSpreadMode(context, settings.pageSpreadMode)
                epubReaderDefaults = settings
            },
            pdfReaderDefaultSettings = pdfReaderDefaults,
            onPdfReaderDefaultSettingsChange = { settings ->
                saveAndroidPdfReaderDefaultSettings(context, pdfReaderDefaults, settings)
                pdfReaderDefaults = settings
            },
            ttsReplacementPreferences = ttsReplacementPreferences,
            onTtsReplacementPreferencesChange = { preferences ->
                ttsReplacementPreferences = preferences
                saveTtsReplacementPreferences(context, preferences)
            },
            platformContent = { destination ->
                when (destination) {
                    SharedSettingsDestination.CHARACTER, SharedSettingsDestination.PARAGRAPH,
                    SharedSettingsDestination.READING_THEMES -> FormatSettingsPage(
                        destination, formatBook, book?.title, customFonts.filterNot { it.isDeleted }, viewModel::importFonts,
                    )
                    SharedSettingsDestination.READER_TOOLBAR_DEFAULTS ->
                        SettingsControlEditor(panel, controls, ::navigateBackFromSettings)
                    SharedSettingsDestination.APP_COLORS -> io.github.fpqc.doxa.shared.ui.SharedAppThemeControls(
                        appThemeMode = uiState.appThemeMode,
                        appContrastOption = uiState.appContrastOption,
                        appTextDimFactorLight = uiState.appTextDimFactorLight,
                        appTextDimFactorDark = uiState.appTextDimFactorDark,
                        appSeedColor = uiState.appSeedColor,
                        customAppThemes = uiState.customAppThemes,
                        onThemeModeChanged = viewModel::setAppThemeMode,
                        onContrastOptionChanged = viewModel::setAppContrastOption,
                        onTextDimFactorLightChanged = viewModel::setAppTextDimFactorLight,
                        onTextDimFactorDarkChanged = viewModel::setAppTextDimFactorDark,
                        onSeedColorChanged = viewModel::setAppSeedColor,
                        onCustomThemeAdded = viewModel::addCustomAppTheme,
                        onCustomThemeDeleted = viewModel::deleteCustomAppTheme,
                    )
                    SharedSettingsDestination.VOICE_SPEECH -> androidx.compose.foundation.layout.Column {
                        TtsSettingsSheet(
                            isVisible = true,
                            showParagraphSpeech = true,
                            onDismiss = ::navigateBackFromSettings,
                            currentMode = ttsMode,
                            onModeChange = { mode ->
                                ttsMode = mode
                                viewModel.ttsController.changeTtsMode(mode.name)
                            },
                            currentSpeakerId = ttsState.speakerId,
                            onSpeakerChange = viewModel.ttsController::changeSpeaker,
                            onDeviceVoiceChanged = viewModel.ttsController::changeDeviceVoice,
                            getAuthToken = { viewModel.getAuthToken() },
                            bookTitle = context.getString(R.string.reader_defaults)
                        )
                        ReaderPlaybackSettings { rate, pitch ->
                            if (ttsState.playbackSource == "READER") viewModel.ttsController.setPlaybackParameters(rate, pitch)
                        }
                    }
                    else -> ReaderSettingsPage(
                        destination, uiState.renderMode, viewModel::setRenderMode, modeLocked, uiState.isProUser,
                        formatBook, book?.title, ttsReplacementPreferences,
                        { ttsReplacementPreferences = it; saveTtsReplacementPreferences(context, it) },
                    ) { navigateBackFromSettings() }
                }
            },
            customReaderThemes = customThemes,
            onCustomReaderThemesChange = { themes ->
                customThemes = themes
                saveCustomThemes(context, themes)
            },
            readerCustomTextureIds = importedTextureIds,
            onImportReaderTexture = { current ->
                texturePickerLauncher.launch(arrayOf("image/png", "image/jpeg", "image/webp", "image/gif", "image/bmp"))
                current
            },
            destination = settingsDestination,
            onDestinationChange = { settingsDestination = it },
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            reduceMotion = reduceMotion,
            onAction = { action ->
                // Folder sync is a secondary settings surface now.  Do not
                // toggle the legacy local-indexing switch merely by opening
                // the cloud-folder selection dialog.
                val portableMutation = if (action == SharedSettingsAction.FOLDER_SYNC) {
                    null
                } else {
                    planMobileSettingsMutation(
                        action = action,
                        state = MobileSettingsMutationState(
                            tabsEnabled = uiState.isTabsEnabled,
                            strictFileFilterEnabled = uiState.useStrictFileFilter,
                            pdfFileNameAsDisplayName = uiState.usePdfFileNameAsDisplayName,
                            folderSyncEnabled = uiState.isFolderSyncEnabled,
                            hideReaderAi = hideReaderAi,
                        ),
                    )
                }
                when (portableMutation) {
                    is MobileSettingsMutation.SetTabsEnabled ->
                        viewModel.setTabsEnabled(portableMutation.enabled)
                    is MobileSettingsMutation.ChangeStrictFileFilter -> when (portableMutation.effect) {
                        MobileStrictFileFilterEffect.DISABLE -> viewModel.setStrictFileFilter(false)
                        MobileStrictFileFilterEffect.CONFIRM_ENABLE -> showStrictFilterDialog = true
                    }
                    is MobileSettingsMutation.SetPdfFileNameAsDisplayName ->
                        viewModel.setUsePdfFileNameAsDisplayName(portableMutation.enabled)
                    is MobileSettingsMutation.SetFolderSyncEnabled ->
                        viewModel.setFolderSyncEnabled(portableMutation.enabled)
                    is MobileSettingsMutation.SetHideReaderAi -> {
                        saveHideReaderAiFeatures(context, portableMutation.hidden)
                        hideReaderAi = portableMutation.hidden
                    }
                    null -> Unit
                }
                when (action) {
                    SharedSettingsAction.APP_THEME -> settingsDestination = SharedSettingsDestination.APP_COLORS
                    SharedSettingsAction.LANGUAGE -> showLanguageDialog = true
                    SharedSettingsAction.EXTERNAL_FILE_BEHAVIOR -> showBehaviorDialog = true
                    SharedSettingsAction.STARTUP_BEHAVIOR -> showStartupBehaviorDialog = true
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
                    SharedSettingsAction.SIGN_IN -> {
                        scope.launch {
                            context.findActivity()?.let { activity -> viewModel.signIn(activity) }
                        }
                    }
                    SharedSettingsAction.SIGN_OUT -> showSignOutConfirmDialog = true
                    // iOS-only for now: the shared model never emits this on
                    // Android (includeAccountDeletion defaults to false).
                    SharedSettingsAction.DELETE_ACCOUNT -> Unit
                    SharedSettingsAction.CLOUD_SYNC -> Unit
                    SharedSettingsAction.FOLDER_SYNC -> {
                        cloudFolderSelection = viewModel.cloudFolderSyncSelection()
                        showCloudFolderSyncDialog = true
                    }
                    SharedSettingsAction.DEVICE_MANAGEMENT -> viewModel.showDeviceManagementForDebug()
                    SharedSettingsAction.AI_SETTINGS -> navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.AI_SETTINGS)
                    SharedSettingsAction.HIDE_READER_AI -> Unit
                    SharedSettingsAction.TTS_SETTINGS -> settingsDestination = SharedSettingsDestination.VOICE_SPEECH
                    SharedSettingsAction.CLEAR_BOOK_CACHE -> showClearBookCacheDialog = true
                    SharedSettingsAction.CLEAR_REFLOW_CACHE -> showClearReflowCacheDialog = true
                    SharedSettingsAction.CLEAR_CLOUD_LOCAL_DATA -> showClearAllDataDialog = true
                    SharedSettingsAction.TEST_PANEL_DETECTION -> viewModel.testPanelDetection(context)
                    SharedSettingsAction.TEST_SPEECH_BUBBLE_DETECTION -> viewModel.testSpeechBubbleDetection(context)
                    SharedSettingsAction.EXPORT_LOGS -> viewModel.exportLogsToFile(context)
                    SharedSettingsAction.FPS_OVERLAY ->
                        DebugFpsStore.setEnabled(context, !fpsOverlayEnabled)
                    SharedSettingsAction.DEBUG_MARKETING_THEME ->
                        DebugMarketingThemeStore.setEnabled(context, !debugMarketingThemeEnabled)
                    SharedSettingsAction.HELP_FEEDBACK -> navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.FEEDBACK)
                    SharedSettingsAction.SUPPORT -> navController.navigateIfReady(io.github.fpqc.doxa.shared.ui.SharedMobileAppDestination.SUPPORT_PROJECT)
                    SharedSettingsAction.ABOUT -> showAboutDialog = true
                    SharedSettingsAction.PDF_READER_DEFAULTS -> viewModel.showBanner(context.getString(R.string.pdf_specific_settings_existing_reader))
                    SharedSettingsAction.TEXT_READER_DEFAULTS,
                    SharedSettingsAction.READER_TOOLBAR,
                    SharedSettingsAction.TTS_REPLACEMENTS,
                    SharedSettingsAction.LOCAL_OVERRIDE_NOTE,
                    SharedSettingsAction.TABS_TOGGLE,
                    SharedSettingsAction.STRICT_FILE_FILTER,
                    SharedSettingsAction.PDF_FILENAME_DISPLAY_NAME -> Unit
                }
            }
        )
    }

    if (showCloudFolderSyncDialog) {
        CloudFolderSyncSettingsDialog(
            folders = cloudFolderOptions,
            selection = cloudFolderSelection,
            conflicts = cloudFolderConflicts,
            onSelectionChange = { selection ->
                val normalized = selection.normalized()
                cloudFolderSelection = normalized
                viewModel.setCloudFolderSyncSelection(normalized)
            },
            onConflictResolution = viewModel::resolveCloudFolderConflict,
            onDismiss = { showCloudFolderSyncDialog = false },
        )
    }

    if (showStartupBehaviorDialog) {
        StartupBehaviorDialog(
            currentBehavior = uiState.startupBehavior,
            onDismiss = { showStartupBehaviorDialog = false },
            onSelect = { viewModel.setStartupBehavior(it) },
        )
    }

    if (showBehaviorDialog) {
        ExternalFileBehaviorDialog(
            currentBehavior = uiState.externalFileBehavior,
            onDismiss = { showBehaviorDialog = false },
            onSelect = { viewModel.setExternalFileBehavior(it) }
        )
    }

    if (showStrictFilterDialog) {
        StrictFilterConfirmationDialog(
            onConfirm = {
                viewModel.setStrictFileFilter(true)
                showStrictFilterDialog = false
            },
            onDismiss = { showStrictFilterDialog = false }
        )
    }

    if (showClearBookCacheDialog) {
        DangerousFolderActionDialog(
            title = context.getString(R.string.dialog_clear_book_cache),
            message = context.getString(R.string.dialog_clear_book_cache_desc),
            onConfirm = {
                viewModel.clearBookCache()
                showClearBookCacheDialog = false
            },
            onDismiss = { showClearBookCacheDialog = false }
        )
    }

    if (showClearReflowCacheDialog) {
        DangerousFolderActionDialog(
            title = context.getString(R.string.dialog_clear_reflow_cache),
            message = context.getString(R.string.dialog_clear_reflow_cache_desc),
            onConfirm = {
                viewModel.clearReflowCache()
                showClearReflowCacheDialog = false
            },
            onDismiss = { showClearReflowCacheDialog = false }
        )
    }

    if (showClearAllDataDialog) {
        ClearAllDataConfirmationDialog(
            onConfirm = {
                viewModel.deleteAllCloudAndLocalData()
                showClearAllDataDialog = false
            },
            onDismiss = { showClearAllDataDialog = false }
        )
    }

    if (showLanguageDialog) {
        LanguageSelectionDialog(onDismiss = { showLanguageDialog = false })
    }

    if (showAboutDialog) {
        AboutDialog(onDismiss = { showAboutDialog = false })
    }

    if (showSignOutConfirmDialog) {
        SignOutConfirmationDialog(
            onConfirm = {
                viewModel.signOut()
                showSignOutConfirmDialog = false
            },
            onDismiss = { showSignOutConfirmDialog = false }
        )
    }

    if (uiState.deviceLimitState.isLimitReached) {
        DeviceManagementScreen(
            devices = uiState.deviceLimitState.registeredDevices,
            onRemoveDevice = { deviceId -> viewModel.replaceDevice(deviceId) },
            isReplacing = uiState.isReplacingDevice
        )
    }
}

private fun loadAndroidEpubReaderDefaultSettings(
    context: Context,
    renderMode: RenderMode
): ReaderSettings {
    val format = loadFormatSettings(context, ANDROID_SETTINGS_GLOBAL_BOOK_ID, isLocal = false)
    val horizontalMargin = (48f * format.horizontalMargin).roundToInt().coerceIn(0, 160)
    val verticalMargin = (48f * format.verticalMargin).roundToInt().coerceIn(0, 160)
    val base = ReaderSettings(
        fontSize = (18f * format.fontSize).roundToInt().coerceIn(12, 42),
        fontWeight = format.fontWeight,
        letterSpacing = format.letterSpacing,
        lineSpacing = (1.45f * format.lineHeight).coerceIn(1.0f, 2.8f),
        margin = max(horizontalMargin, verticalMargin),
        readingMode = renderMode.toSharedReaderReadingMode(),
        rightToLeftPagination = loadEpubRightToLeftPagination(context),
        pageSpreadMode = loadPageSpreadMode(context),
        textAlign = format.textAlign.toSharedReaderTextAlign(),
        fontFamily = format.toSharedFontFamilyName(),
        paragraphSpacing = format.paragraphGap.coerceIn(0.5f, 2.5f),
        imageScale = format.imageSize.coerceIn(0.5f, 2.0f),
        horizontalMargin = horizontalMargin,
        verticalMargin = verticalMargin,
        themeId = loadReaderThemeId(context),
        textureAlpha = (1f - loadGlobalTextureTransparency(context)).coerceIn(0f, 1f),
        customFontPath = format.customPath?.takeIf { it.isNotBlank() },
        systemUiMode = loadSystemUiMode(context),
        pageInfoMode = loadPageInfoMode(context),
        pageInfoPosition = loadPageInfoPosition(context),
    )
    return readerThemeById(base.themeId)?.toReaderSettings(base) ?: base
}

internal fun loadAndroidPdfReaderDefaultSettings(
    context: Context
): ReaderSettings {
    val base = ReaderSettings(
        themeId = loadPdfThemeId(context),
        rightToLeftPagination = loadPdfRightToLeftPagination(context),
        textureAlpha = (1f - loadGlobalTextureTransparency(context)).coerceIn(0f, 1f),
        systemUiMode = loadPdfSystemUiMode(context),
        pdfVerticalPageGapVisible = loadPdfVerticalPageGapVisible(context),
        pdfPageNumberOverlayVisible = loadPdfPageNumberOverlayVisible(context),
        pdfReverseColorMode = loadPdfReverseColorMode(context),
        pdfPreserveImageColors = loadExcludeImages(context),
        tapToNavigateEnabled = loadTapToNavigateSetting(context),
    )
    return BuiltInPdfReaderThemes.firstOrNull { it.id == base.themeId }?.toReaderSettings(base) ?: base
}

internal fun saveAndroidPdfReaderDefaultSettings(
    context: Context,
    previous: ReaderSettings,
    settings: ReaderSettings,
) {
    if (previous.rightToLeftPagination != settings.rightToLeftPagination)
        savePdfRightToLeftPagination(context, settings.rightToLeftPagination)
    if (previous.themeId != settings.themeId) savePdfThemeId(context, settings.themeId ?: "no_theme")
    if (previous.pdfVerticalPageGapVisible != settings.pdfVerticalPageGapVisible)
        savePdfVerticalPageGapVisible(context, settings.pdfVerticalPageGapVisible)
    if (previous.pdfPageNumberOverlayVisible != settings.pdfPageNumberOverlayVisible)
        savePdfPageNumberOverlayVisible(context, settings.pdfPageNumberOverlayVisible)
    if (previous.textureAlpha != settings.textureAlpha)
        saveGlobalTextureTransparency(context, 1f - settings.textureAlpha.coerceIn(0f, 1f))
}

private fun AndroidFormatSettings.toSharedFontFamilyName(): String {
    return customPath?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() }
        ?: font.toReaderSettingsFontFamily()
}

private fun RenderMode.toSharedReaderReadingMode(): ReaderReadingMode {
    return when (this) {
        RenderMode.PAGINATED -> ReaderReadingMode.PAGINATED
        RenderMode.VERTICAL_SCROLL -> ReaderReadingMode.VERTICAL
    }
}

private fun ReaderSettings.toAndroidRenderMode(): RenderMode {
    return when (readingMode) {
        ReaderReadingMode.PAGINATED -> RenderMode.PAGINATED
        ReaderReadingMode.VERTICAL -> RenderMode.VERTICAL_SCROLL
    }
}
