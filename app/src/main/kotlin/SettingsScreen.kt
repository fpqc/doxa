package io.github.fpqc.doxa

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavHostController
import io.github.fpqc.doxa.epubreader.placedCount
import io.github.fpqc.doxa.epubreader.rememberReaderControls
import io.github.fpqc.doxa.epubreader.settingsPanel
import io.github.fpqc.doxa.shared.SharedSettingsAction
import io.github.fpqc.doxa.shared.SharedSettingsDestination
import io.github.fpqc.doxa.shared.sharedSettingsHubModel
import io.github.fpqc.doxa.shared.ui.DebugMarketingThemeState
import io.github.fpqc.doxa.shared.ui.LocalSharedStringResolver
import io.github.fpqc.doxa.shared.ui.SharedSettingsHub
import io.github.fpqc.doxa.shared.ui.rememberReaderMotionPolicy
import io.github.fpqc.doxa.shared.ui.rememberSharedSettingsItemValues
import io.github.fpqc.doxa.shared.ui.rememberStartupBehaviorValue
import io.github.fpqc.doxa.shared.ui.sharedFadeThrough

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
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val customFonts by viewModel.customFonts.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsController.ttsState.collectAsStateWithLifecycle()

    val reduceMotion = rememberReaderMotionPolicy().reduceMotion
    val nav = remember(context) { SettingsNavigation(loadHideReaderAiFeatures(context)) }
    val fpsOverlayEnabled = rememberDebugFpsEnabled()
    val debugMarketingThemeEnabled by DebugMarketingThemeState.enabled.collectAsStateWithLifecycle()
    var epub by rememberEpubDefaults(context, uiState.renderMode)
    val defaults = rememberSettingsDefaults(context)
    val controls = rememberReaderControls(context)
    val aiAvailable = areReaderAiFeaturesEnabled(context)
    val panel = remember(context, controls.layout, aiAvailable) {
        settingsPanel(controls.layout, aiAvailable, context::getString)
    }
    val modeLocked = (ttsState.currentText != null || ttsState.isLoading) && ttsState.playbackSource == "READER"

    val startupBehaviorValue = rememberStartupBehaviorValue(uiState.startupBehavior)
    val baseItemValues = rememberSharedSettingsItemValues(
        epubDefaults = epub,
        pdfDefaults = defaults.pdf,
        toolCountLabel = stringResource(R.string.settings_hub_value_tools, panel.placedCount, panel.entries.size),
        customFontCount = customFonts.count { !it.isDeleted },
        appVersion = BuildConfig.VERSION_NAME,
    )
    val settingsItemValues = remember(baseItemValues, startupBehaviorValue) {
        baseItemValues + (SharedSettingsAction.STARTUP_BEHAVIOR.name to startupBehaviorValue)
    }
    // Model build allocates section/item lists; remember on its real inputs
    // so unrelated uiState emissions (progress, sync ticks) skip it.
    val hubInput = androidSettingsHubInput(
        uiState, hideReaderAi = nav.hideReaderAi, fpsOverlayEnabled = fpsOverlayEnabled,
        debugMarketingThemeEnabled = debugMarketingThemeEnabled,
    )
    val settingsModel = remember(hubInput, settingsItemValues, modeLocked) {
        sharedSettingsHubModel(hubInput.copy(itemValues = settingsItemValues, readingModeLocked = modeLocked))
    }
    val settingsPage = remember(settingsModel, nav.settingsDestination) {
        settingsModel.page(nav.settingsDestination)
    }

    fun navigateBackFromSettings() = nav.back(onBackClick)
    BackHandler(enabled = nav.query.isNotBlank() || nav.settingsDestination != SharedSettingsDestination.ROOT) {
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
            query = nav.query,
            onQueryChange = { nav.query = it },
            readerDefaultSettings = epub,
            onReaderDefaultSettingsChange = {
                defaults.updateReader(viewModel, epub, it)
                epub = it
            },
            pdfReaderDefaultSettings = defaults.pdf,
            onPdfReaderDefaultSettingsChange = defaults::updatePdf,
            ttsReplacementPreferences = defaults.speech,
            onTtsReplacementPreferencesChange = defaults::updateSpeech,
            platformContent = { destination ->
                defaults.Page(destination, navController, uiState, viewModel, panel, controls,
                    customFonts, ttsState, modeLocked, ::navigateBackFromSettings)
            },
            customReaderThemes = defaults.themes,
            onCustomReaderThemesChange = defaults::updateThemes,
            readerCustomTextureIds = defaults.textures,
            onImportReaderTexture = defaults::importTexture,
            destination = nav.settingsDestination,
            onDestinationChange = { nav.settingsDestination = it },
            contentPadding = padding,
            modifier = Modifier.fillMaxSize(),
            reduceMotion = reduceMotion,
            onAction = { nav.act(it, context, viewModel, uiState, navController, fpsOverlayEnabled, debugMarketingThemeEnabled) }
        )
    }
    nav.Dialog(viewModel, uiState)
}
